package com.lostnfound.api.match

import com.lostnfound.api.embedding.EmbeddingProperties
import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.error.ForbiddenException
import com.lostnfound.api.item.ItemResponse
import com.lostnfound.api.item.ItemService
import com.lostnfound.api.item.ItemStatus
import com.lostnfound.api.item.ItemType
import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.util.UUID

/**
 * The hybrid score's settings (decision 0027). They must match `CHOSEN` in ml/eval/hybrid.py,
 * which is where they were tuned; change both together, with the evidence in the dev log.
 */
@ConfigurationProperties("app.matching")
data class MatchingProperties(
    /** Added for the same place; half of it for the same building. */
    val placeWeight: Double = 0.1,
    /** Added for a found time close to the lost time, fading with [timeScale]. */
    val timeWeight: Double = 0.2,
    val timeScale: Duration = Duration.ofHours(24),
    /** People guess when they lost something: an item found up to this long before still counts. */
    val timeSlack: Duration = Duration.ofHours(3),
    /**
     * A HYBRID score at or above this is a strong match: worth a push alert (decision 0029).
     * Below it, a match only appears in the app. Must equal ALERT_THRESHOLD in ml/eval/threshold.py.
     */
    val alertThreshold: Double = 0.85,
    /** Pushes per lost report in any 24 hours; strong matches beyond it only appear in the app (decision 0030). */
    val alertsPerDay: Int = 3,
    /**
     * How many of a new item's best candidates are checked against the cut-off. Separate from
     * [maxLimit], which is what the app may ask for, so changing one doesn't change the other.
     */
    val alertCandidates: Int = 20,
    /** How often the alert job looks for newly embedded items. */
    val alertPollDelay: Duration = Duration.ofSeconds(5),
    val defaultLimit: Int = 5,
    val maxLimit: Int = 20,
)

/**
 * HYBRID: embedding similarity plus place and time (decision 0027).
 * TEXT: the full-text baseline (decision 0024), used while the item has no vector yet,
 * for example when the ML service is down. Its scores are on a different scale.
 */
enum class MatchMethod { HYBRID, TEXT }

data class Match(val item: ItemResponse, val score: Double)

data class MatchList(val method: MatchMethod, val matches: List<Match>)

/** A candidate and its score, before the item is loaded. */
data class Scored(val id: UUID, val score: Double)

@Repository
class MatchRepository(private val jdbc: JdbcClient) {

    // The candidates every method shares: open items of the other type, posted by someone else,
    // visible, unexpired, and not found long before the loss. For a LOST source the candidates
    // are FOUND items found after (lost time - slack); for a FOUND source, the other way round.
    // Pairs the owner has ruled out with "Not mine" are left out on both sides (decision 0031),
    // which also keeps the alert job, using the same query, from alerting for them.
    private val candidates = """
        c.type <> src.type
        AND c.reporter_id <> src.reporter_id
        AND c.status = 'OPEN' AND c.hidden_at IS NULL AND c.expires_at > :now
        AND CASE WHEN src.type = 'LOST' THEN c.event_time >= src.event_time - make_interval(secs => :slack)
                 ELSE c.event_time <= src.event_time + make_interval(secs => :slack) END
        AND NOT EXISTS (
            SELECT 1 FROM not_mine nm
            WHERE (src.type = 'LOST' AND nm.lost_item_id = :id AND nm.found_item_id = c.id)
               OR (src.type = 'FOUND' AND nm.found_item_id = :id AND nm.lost_item_id = c.id)
        )
    """

    /** Returns nothing: a second "Not mine" for the same pair changes nothing. */
    fun markNotMine(lostId: UUID, foundId: UUID, now: java.time.Instant) {
        jdbc.sql("INSERT INTO not_mine (lost_item_id, found_item_id, created_at) VALUES (:lost, :found, :now) ON CONFLICT DO NOTHING")
            .param("lost", lostId).param("found", foundId).param("now", now.atOffset(ZoneOffset.UTC)).update()
    }

