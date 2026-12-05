package com.lostnfound.api.embedding

import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.web.client.RestClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.http.HttpClient
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@ConfigurationProperties("app.embeddings")
data class EmbeddingProperties(
    /** The ML service, e.g. http://ml:8000. Empty: embeddings are off, and items are posted without them. */
    val baseUrl: String = "",
    /**
     * The model the service must be running (decision 0025). Vectors from another model can't be
     * compared with the stored ones, so the job refuses them instead of mixing models.
     */
    val model: String = "sentence-transformers/all-MiniLM-L6-v2",
    /** Must match `vector(384)` in V11. */
    val dimensions: Int = 384,
    /** Items sent to the service in one request. */
    val batchSize: Int = 32,
    /** How often the job looks for items without a vector (read by its @Scheduled). */
    val pollDelay: Duration = Duration.ofSeconds(5),
    /** How long to wait for the service. A first batch on a cold, shared CPU can take seconds. */
    val timeout: Duration = Duration.ofSeconds(30),
)

/** Vectors for a batch of texts, in the same order, and the model that made them. */
class Embeddings(val model: String, val vectors: List<FloatArray>)

/** The ML service's /embed endpoint (decision 0026). Throws when the service is down or answers an error. */
interface EmbeddingClient {
    val enabled: Boolean
    fun embed(texts: List<String>): Embeddings
}

class DisabledEmbeddingClient : EmbeddingClient {
    override val enabled = false
    override fun embed(texts: List<String>): Embeddings = error("Embeddings are off")
}

class HttpEmbeddingClient(private val http: RestClient, private val json: JsonMapper) : EmbeddingClient {
    override val enabled = true

    override fun embed(texts: List<String>): Embeddings {
        val body = http.post()
            .uri("/embed")
            .contentType(MediaType.APPLICATION_JSON)
            .body(json.writeValueAsString(mapOf("texts" to texts)))
            .retrieve() // throws on 4xx and 5xx
            .body(String::class.java) ?: error("The ML service sent an empty answer")
        val node = json.readTree(body)
        val vectors = node["vectors"].elements().map { v -> FloatArray(v.size()) { i -> v[i].floatValue() } }
        if (vectors.size != texts.size) error("Asked for ${texts.size} vectors, got ${vectors.size}")
        return Embeddings(node["model"].stringValue(), vectors)
    }

    private fun JsonNode.elements(): List<JsonNode> = (0 until size()).map { this[it] }
}

@Configuration
class EmbeddingConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun embeddingClient(props: EmbeddingProperties, json: JsonMapper): EmbeddingClient {
        if (props.baseUrl.isBlank()) {
            log.info("Embeddings are off: no ML service URL (ML_BASE_URL)")
            return DisabledEmbeddingClient()
        }
        log.info("Embeddings are on: {} with model {}", props.baseUrl, props.model)
        val http = RestClient.builder()
            .baseUrl(props.baseUrl)
            .requestFactory(
                JdkClientHttpRequestFactory(
                    HttpClient.newBuilder()
                        // Java's client tries HTTP/2 by default. Over plain http that means an
                        // "Upgrade: h2c" request, and uvicorn drops the body of such a request:
                        // the service saw every POST as empty. Plain HTTP/1.1 avoids the upgrade.
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(3))
                        .build(),
                ).apply { setReadTimeout(props.timeout) },
            )
            .build()
        return HttpEmbeddingClient(http, json)
    }
}

/** An item still waiting for its vector. */
data class PendingItem(val id: UUID, val title: String, val description: String) {
    /** What gets embedded: the same text the model was scored on (`text_of` in ml/eval/embed.py). */
    val text get() = "$title. $description"
}

@Repository
class EmbeddingRepository(private val jdbc: JdbcClient) {

    /** Open, unexpired items with no vector from [model] yet, oldest first. */
    fun pending(model: String, now: Instant, limit: Int): List<PendingItem> =
        jdbc.sql(
            """
            SELECT i.id, i.title, i.description
            FROM items i
            WHERE i.status = 'OPEN' AND i.expires_at > :now
              AND NOT EXISTS (SELECT 1 FROM item_embeddings e WHERE e.item_id = i.id AND e.model_name = :model)
            ORDER BY i.created_at, i.id
            LIMIT :limit
            """,
        )
            .param("now", now.atOffset(ZoneOffset.UTC))
            .param("model", model)
            .param("limit", limit)
            .query { rs, _ -> PendingItem(rs.getObject("id", UUID::class.java), rs.getString("title"), rs.getString("description")) }
            .list()

    /**
     * Saves one vector. Returns false if the item was deleted meanwhile. If two servers embed the
     * same item at once, the second insert does nothing: the vectors are the same anyway.
     */
    fun save(itemId: UUID, model: String, vector: FloatArray): Boolean =
        try {
            jdbc.sql(
                """
                INSERT INTO item_embeddings (item_id, model_name, embedding)
                VALUES (:id, :model, CAST(:vector AS vector))
                ON CONFLICT DO NOTHING
                """,
            )
                .param("id", itemId)
                .param("model", model)
                // pgvector reads the text form "[0.1,0.2,...]"; no extra driver library needed
                .param("vector", vector.joinToString(",", "[", "]"))
                .update()
            true
        } catch (e: DataIntegrityViolationException) {
            false // the item is gone (foreign key)
        }
}

/**
 * Gives every open item a vector (decision 0026). Posting never waits for the ML service: the
 * item is saved first, and this job fills in its vector a few seconds later. While the service
 * is down, items simply wait; the job catches up when it's back.
 */
@Component
class EmbeddingJob(
    private val repo: EmbeddingRepository,
    private val client: EmbeddingClient,
    private val props: EmbeddingProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Log the outage once, not every few seconds while it lasts. */
    @Volatile private var failing = false

    data class Result(val embedded: Int = 0, val error: String? = null)

    @Scheduled(fixedDelayString = "\${app.embeddings.poll-delay:PT5S}")
    fun scheduledRun() {
        val result = run()
        if (result.embedded > 0) log.info("Embedded {} items", result.embedded)
    }

    fun run(): Result {
        if (!client.enabled) return Result()
        var embedded = 0
        while (true) {
            val batch = repo.pending(props.model, clock.instant(), props.batchSize)
            if (batch.isEmpty()) break
            val result = try {
                client.embed(batch.map { it.text })
            } catch (e: Exception) {
                return failed("The ML service didn't answer: $e", embedded)
            }
            if (result.model != props.model) {
                return failed("The ML service runs ${result.model}, but the app expects ${props.model}. Nothing saved.", embedded)
            }
            if (result.vectors.any { it.size != props.dimensions }) {
                return failed("The ML service sent vectors that aren't ${props.dimensions} numbers long. Nothing saved.", embedded)
            }
            batch.zip(result.vectors).forEach { (item, vector) -> if (repo.save(item.id, result.model, vector)) embedded++ }
            if (batch.size < props.batchSize) break
        }
        if (failing) log.info("The ML service is answering again")
        failing = false
        return Result(embedded)
    }

    private fun failed(message: String, embedded: Int): Result {
        if (!failing) log.warn("Embedding paused: {}", message)
        failing = true
        return Result(embedded, message)
    }
}
