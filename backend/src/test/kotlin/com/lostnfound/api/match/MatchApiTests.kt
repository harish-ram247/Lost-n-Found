package com.lostnfound.api.match

import com.lostnfound.api.ApiTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.exp

/**
 * Possible matches (decisions 0027, 0028) against real PostgreSQL with pgvector. Vectors are
 * written by hand, so each test controls exactly how alike the texts are.
 */
@ApiTest
class MatchApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper

    lateinit var mvc: MockMvc
    lateinit var library: UUID
    lateinit var readingHall: UUID
    lateinit var canteen: UUID

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
        jdbc.sql("DELETE FROM places WHERE name LIKE 'Match test %'").update()
        library = place("Match test library", "central")
        readingHall = place("Match test reading hall", "central")
        canteen = place("Match test canteen", "food-court")
    }

    // --- helpers -------------------------------------------------------------

    private fun place(name: String, building: String): UUID =
        jdbc.sql("INSERT INTO places (name, building) VALUES (:n, :b) RETURNING id")
            .param("n", name).param("b", building).query(UUID::class.java).single()

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun postItem(
        uid: String,
        type: String,
        title: String,
        hoursAgo: Long,
        place: UUID? = library,
        description: String = "No more details",
    ): UUID {
        val body = mapOf(
            "type" to type, "title" to title, "description" to description, "category" to "OTHER",
            "placeId" to place, "placeNote" to if (place == null) "Somewhere" else null,
            "eventTime" to Instant.now().minus(hoursAgo, ChronoUnit.HOURS).toString(),
            "custody" to if (type == "FOUND") "WITH_FINDER" else null,
        )
        val response = mvc.perform(
            post("/api/items").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return UUID.fromString(json.readTree(response)["id"].asString())
    }

    /** Stores a vector the way the embedding job would. [x] and [y] are the first two of 384 numbers. */
    private fun vector(item: UUID, x: Double, y: Double = 0.0) {
        val numbers = DoubleArray(384).also { it[0] = x; it[1] = y }
        jdbc.sql(
            "INSERT INTO item_embeddings (item_id, model_name, embedding) VALUES (:id, 'sentence-transformers/all-MiniLM-L6-v2', CAST(:v AS vector))",
        ).param("id", item).param("v", numbers.joinToString(",", "[", "]")).update()
    }

    private fun matches(uid: String, item: UUID, limit: Int? = null): JsonNode {
        val url = "/api/items/$item/matches" + (limit?.let { "?limit=$it" } ?: "")
        return json.readTree(mvc.perform(get(url).signedInAs(uid)).andExpect(status().isOk).andReturn().response.contentAsString)
    }

    private fun JsonNode.ids(): List<UUID> = (0 until this["matches"].size()).map { UUID.fromString(this["matches"][it]["item"]["id"].asString()) }

    // --- ranking -------------------------------------------------------------

    @Test
    fun `ranks found items by meaning, and leaves out what can't be the match`() {
        val lost = postItem("owner", "LOST", "Black wallet", hoursAgo = 3).also { vector(it, 1.0) }
        val same = postItem("finder", "FOUND", "Wallet", hoursAgo = 2).also { vector(it, 1.0) }
        val close = postItem("finder", "FOUND", "Purse", hoursAgo = 2).also { vector(it, 0.8, 0.6) }
        val unlike = postItem("finder", "FOUND", "Umbrella", hoursAgo = 2).also { vector(it, 0.0, 1.0) }
        // None of these may appear:
        postItem("owner", "FOUND", "My own found wallet", hoursAgo = 2).also { vector(it, 1.0) }
        postItem("finder", "LOST", "Someone else's lost wallet", hoursAgo = 2).also { vector(it, 1.0) }
        postItem("finder", "FOUND", "Found long before the loss", hoursAgo = 8).also { vector(it, 1.0) }
        postItem("finder", "FOUND", "Hidden wallet", hoursAgo = 2).also { vector(it, 1.0) }
            .also { jdbc.sql("UPDATE items SET hidden_at = now() WHERE id = :id").param("id", it).update() }
        postItem("finder", "FOUND", "Closed wallet", hoursAgo = 2).also { vector(it, 1.0) }
            .also { jdbc.sql("UPDATE items SET status = 'CLOSED' WHERE id = :id").param("id", it).update() }

        val result = matches("owner", lost)

        assertThat(result["method"].asString()).isEqualTo("HYBRID")
        assertThat(result.ids()).containsExactly(same, close, unlike)
        // cosine 1 + same place 0.1 + time 0.2 * exp(-1 h / 24 h)
        assertThat(result["matches"][0]["score"].asDouble()).isCloseTo(1.1 + 0.2 * exp(-1.0 / 24), within(0.001))
    }

    @Test
    fun `when the text is equally alike, place and time decide`() {
        val lost = postItem("owner", "LOST", "Black wallet", hoursAgo = 30, place = library).also { vector(it, 1.0) }
        val elsewhereSoon = postItem("finder", "FOUND", "Wallet", hoursAgo = 29, place = canteen).also { vector(it, 1.0) }
        val samePlaceLate = postItem("finder", "FOUND", "Wallet", hoursAgo = 10, place = library).also { vector(it, 1.0) }
        val sameBuildingSoon = postItem("finder", "FOUND", "Wallet", hoursAgo = 29, place = readingHall).also { vector(it, 1.0) }

        // 1.05 + 0.192 > 1 + 0.192 > 1.1 + 0.2 * exp(-20/24) = 1.187
        assertThat(matches("owner", lost).ids()).containsExactly(sameBuildingSoon, elsewhereSoon, samePlaceLate)
    }

    @Test
    fun `a finder sees lost reports, and not ones lost long after it was found`() {
        val found = postItem("finder", "FOUND", "Keys", hoursAgo = 10).also { vector(it, 1.0) }
        val lostBefore = postItem("owner", "LOST", "Keys", hoursAgo = 20).also { vector(it, 1.0) }
        val lostJustAfter = postItem("owner2", "LOST", "Keys", hoursAgo = 9).also { vector(it, 1.0) } // 1 h: within the slack
        postItem("owner3", "LOST", "Keys", hoursAgo = 4).also { vector(it, 1.0) } // lost 6 h after it was found

        assertThat(matches("finder", found).ids()).containsExactlyInAnyOrder(lostBefore, lostJustAfter)
    }

    @Test
    fun `without a vector yet, it falls back to full-text search`() {
        val lost = postItem("owner", "LOST", "Blue Milton bottle", hoursAgo = 3, description = "Steel, with a dent")
        val bottle = postItem("finder", "FOUND", "Bottle", hoursAgo = 2, description = "Steel bottle near the stairs")
        postItem("finder", "FOUND", "Umbrella", hoursAgo = 2, description = "Black, wooden handle")

        val result = matches("owner", lost)

        assertThat(result["method"].asString()).isEqualTo("TEXT")
        assertThat(result.ids()).containsExactly(bottle)
    }

    @Test
    fun `respects the limit`() {
        val lost = postItem("owner", "LOST", "Wallet", hoursAgo = 3).also { vector(it, 1.0) }
        repeat(7) { postItem("finder", "FOUND", "Wallet $it", hoursAgo = 2).also { id -> vector(id, 1.0) } }

        assertThat(matches("owner", lost).ids()).hasSize(5)
        assertThat(matches("owner", lost, limit = 2).ids()).hasSize(2)
        mvc.perform(get("/api/items/$lost/matches?limit=0").signedInAs("owner")).andExpect(status().isBadRequest)
        mvc.perform(get("/api/items/$lost/matches?limit=21").signedInAs("owner")).andExpect(status().isBadRequest)
    }

    // --- who may ask -----------------------------------------------------------

    @Test
    fun `only the poster and staff see an item's matches`() {
        val lost = postItem("owner", "LOST", "Wallet", hoursAgo = 3)
        mvc.perform(get("/api/items/$lost/matches").signedInAs("stranger")).andExpect(status().isForbidden)

        mvc.perform(get("/api/me").signedInAs("desk")).andExpect(status().isOk)
        jdbc.sql(
            """
            WITH who AS (SELECT set_config('app.changed_by', 'test', true), set_config('app.reason', 'test', true))
            UPDATE users SET role = 'STAFF' FROM who WHERE firebase_uid = 'desk'
            """,
        ).update()
        mvc.perform(get("/api/items/$lost/matches").signedInAs("desk")).andExpect(status().isOk)
    }

    // --- "Not mine" (decision 0031) ---------------------------------------------

    private fun notMine(uid: String, item: UUID, match: UUID) =
        mvc.perform(put("/api/items/$item/matches/$match/not-mine").signedInAs(uid))

    private fun undoNotMine(uid: String, item: UUID, match: UUID) =
        mvc.perform(delete("/api/items/$item/matches/$match/not-mine").signedInAs(uid))

    @Test
    fun `Not mine removes the pair from both sides, the next one moves up, and undo brings it back`() {
        val lost = postItem("owner", "LOST", "Black wallet", hoursAgo = 3).also { vector(it, 1.0) }
        val wrong = postItem("finder", "FOUND", "Wallet", hoursAgo = 2).also { vector(it, 1.0) }
        val next = postItem("finder", "FOUND", "Purse", hoursAgo = 2).also { vector(it, 0.8, 0.6) }

        notMine("owner", lost, wrong).andExpect(status().isNoContent)
        notMine("owner", lost, wrong).andExpect(status().isNoContent) // saying it twice is harmless

        assertThat(matches("owner", lost, limit = 1).ids()).containsExactly(next)
        assertThat(matches("finder", wrong).ids()).doesNotContain(lost)

        undoNotMine("owner", lost, wrong).andExpect(status().isNoContent)
        undoNotMine("owner", lost, wrong).andExpect(status().isNoContent)
        assertThat(matches("owner", lost).ids()).containsExactly(wrong, next)
        assertThat(matches("finder", wrong).ids()).containsExactly(lost)
    }

    @Test
    fun `Not mine also applies to the full-text fallback`() {
        val lost = postItem("owner", "LOST", "Blue bottle", hoursAgo = 3, description = "Steel bottle")
        val bottle = postItem("finder", "FOUND", "Bottle", hoursAgo = 2, description = "Steel bottle near the stairs")

        notMine("owner", lost, bottle).andExpect(status().isNoContent)

        assertThat(matches("owner", lost)["method"].asString()).isEqualTo("TEXT")
        assertThat(matches("owner", lost).ids()).isEmpty()
    }

    @Test
    fun `only the lost report's owner says Not mine, and only about a found item`() {
        val lost = postItem("owner", "LOST", "Wallet", hoursAgo = 3)
        val found = postItem("finder", "FOUND", "Wallet", hoursAgo = 2)
        val otherLost = postItem("owner2", "LOST", "Wallet", hoursAgo = 3)

        notMine("stranger", lost, found).andExpect(status().isForbidden)
        notMine("finder", found, lost).andExpect(status().isBadRequest) // the finder's side
        notMine("owner", lost, otherLost).andExpect(status().isBadRequest)
        notMine("owner", lost, UUID.randomUUID()).andExpect(status().isNotFound)

        // Staff can see an owner's matches, but can't say "Not mine" for them
        mvc.perform(get("/api/me").signedInAs("desk")).andExpect(status().isOk)
        jdbc.sql(
            """
            WITH who AS (SELECT set_config('app.changed_by', 'test', true), set_config('app.reason', 'test', true))
            UPDATE users SET role = 'STAFF' FROM who WHERE firebase_uid = 'desk'
            """,
        ).update()
        notMine("desk", lost, found).andExpect(status().isForbidden)
    }

    @Test
    fun `a closed item has no suggestions`() {
        val lost = postItem("owner", "LOST", "Wallet", hoursAgo = 3).also { vector(it, 1.0) }
        postItem("finder", "FOUND", "Wallet", hoursAgo = 2).also { vector(it, 1.0) }
        jdbc.sql("UPDATE items SET status = 'CLOSED' WHERE id = :id").param("id", lost).update()

        assertThat(matches("owner", lost)["matches"].size()).isZero()
    }
}