    fun unmarkNotMine(lostId: UUID, foundId: UUID) {
        jdbc.sql("DELETE FROM not_mine WHERE lost_item_id = :lost AND found_item_id = :found")
            .param("lost", lostId).param("found", foundId).update()
    }

    /** Null when the source item has no vector from [model] yet. */
    fun hybrid(id: UUID, model: String, p: MatchingProperties, now: java.time.Instant, limit: Int): List<Scored>? {
        val hasVector = jdbc.sql("SELECT EXISTS (SELECT 1 FROM item_embeddings WHERE item_id = :id AND model_name = :model)")
            .param("id", id).param("model", model).query(Boolean::class.java).single()
        if (!hasVector) return null
        // The same formula as ml/eval/hybrid.py's QUERY; `1 - <=>` is cosine similarity.
        return jdbc.sql(
            """
            WITH src AS (
                SELECT i.type, i.reporter_id, i.event_time, i.place_id, p.building, e.embedding
                FROM items i
                JOIN item_embeddings e ON e.item_id = i.id AND e.model_name = :model
                LEFT JOIN places p ON p.id = i.place_id
                WHERE i.id = :id
            )
            SELECT c.id,
                   (1 - (ce.embedding <=> src.embedding))
                   + :placeWeight * CASE WHEN c.place_id = src.place_id THEN 1.0
                                         WHEN cp.building = src.building THEN 0.5
                                         ELSE 0.0 END
                   + :timeWeight * exp(-abs(extract(epoch FROM c.event_time - src.event_time)) / :timeScale)
                   AS score
            FROM src
            JOIN items c ON TRUE
            JOIN item_embeddings ce ON ce.item_id = c.id AND ce.model_name = :model
            LEFT JOIN places cp ON cp.id = c.place_id
            WHERE $candidates
            ORDER BY score DESC, c.id
            LIMIT :limit
            """,
        )
            .param("id", id).param("model", model).param("now", now.atOffset(ZoneOffset.UTC))
            .param("slack", p.timeSlack.seconds.toDouble())
            .param("placeWeight", p.placeWeight).param("timeWeight", p.timeWeight)
            .param("timeScale", p.timeScale.seconds.toDouble())
            .param("limit", limit)
            .query { rs, _ -> Scored(rs.getObject("id", UUID::class.java), rs.getDouble("score")) }
            .list()
    }

    /**
     * The full-text baseline (decision 0024, `fts_english_time`): any shared English word, ranked
     * by ts_rank_cd with title words counting more; ties broken by place, then the time gap.
     * Vectors are built per request: fine for hundreds of open items, and no column to keep in sync.
     */
    fun text(id: UUID, p: MatchingProperties, now: java.time.Instant, limit: Int): List<Scored> =
        jdbc.sql(
            """
            WITH src AS (
                SELECT i.type, i.reporter_id, i.event_time, i.place_id, p.building,
                       replace(plainto_tsquery('english', i.title || ' ' || i.description)::text, ' & ', ' | ')::tsquery AS q
                FROM items i LEFT JOIN places p ON p.id = i.place_id
                WHERE i.id = :id
            ), cand AS (
                SELECT c.*, cp.building,
                       setweight(to_tsvector('english', c.title), 'A') || setweight(to_tsvector('english', c.description), 'B') AS doc
                FROM src
                JOIN items c ON TRUE
                LEFT JOIN places cp ON cp.id = c.place_id
                WHERE $candidates
            )
            SELECT cand.id, ts_rank_cd(cand.doc, src.q) AS score
            FROM cand, src
            WHERE cand.doc @@ src.q
            ORDER BY score DESC,
                     (cand.place_id = src.place_id) IS TRUE DESC,
                     (cand.building = src.building) IS TRUE DESC,
                     abs(extract(epoch FROM cand.event_time - src.event_time)),
                     cand.id
            LIMIT :limit
            """,
        )
            .param("id", id).param("now", now.atOffset(ZoneOffset.UTC))
            .param("slack", p.timeSlack.seconds.toDouble())
            .param("limit", limit)
            .query { rs, _ -> Scored(rs.getObject("id", UUID::class.java), rs.getDouble("score")) }
            .list()
}

