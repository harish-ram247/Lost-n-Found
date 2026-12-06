package com.lostnfound.api.match

import com.lostnfound.api.ApiTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Push alerts for strong matches (decision 0030). Vectors are written by hand, as in
 * [MatchApiTests]: the same vector at the same place an hour apart scores about 1.29, well over
 * the 0.85 cut-off; a vector at 60 degrees, elsewhere, scores about 0.69, under it.
 */
@ApiTest
class MatchAlertTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var job: MatchAlertJob

    lateinit var mvc: MockMvc
    lateinit var library: UUID
    lateinit var canteen: UUID

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update() // and their notifications
        jdbc.sql("DELETE FROM places WHERE name LIKE 'Alert test %'").update()
        library = place("Alert test library", "central")
        canteen = place("Alert test canteen", "food-court")
    }

    // --- helpers -------------------------------------------------------------

    private fun place(name: String, building: String): UUID =
        jdbc.sql("INSERT INTO places (name, building) VALUES (:n, :b) RETURNING id")
            .param("n", name).param("b", building).query(UUID::class.java).single()

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun postItem(uid: String, type: String, title: String, hoursAgo: Long, place: UUID = library): UUID {
        val body = mapOf(
            "type" to type, "title" to title, "description" to "No more details", "category" to "OTHER",
            "placeId" to place, "eventTime" to Instant.now().minus(hoursAgo, ChronoUnit.HOURS).toString(),
            "custody" to if (type == "FOUND") "WITH_FINDER" else null,
        )
        val response = mvc.perform(
            post("/api/items").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return UUID.fromString(json.readTree(response)["id"].asString())
    }

    /** Stores a vector the way the embedding job would, not yet checked for alerts. */
    private fun vector(item: UUID, x: Double, y: Double = 0.0) {
        val numbers = DoubleArray(384).also { it[0] = x; it[1] = y }
        jdbc.sql(
            "INSERT INTO item_embeddings (item_id, model_name, embedding) VALUES (:id, 'sentence-transformers/all-MiniLM-L6-v2', CAST(:v AS vector))",
        ).param("id", item).param("v", numbers.joinToString(",", "[", "]")).update()
    }

    private val strong = 1.0 to 0.0
    private val weak = 0.5 to 0.866 // cosine 0.5

    private fun lost(uid: String, hoursAgo: Long = 3, v: Pair<Double, Double> = strong, place: UUID = library) =
        postItem(uid, "LOST", "Black wallet", hoursAgo, place).also { vector(it, v.first, v.second) }

    private fun found(uid: String = "finder", hoursAgo: Long = 2, v: Pair<Double, Double> = strong, place: UUID = library) =
        postItem(uid, "FOUND", "Wallet", hoursAgo, place).also { vector(it, v.first, v.second) }

    data class Sent(val type: String, val body: String, val itemId: String, val matchItemId: String?)

    private fun notificationsOf(uid: String): List<Sent> =
        jdbc.sql(
            """
            SELECT n.type, n.body, n.data ->> 'itemId' AS item_id, n.data ->> 'matchItemId' AS match_id
            FROM notifications n JOIN users u ON u.id = n.user_id
            WHERE u.firebase_uid = :uid ORDER BY n.created_at
            """,
        ).param("uid", uid)
            .query { rs, _ -> Sent(rs.getString("type"), rs.getString("body"), rs.getString("item_id"), rs.getString("match_id")) }
            .list()

    private fun alertRows(lost: UUID): List<Boolean> =
        jdbc.sql("SELECT notified FROM match_alerts WHERE lost_item_id = :id ORDER BY score DESC")
            .param("id", lost).query { rs, _ -> rs.getBoolean("notified") }.list()

    // --- who is told, and when ------------------------------------------------

    @Test
    fun `a strong found item alerts the lost report's owner, and nobody else`() {
        val wallet = lost("owner")
        job.run() // the lost report alone: nothing to match yet
        val match = found()
        found(v = weak, place = canteen) // a possible match: app only

        val result = job.run()

        assertThat(result.pushed).isEqualTo(1)
        val sent = notificationsOf("owner")
        assertThat(sent).containsExactly(
            Sent("MATCH_FOUND", "Someone found something that looks like your \"Black wallet\". Check if it's yours.", wallet.toString(), match.toString()),
        )
        assertThat(notificationsOf("finder")).isEmpty()
        assertThat(alertRows(wallet)).containsExactly(true)
    }

    @Test
    fun `a lost report posted after the item was found alerts its owner too`() {
        val match = found(hoursAgo = 2)
        job.run()
        val wallet = lost("owner", hoursAgo = 4)

        job.run()

        assertThat(notificationsOf("owner").map { it.itemId to it.matchItemId }).containsExactly(wallet.toString() to match.toString())
    }

    @Test
    fun `a pair is alerted once, even when both items are checked in the same run`() {
        lost("owner")
        found()

        job.run()
        job.run()

        assertThat(notificationsOf("owner")).hasSize(1)
    }

    @Test
    fun `a vector is checked once`() {
        lost("owner")
        found()

        assertThat(job.run().checked).isEqualTo(2)
        assertThat(job.run().checked).isZero()
        val unchecked = jdbc.sql("SELECT count(*) FROM item_embeddings WHERE alerts_checked_at IS NULL").query(Int::class.java).single()
        assertThat(unchecked).isZero()
    }

    @Test
    fun `if queueing the push fails, nothing of the check is kept, and the next run alerts`() {
        val wallet = lost("owner")
        job.run()
        val match = found()
        // Make the last step of the check fail for real, inside its transaction
        jdbc.sql("ALTER TABLE notifications ADD CONSTRAINT test_no_match_alerts CHECK (type <> 'MATCH_FOUND')").update()
        try {
            assertThat(job.run().failed).isEqualTo(1)
        } finally {
            jdbc.sql("ALTER TABLE notifications DROP CONSTRAINT test_no_match_alerts").update()
        }
        // The pair was recorded and the vector marked checked before the failure; both rolled back
        assertThat(alertRows(wallet)).isEmpty()
        val unchecked = jdbc.sql("SELECT alerts_checked_at IS NULL FROM item_embeddings WHERE item_id = :id")
            .param("id", match).query { rs, _ -> rs.getBoolean(1) }.single()
        assertThat(unchecked).isTrue()

        assertThat(job.run().pushed).isEqualTo(1)
        assertThat(notificationsOf("owner")).hasSize(1)
    }

    // --- limits ----------------------------------------------------------------

    @Test
    fun `at most three pushes per lost report a day, and the rest are recorded but not pushed`() {
        val wallet = lost("owner")
        job.run()
        repeat(4) { found("finder$it") }

        job.run()

        assertThat(notificationsOf("owner")).hasSize(3)
        assertThat(alertRows(wallet)).hasSize(4).containsOnlyOnce(false)
        // Another owner's report has its own cap
        lost("owner2")
        job.run()
        assertThat(notificationsOf("owner2")).hasSize(3)
    }

    @Test
    fun `pushes older than a day don't count against the cap`() {
        val wallet = lost("owner")
        job.run()
        repeat(3) { found("finder$it") }
        job.run()
        jdbc.sql("UPDATE match_alerts SET created_at = created_at - interval '25 hours' WHERE lost_item_id = :id").param("id", wallet).update()

        found("latefinder")
        job.run()

        assertThat(notificationsOf("owner")).hasSize(4)
    }

    @Test
    fun `a closed or hidden lost report gets no alert`() {
        val closed = lost("owner")
        val hidden = lost("owner2")
        job.run()
        jdbc.sql("UPDATE items SET status = 'CLOSED' WHERE id = :id").param("id", closed).update()
        jdbc.sql("UPDATE items SET hidden_at = now() WHERE id = :id").param("id", hidden).update()

        found()
        job.run()

        assertThat(notificationsOf("owner")).isEmpty()
        assertThat(notificationsOf("owner2")).isEmpty()
    }

    @Test
    fun `a pair the owner said Not mine to is never alerted`() {
        val wallet = lost("owner")
        job.run()
        val match = postItem("finder", "FOUND", "Wallet", hoursAgo = 2) // no vector yet
        mvc.perform(put("/api/items/$wallet/matches/$match/not-mine").signedInAs("owner")).andExpect(status().isNoContent)
        vector(match, 1.0)

        job.run()

        assertThat(notificationsOf("owner")).isEmpty()
        assertThat(alertRows(wallet)).isEmpty()
    }

    @Test
    fun `a found item that is no longer open alerts nobody`() {
        lost("owner")
        job.run()
        val match = found()
        jdbc.sql("UPDATE items SET status = 'CLAIMED' WHERE id = :id").param("id", match).update()

        job.run()

        assertThat(notificationsOf("owner")).isEmpty()
    }
}
