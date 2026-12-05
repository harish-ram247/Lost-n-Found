package com.lostnfound.api.claim

import com.lostnfound.api.ApiTest
import com.lostnfound.api.RecordingPushSender
import com.lostnfound.api.notify.NotificationOutboxJob
import com.lostnfound.api.notify.NotificationRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Claims (decision 0018): the state machine, who decides, the spam limits, and the notifications they write. */
@ApiTest
class ClaimApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var sender: RecordingPushSender
    @Autowired lateinit var job: NotificationOutboxJob
    @Autowired lateinit var notifications: NotificationRepository

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update() // claims go too
        jdbc.sql("DELETE FROM users").update() // notifications, devices go too
        sender.reset()
    }

    // --- helpers -------------------------------------------------------------

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun MockHttpServletRequestBuilder.json(body: Any) =
        contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))

    private fun ResultActions.body() = json.readTree(andReturn().response.contentAsString)

    private fun makeStaff(uid: String) {
        mvc.perform(get("/api/me").signedInAs(uid)).andExpect(status().isOk)
        jdbc.sql("UPDATE users SET role = 'STAFF' WHERE firebase_uid = :uid").param("uid", uid).update()
    }

    private fun foundItem(uid: String, custody: String = "WITH_FINDER", question: String? = null, title: String = "Blue water bottle"): String {
        val body = mapOf(
            "type" to "FOUND", "title" to title, "description" to "Steel, dented", "category" to "BOTTLE",
            "placeNote" to "Library", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
            "custody" to custody, "claimQuestion" to question,
        )
        return mvc.perform(post("/api/items").signedInAs(uid).json(body))
            .andExpect(status().isCreated).body().get("id").asString()
    }

    private fun claim(uid: String, itemId: String, answer: String = "There's a sticker of a cat on it") =
        mvc.perform(post("/api/items/$itemId/claims").signedInAs(uid).json(mapOf("answer" to answer)))

    private fun claimId(uid: String, itemId: String): String =
        claim(uid, itemId).andExpect(status().isCreated).body().get("id").asString()

    private fun act(uid: String, claimId: String, action: String) =
        mvc.perform(post("/api/claims/$claimId/$action").signedInAs(uid))

    private fun claimsOn(uid: String, itemId: String) = mvc.perform(get("/api/items/$itemId/claims").signedInAs(uid))

    /** Notification types waiting for a user, oldest first. */
    private fun notificationsFor(uid: String): List<String> =
        jdbc.sql(
            """
            SELECT n.type FROM notifications n JOIN users u ON u.id = n.user_id
            WHERE u.firebase_uid = :uid ORDER BY n.created_at, n.type
            """,
        ).param("uid", uid).query(String::class.java).list().filterNotNull()

    private fun registerDevice(uid: String, fid: String) {
        mvc.perform(put("/api/me/devices").signedInAs(uid).json(mapOf("fid" to fid))).andExpect(status().isNoContent)
    }

    // --- making a claim --------------------------------------------------------

    @Test
    fun `a claim waits for the finder, who sees the answer and is notified`() {
        val item = foundItem("finder")
        claim("owner", item)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.mine").value(true))
            .andExpect(jsonPath("$.question").value(com.lostnfound.api.item.DEFAULT_CLAIM_QUESTION))

        claimsOn("finder", item)
            .andExpect(jsonPath("$.canDecide").value(true))
            .andExpect(jsonPath("$.claims.length()").value(1))
            .andExpect(jsonPath("$.claims[0].answer").value("There's a sticker of a cat on it"))
            .andExpect(jsonPath("$.claims[0].mine").value(false))
        assertThat(notificationsFor("finder")).containsExactly("CLAIM_RECEIVED")
        assertThat(notificationsFor("owner")).isEmpty()
    }

    @Test
    fun `claimants see only their own claim, and nobody else's answer`() {
        val item = foundItem("finder")
        claim("owner", item)
        claim("guesser", item, answer = "It has my name on it")

        claimsOn("owner", item)
            .andExpect(jsonPath("$.canDecide").value(false))
            .andExpect(jsonPath("$.claims.length()").value(1))
            .andExpect(jsonPath("$.claims[0].answer").value("There's a sticker of a cat on it"))
        claimsOn("bystander", item).andExpect(jsonPath("$.claims.length()").value(0))
    }

    @Test
    fun `the claim keeps the finder's own question`() {
        val item = foundItem("finder", question = "What colour is the lid?")
        mvc.perform(get("/api/items/$item").signedInAs("owner")).andExpect(jsonPath("$.claimQuestion").value("What colour is the lid?"))
        claim("owner", item, answer = "Green").andExpect(jsonPath("$.question").value("What colour is the lid?"))
    }

    @Test
    fun `only open found items that aren't yours can be claimed, once`() {
        val item = foundItem("finder")
        claim("finder", item).andExpect(status().isBadRequest)

        val lost = mvc.perform(
            post("/api/items").signedInAs("finder").json(
                mapOf(
                    "type" to "LOST", "title" to "Red umbrella", "description" to "Small", "category" to "OTHER",
                    "placeNote" to "Canteen", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
                ),
            ),
        ).body().get("id").asString()
        claim("owner", lost).andExpect(status().isBadRequest)

        claim("owner", item).andExpect(status().isCreated)
        claim("owner", item).andExpect(status().isConflict)
        claim("owner", "00000000-0000-0000-0000-000000000000").andExpect(status().isNotFound)
        claim("owner", item, answer = " ").andExpect(status().isBadRequest)
    }

    // --- deciding --------------------------------------------------------------

    @Test
    fun `approving closes the item and the other claims, and only then shares emails`() {
        val item = foundItem("finder")
        val winner = claimId("owner", item)
        val other = claimId("guesser", item)

        // Before approval nobody sees an email
        claimsOn("finder", item).andExpect(jsonPath("$.claims[0].contactEmail").doesNotExist())

        act("finder", winner, "approve")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.contactEmail").value("owner@campus.test"))

        mvc.perform(get("/api/items/$item").signedInAs("owner")).andExpect(jsonPath("$.status").value("CLAIMED"))
        mvc.perform(get("/api/me/claims").signedInAs("owner"))
            .andExpect(jsonPath("$.claims[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.claims[0].contactEmail").value("finder@campus.test"))
            .andExpect(jsonPath("$.claims[0].handover").exists())
        mvc.perform(get("/api/me/claims").signedInAs("guesser"))
            .andExpect(jsonPath("$.claims[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.claims[0].decisionNote").value("Another claim was approved."))
            .andExpect(jsonPath("$.claims[0].contactEmail").doesNotExist())

        assertThat(notificationsFor("owner")).containsExactly("CLAIM_APPROVED")
        assertThat(notificationsFor("guesser")).containsExactly("CLAIM_REJECTED")
        act("finder", other, "approve").andExpect(status().isConflict)
        claim("late", item).andExpect(status().isConflict)
    }

    @Test
    fun `repeating a decision is harmless, but a decision can't be reversed`() {
        val item = foundItem("finder")
        val id = claimId("owner", item)
        act("finder", id, "approve").andExpect(status().isOk)
        act("finder", id, "approve").andExpect(status().isOk)
        act("finder", id, "reject").andExpect(status().isConflict)
        act("owner", id, "withdraw").andExpect(status().isConflict)
        assertThat(notificationsFor("owner")).containsExactly("CLAIM_APPROVED") // not twice
    }

    @Test
    fun `only the finder decides an item they hold`() {
        val item = foundItem("finder")
        val id = claimId("owner", item)
        makeStaff("desk")
        act("owner", id, "approve").andExpect(status().isForbidden)
        act("desk", id, "approve").andExpect(status().isForbidden)
        act("bystander", id, "reject").andExpect(status().isForbidden)
        claimsOn("desk", item).andExpect(jsonPath("$.canDecide").value(false))
    }

    @Test
    fun `desk staff decide items held at the desk, and the owner collects with student ID`() {
        makeStaff("desk")
        makeStaff("desk2")
        val item = foundItem("desk", custody = "AT_DESK")
        val id = claimId("owner", item)

        // Every staff member is told; any of them can decide
        assertThat(notificationsFor("desk")).containsExactly("CLAIM_RECEIVED")
        assertThat(notificationsFor("desk2")).containsExactly("CLAIM_RECEIVED")
        act("desk2", id, "approve")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactEmail").value("owner@campus.test"))

        mvc.perform(get("/api/me/claims").signedInAs("owner"))
            .andExpect(jsonPath("$.claims[0].handover").value("Collect it from the security desk. Bring your student ID."))
            .andExpect(jsonPath("$.claims[0].contactEmail").doesNotExist())
    }

    @Test
    fun `when a finder hands the item in, the decision moves to the desk`() {
        makeStaff("desk")
        val item = foundItem("finder")
        val id = claimId("owner", item)
        mvc.perform(put("/api/items/$item/custody").signedInAs("desk").json(mapOf("custody" to "AT_DESK")))
            .andExpect(status().isOk)

        act("finder", id, "approve").andExpect(status().isForbidden)
        claimsOn("desk", item).andExpect(jsonPath("$.canDecide").value(true))
        act("desk", id, "reject").andExpect(status().isOk).andExpect(jsonPath("$.status").value("REJECTED"))
    }

    @Test
    fun `a rejected claimant can't claim the same item again`() {
        val item = foundItem("finder")
        val id = claimId("guesser", item)
        mvc.perform(post("/api/claims/$id/reject").signedInAs("finder").json(mapOf("note" to "The lid is a different colour")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.decisionNote").value("The lid is a different colour"))
        claim("guesser", item).andExpect(status().isConflict)
        assertThat(notificationsFor("guesser")).containsExactly("CLAIM_REJECTED")
    }

    @Test
    fun `claimants can withdraw a pending claim and claim again`() {
        val item = foundItem("finder")
        val id = claimId("owner", item)
        act("guesser", id, "withdraw").andExpect(status().isNotFound) // someone else's claim
        act("owner", id, "withdraw").andExpect(status().isOk).andExpect(jsonPath("$.status").value("WITHDRAWN"))
        act("owner", id, "withdraw").andExpect(status().isOk)
        act("finder", id, "approve").andExpect(status().isConflict)
        claim("owner", item).andExpect(status().isCreated)
    }

    // --- limits (decision 0006) ------------------------------------------------

    @Test
    fun `five claims a day per user`() {
        val items = (1..6).map { foundItem("finder", title = "Bottle number $it") }
        items.take(5).forEach { claim("owner", it).andExpect(status().isCreated) }
        claim("owner", items[5]).andExpect(status().isTooManyRequests)
    }

    @Test
    fun `five pending claims per item`() {
        val item = foundItem("finder")
        (1..5).forEach { claim("user$it", item).andExpect(status().isCreated) }
        claim("user6", item).andExpect(status().isTooManyRequests)
    }

    @Test
    fun `three rejections in a week pause claiming`() {
        val items = (1..4).map { foundItem("finder", title = "Bottle number $it") }
        items.take(3).forEach { act("finder", claimId("guesser", it), "reject").andExpect(status().isOk) }
        claim("guesser", items[3]).andExpect(status().isTooManyRequests)
        claim("honest", items[3]).andExpect(status().isCreated)
    }

    @Test
    fun `losing to another claim doesn't count as a rejection`() {
        val items = (1..4).map { foundItem("finder", title = "Bottle number $it") }
        items.take(3).forEach {
            claim("unlucky", it)
            act("finder", claimId("owner${it.take(4)}", it), "approve").andExpect(status().isOk)
        }
        claim("unlucky", items[3]).andExpect(status().isCreated)
    }

    // --- concurrency -------------------------------------------------------------

    @Test
    fun `two staff approving different claims at the same moment, exactly one wins`() {
        makeStaff("desk1")
        makeStaff("desk2")
        val item = foundItem("desk1", custody = "AT_DESK")
        val a = claimId("alice", item)
        val b = claimId("bob", item)

        val start = CountDownLatch(1)
        val results = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val threads = listOf("desk1" to a, "desk2" to b).map { (staff, claimId) ->
            thread {
                start.await()
                results[staff] = act(staff, claimId, "approve").andReturn().response.status
            }
        }
        start.countDown()
        threads.forEach { it.join(TimeUnit.SECONDS.toMillis(30)) }

        assertThat(results.values).containsExactlyInAnyOrder(200, 409)
        val approved = jdbc.sql("SELECT count(*) FROM claims WHERE status = 'APPROVED'").query(Int::class.java).single()
        assertThat(approved).isEqualTo(1)
    }

    @Test
    fun `the database itself refuses a second approved claim on one item`() {
        val item = foundItem("finder")
        claimId("alice", item)
        claimId("bob", item)
        // Bypass the service, as a bug or a hand-written UPDATE might
        assertThrows<DataIntegrityViolationException> {
            jdbc.sql("UPDATE claims SET status = 'APPROVED', decided_at = now()").update()
        }
    }

    // --- the outbox, end to end (decision 0019) ----------------------------------

    @Test
    fun `a crash between saving a claim and sending its notification loses nothing`() {
        registerDevice("finder", "finder-phone")
        val item = foundItem("finder")
        claimId("owner", item)

        // The server "dies" after the job reserved the row but before it sent anything:
        // the reservation (lease) is taken, then nothing more happens.
        val leased = notifications.leaseDue(Instant.now(), Instant.now().plusSeconds(120), 10)
        assertThat(leased).hasSize(1)
        assertThat(sender.sent).isEmpty()

        // A restarted job leaves it alone while the lease lasts...
        assertThat(job.run().sent).isEqualTo(0)
        // ...and sends it once the lease runs out.
        jdbc.sql("UPDATE notifications SET next_try_at = now() - interval '1 second'").update()
        assertThat(job.run().sent).isEqualTo(1)
        assertThat(sender.sent.map { it.first }).containsExactly("finder-phone")
        assertThat(sender.sent.single().second.data).containsEntry("type", "CLAIM_RECEIVED").containsKey("notificationId")
    }

    @Test
    fun `while FCM is down, claims still work and notifications wait`() {
        registerDevice("finder", "finder-phone")
        sender.failingFids += "finder-phone"
        claim("owner", foundItem("finder")).andExpect(status().isCreated)

        assertThat(job.run().retrying).isEqualTo(1)
        sender.failingFids.clear()
        jdbc.sql("UPDATE notifications SET next_try_at = now() - interval '1 second'").update()
        assertThat(job.run().sent).isEqualTo(1)
    }
}