@Service
class MatchService(
    private val repo: MatchRepository,
    private val items: ItemService,
    private val props: MatchingProperties,
    private val embeddings: EmbeddingProperties,
    private val clock: Clock,
) {
    /**
     * Possible matches for [itemId], best first. Only its reporter and staff may ask: suggestions
     * point at other people's posts, and a stranger listing them for any item would be a way to
     * search the feed by example.
     */
    fun matches(user: AppUser, itemId: UUID, limit: Int?): MatchList {
        val n = limit ?: props.defaultLimit
        if (n !in 1..props.maxLimit) throw BadRequestException("limit must be between 1 and ${props.maxLimit}.")
        val item = items.get(itemId, user)
        if (item.reporterId != user.id && !user.isStaffOrAdmin) {
            throw ForbiddenException("Only the person who posted this item can see its possible matches.")
        }
        val now = clock.instant()
        if (item.status != ItemStatus.OPEN || !item.expiresAt.isAfter(now)) return MatchList(MatchMethod.HYBRID, emptyList())

        val hybrid = repo.hybrid(itemId, embeddings.model, props, now, n)
        val (method, scored) = if (hybrid != null) MatchMethod.HYBRID to hybrid else MatchMethod.TEXT to repo.text(itemId, props, now, n)

        val found = scored.mapNotNull { s -> runCatching { items.get(s.id) }.getOrNull()?.let { it to s.score } }
        val responses = items.responses(found.map { it.first }, user.id)
        return MatchList(method, responses.zip(found) { r, (_, score) -> Match(r, Math.round(score * 1000) / 1000.0) })
    }

    /**
     * The owner of lost report [itemId] says found item [matchId] isn't theirs (decision 0031), or
     * takes that back. Only the owner: it's their knowledge, so staff can't say it for them.
     */
    fun setNotMine(user: AppUser, itemId: UUID, matchId: UUID, notMine: Boolean) {
        val lost = items.get(itemId, user)
        if (lost.reporterId != user.id) throw ForbiddenException("Only the person who lost this item can say a match isn't theirs.")
        if (lost.type != ItemType.LOST) throw BadRequestException("\"Not mine\" is for matches on a lost report.")
        val found = items.get(matchId)
        if (found.type != ItemType.FOUND) throw BadRequestException("A lost report can only be matched with a found item.")
        if (notMine) repo.markNotMine(lost.id, found.id, clock.instant()) else repo.unmarkNotMine(lost.id, found.id)
    }
}

@RestController
@Tag(name = "Items")
class MatchController(private val service: MatchService) {

    @Operation(summary = "Possible matches for your own item, best first (decision 0028)")
    @GetMapping("/api/items/{id}/matches")
    fun matches(user: AppUser, @PathVariable id: UUID, @RequestParam limit: Int?): MatchList =
        service.matches(user, id, limit)

    @Operation(summary = "Say a found item isn't yours: it leaves your lost report's matches, and is never alerted (decision 0031)")
    @PutMapping("/api/items/{id}/matches/{matchId}/not-mine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun notMine(user: AppUser, @PathVariable id: UUID, @PathVariable matchId: UUID) =
        service.setNotMine(user, id, matchId, notMine = true)

    @Operation(summary = "Undo \"Not mine\"")
    @DeleteMapping("/api/items/{id}/matches/{matchId}/not-mine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun undoNotMine(user: AppUser, @PathVariable id: UUID, @PathVariable matchId: UUID) =
        service.setNotMine(user, id, matchId, notMine = false)
}
