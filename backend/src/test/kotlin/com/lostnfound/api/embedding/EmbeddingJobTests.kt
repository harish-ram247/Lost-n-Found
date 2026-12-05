package com.lostnfound.api.embedding

import com.lostnfound.api.ApiTest
import com.lostnfound.api.FakeEmbeddingClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** The embedding job (decision 0026) against real PostgreSQL with pgvector, and a fake ML service. */
@ApiTest
class EmbeddingJobTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var job: EmbeddingJob
    @Autowired lateinit var ml: FakeEmbeddingClient

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
        ml.reset()
    }

    private fun postItem(title: String, description: String = "Lost near the canteen"): UUID {
        val body = mapOf(
            "type" to "LOST", "title" to title, "description" to description, "category" to "OTHER",
            "placeNote" to "Canteen", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
        )
        val response = mvc.perform(
            post("/api/items")
                .with(jwt().jwt { it.subject("owner").claim("email", "owner@campus.test").claim("email_verified", true) })
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return UUID.fromString(json.readTree(response).get("id").asString())
    }

    private fun vectors(): List<Map<String, Any?>> =
        jdbc.sql("SELECT item_id, model_name, vector_dims(embedding) AS dims FROM item_embeddings").query().listOfRows()

    @Test
    fun `gives each new item one vector, tagged with the model, made from title and description`() {
        val id = postItem("Black wallet", "Leather, with a college ID")

        assertThat(job.run()).isEqualTo(EmbeddingJob.Result(embedded = 1))
        assertThat(ml.requests).containsExactly(listOf("Black wallet. Leather, with a college ID"))
        assertThat(vectors()).containsExactly(
            mapOf("item_id" to id, "model_name" to "sentence-transformers/all-MiniLM-L6-v2", "dims" to 384),
        )

        assertThat(job.run().embedded).isZero() // nothing left to do
        assertThat(ml.requests).hasSize(1)
    }

    @Test
    fun `posting works while the ML service is down, and the job catches up when it's back`() {
        ml.down = true
        val id = postItem("Blue bottle")

        assertThat(job.run().error).contains("didn't answer")
        assertThat(vectors()).isEmpty()

        ml.down = false
        assertThat(job.run().embedded).isEqualTo(1)
        assertThat(vectors().map { it["item_id"] }).containsExactly(id)
    }

    @Test
    fun `refuses vectors from a model it wasn't configured for, or of the wrong size`() {
        postItem("Bike keys")

        ml.model = "BAAI/bge-small-en-v1.5"
        assertThat(job.run().error).contains("runs BAAI/bge-small-en-v1.5")
        ml.model = "sentence-transformers/all-MiniLM-L6-v2"
        ml.dimensions = 512
        assertThat(job.run().error).contains("384")
        assertThat(vectors()).isEmpty()
    }

    @Test
    fun `works through a backlog in batches, and skips closed and expired items`() {
        repeat(70) { postItem("Umbrella $it") } // more than two batches of 32
        val closed = postItem("Closed item")
        val expired = postItem("Expired item")
        jdbc.sql("UPDATE items SET status = 'CLOSED' WHERE id = :id").param("id", closed).update()
        jdbc.sql("UPDATE items SET created_at = now() - interval '31 days', expires_at = now() - interval '1 minute' WHERE id = :id").param("id", expired).update()

        assertThat(job.run().embedded).isEqualTo(70)
        assertThat(ml.requests.map { it.size }).containsExactly(32, 32, 6)
    }

    @Test
    fun `deleting an item deletes its vector`() {
        val id = postItem("Calculator")
        job.run()
        mvc.perform(
            delete("/api/items/$id")
                .with(jwt().jwt { it.subject("owner").claim("email", "owner@campus.test").claim("email_verified", true) }),
        ).andExpect(status().isNoContent)

        assertThat(vectors()).isEmpty()
    }

    @Test
    fun `does nothing when embeddings are off`() {
        postItem("Lab coat")
        ml.enabled = false
        assertThat(job.run()).isEqualTo(EmbeddingJob.Result())
        assertThat(ml.requests).isEmpty()
    }
}
