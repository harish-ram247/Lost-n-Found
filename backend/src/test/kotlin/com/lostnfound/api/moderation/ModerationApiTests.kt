package com.lostnfound.api.moderation

import com.lostnfound.api.ApiTest
import com.lostnfound.api.RecordingPushSender
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Abuse reports, hidden items, the staff endpoints and blocks (decision 0022). */
@ApiTest
class ModerationApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var sender: RecordingPushSender

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
        jdbc.sql("DELETE FROM moderation_log").update()
        sender.reset()
    }

    // --- helpers -------------------------------------------------------------

    private fun token(uid: String) =
        jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) }

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) = with(token(uid))

    /** The elements of a JSON array (Jackson 3's JsonNode.map means something else). */
    private fun JsonNode.elements(): List<JsonNode> = (0 until size()).map { get(it) }

    private fun MockHttpServletRequestBuilder.json(body: Any) =
        contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))

    private fun signIn(uid: String) {
        mvc.perform(get("/api/me").signedInAs(uid)).andExpect(status().isOk)
    }

    private fun makeStaff(uid: String) {
        signIn(uid)
        jdbc.sql("UPDATE users SET role = 'STAFF' WHERE firebase_uid = :uid").param("uid", uid).update()
    }

    private fun userId(uid: String): String =
        jdbc.sql("SELECT id::text FROM users WHERE firebase_uid = :uid").param("uid", uid).query(String::class.java).single()

    private fun itemBody(title: String = "Blue bottle") = mapOf(
        "type" to "FOUND", "title" to title, "description" to "Steel bottle", "category" to "BOTTLE",
        "placeNote" to "Library", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
        "custody" to "WITH_FINDER",
    )

    private fun postItem(uid: String, title: String = "Blue bottle"): String {
        val body = mvc.perform(post("/api/items").signedInAs(uid).json(itemBody(title)))
            .andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(body).get("id").asString()
    }

    private fun report(uid: String, itemId: String, reason: String = "SPAM", note: String? = null): ResultActions =
        mvc.perform(post("/api/items/$itemId/reports").signedInAs(uid).json(mapOf("reason" to reason, "note" to note)))

    private fun reportBy(itemId: String, vararg uids: String) =
        uids.forEach { report(it, itemId).andExpect(status().isNoContent) }

    private fun feedIds(uid: String): List<String> {
        val body = mvc.perform(get("/api/items").signedInAs(uid)).andExpect(status().isOk).andReturn().response.contentAsString
        return json.readTree(body).get("items").elements().map { it.get("id").asString() }
    }

    private fun logActions(): List<String> =
        jdbc.sql("SELECT action || ':' || coalesce(actor_id::text, 'system') FROM moderation_log ORDER BY created_at")
            .query(String::class.java).list().filterNotNull()

    private fun claim(uid: String, itemId: String): String {
        val body = mvc.perform(post("/api/items/$itemId/claims").signedInAs(uid).json(mapOf("answer" to "It has a dent")))
            .andReturn().response
        assertThat(body.status).isEqualTo(201)
        return json.readTree(body.contentAsString).get("id").asString()
    }

    /** [uid] makes three claims that their finders reject: that pauses claiming (decision 0006). */
    private fun threeRejectedClaims(uid: String) {
        (1..3).forEach { n ->
            val item = postItem("finder$n", "Bottle $n")
            val claimId = claim(uid, item)
            mvc.perform(post("/api/claims/$claimId/reject").signedInAs("finder$n").json(mapOf<String, String>()))
                .andExpect(status().isOk)
        }
    }

    // --- reporting and hiding ---------------------------------------------------

    @Test
    fun `three reports from different people hide the item from everyone but its poster and staff`() {
        makeStaff("desk")
        val item = postItem("poster")
        reportBy(item, "a", "b")
        assertThat(feedIds("viewer")).contains(item) // two isn't enough

        reportBy(item, "c")

        assertThat(feedIds("viewer")).doesNotContain(item)
        mvc.perform(get("/api/items/$item").signedInAs("viewer")).andExpect(status().isNotFound)
        mvc.perform(get("/api/items/$item").signedInAs("poster")).andExpect(jsonPath("$.hidden").value(true))
        mvc.perform(get("/api/items/$item").signedInAs("desk")).andExpect(jsonPath("$.hidden").value(true))
        mvc.perform(post("/api/items/$item/claims").signedInAs("viewer").json(mapOf("answer" to "Mine")))
            .andExpect(status().isNotFound)
        assertThat(logActions()).containsExactly("HIDE_ITEM:system")
        val toStaff = jdbc.sql("SELECT n.type FROM notifications n JOIN users u ON u.id = n.user_id WHERE u.firebase_uid = 'desk'")
            .query(String::class.java).list()
        assertThat(toStaff).containsExactly("ITEMS_HIDDEN")
    }

    @Test
    fun `you can't report your own item, or the same item twice`() {
        val item = postItem("poster")
        report("poster", item).andExpect(status().isBadRequest)
        report("a", item).andExpect(status().isNoContent)
        report("a", item, reason = "OFFENSIVE").andExpect(status().isConflict)
        report("a", "00000000-0000-0000-0000-000000000000").andExpect(status().isNotFound)
    }

    @Test
    fun `one person can report up to 10 items a day`() {
        val items = (1..11).map { postItem("poster", "Bottle $it") }
        items.take(10).forEach { report("reporter", it).andExpect(status().isNoContent) }
        report("reporter", items.last()).andExpect(status().isTooManyRequests)
    }

    @Test
    fun `reports arriving at the same moment hide the item once`() {
        makeStaff("desk")
        val item = postItem("poster")
        (1..5).forEach { signIn("r$it") }
        val start = CountDownLatch(1)
        val threads = (1..5).map { n -> thread { start.await(); report("r$n", item) } }
        start.countDown()
        threads.forEach { it.join(30_000) }

        assertThat(logActions()).containsExactly("HIDE_ITEM:system")
        val notes = jdbc.sql("SELECT count(*) FROM notifications").query(Int::class.java).single()
        assertThat(notes).isEqualTo(1)
    }

    // --- staff review --------------------------------------------------------------

    @Test
    fun `members can't use the staff endpoints`() {
        val item = postItem("poster")
        signIn("victim")
        val victim = userId("victim")
        mvc.perform(get("/api/admin/reports").signedInAs("member")).andExpect(status().isForbidden)
        mvc.perform(get("/api/admin/users").signedInAs("member")).andExpect(status().isForbidden)
        mvc.perform(post("/api/admin/items/$item/restore").signedInAs("member")).andExpect(status().isForbidden)
        mvc.perform(post("/api/admin/users/$victim/block").signedInAs("member").json(mapOf("days" to 7, "reason" to "spam")))
            .andExpect(status().isForbidden)
        mvc.perform(post("/api/admin/users/$victim/unblock").signedInAs("member")).andExpect(status().isForbidden)
    }

    @Test
    fun `the queue shows hidden items first, with reasons but not who reported`() {
        makeStaff("desk")
        val once = postItem("poster", "Reported once")
        val hidden = postItem("spammer", "Buy followers")
        report("a", once, reason = "FAKE", note = "Never existed")
        reportBy(hidden, "a", "b", "c")

        val body = mvc.perform(get("/api/admin/reports").signedInAs("desk")).andExpect(status().isOk)
            .andReturn().response.contentAsString
        val queue = json.readTree(body).get("items")
        assertThat(queue.elements().map { it.get("item").get("id").asString() }).containsExactly(hidden, once)
        assertThat(queue[0].get("item").get("hidden").asBoolean()).isTrue
        assertThat(queue[0].get("postedBy").get("email").asString()).isEqualTo("spammer@campus.test")
        assertThat(queue[0].get("reports").size()).isEqualTo(3)
        assertThat(queue[1].get("reports")[0].get("reason").asString()).isEqualTo("FAKE")
        assertThat(queue[1].get("reports")[0].get("note").asString()).isEqualTo("Never existed")
        assertThat(body).doesNotContain("a@campus.test")
    }

    @Test
    fun `restoring shows the item again, and the same people can't hide it again`() {
        makeStaff("desk")
        val item = postItem("poster")
        reportBy(item, "a", "b", "c")

        mvc.perform(post("/api/admin/items/$item/restore").signedInAs("desk"))
            .andExpect(status().isOk).andExpect(jsonPath("$.hidden").value(false))
        mvc.perform(post("/api/admin/items/$item/restore").signedInAs("desk")).andExpect(status().isOk) // repeat is harmless

        assertThat(feedIds("viewer")).contains(item)
        report("a", item).andExpect(status().isConflict)
        mvc.perform(get("/api/admin/reports").signedInAs("desk")).andExpect(jsonPath("$.items.length()").value(0))
        assertThat(logActions()).containsExactly("HIDE_ITEM:system", "RESTORE_ITEM:${userId("desk")}")
    }

    @Test
    fun `staff removing someone's item is logged`() {
        makeStaff("desk")
        val item = postItem("poster")
        reportBy(item, "a")
        mvc.perform(delete("/api/items/$item").signedInAs("desk")).andExpect(status().isNoContent)
        assertThat(logActions()).containsExactly("REMOVE_ITEM:${userId("desk")}")
    }

    // --- blocks --------------------------------------------------------------------

    @Test
    fun `a blocked user can browse, but not post, claim, upload or report`() {
        makeStaff("desk")
        val theirs = postItem("spammer")
        val other = postItem("poster")
        mvc.perform(post("/api/admin/users/${userId("spammer")}/block").signedInAs("desk").json(mapOf("days" to 7, "reason" to "Fake posts")))
            .andExpect(status().isOk).andExpect(jsonPath("$.blockedReason").value("Fake posts"))

        mvc.perform(get("/api/me").signedInAs("spammer"))
            .andExpect(jsonPath("$.blockedUntil").isNotEmpty).andExpect(jsonPath("$.blockedReason").value("Fake posts"))
        assertThat(feedIds("spammer")).contains(other)
        mvc.perform(post("/api/items").signedInAs("spammer").json(itemBody()))
            .andExpect(status().isForbidden).andExpect(jsonPath("$.detail", containsString("Fake posts")))
        mvc.perform(post("/api/items/$other/claims").signedInAs("spammer").json(mapOf("answer" to "Mine")))
            .andExpect(status().isForbidden)
        report("spammer", other).andExpect(status().isForbidden)
        val photo = MockMultipartFile("photo", "p.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        mvc.perform(multipart("/api/items/$theirs/photos").file(photo).with(token("spammer"))).andExpect(status().isForbidden)
        assertThat(logActions()).containsExactly("BLOCK_USER:${userId("desk")}")
    }

    @Test
    fun `unblocking lets them post again and lifts an automatic claim pause`() {
        makeStaff("desk")
        threeRejectedClaims("claimer")
        val item = postItem("poster")
        mvc.perform(post("/api/items/$item/claims").signedInAs("claimer").json(mapOf("answer" to "Mine")))
            .andExpect(status().isTooManyRequests) // paused after three rejections (decision 0006)

        val user = userId("claimer")
        mvc.perform(post("/api/admin/users/$user/block").signedInAs("desk").json(mapOf("days" to 3, "reason" to "Guessing")))
            .andExpect(status().isOk)
        mvc.perform(post("/api/admin/users/$user/unblock").signedInAs("desk"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.blockedUntil").doesNotExist())
            .andExpect(jsonPath("$.recentRejectedClaims").value(0))

        claim("claimer", item)
        mvc.perform(post("/api/items").signedInAs("claimer").json(itemBody())).andExpect(status().isCreated)
    }

    @Test
    fun `staff can't block staff or themselves, and a block needs a reason and 1 to 365 days`() {
        makeStaff("desk")
        makeStaff("desk2")
        signIn("member")
        val member = userId("member")
        mvc.perform(post("/api/admin/users/${userId("desk2")}/block").signedInAs("desk").json(mapOf("days" to 7, "reason" to "test")))
            .andExpect(status().isForbidden)
        mvc.perform(post("/api/admin/users/${userId("desk")}/block").signedInAs("desk").json(mapOf("days" to 7, "reason" to "test")))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/api/admin/users/$member/block").signedInAs("desk").json(mapOf("days" to 0, "reason" to "test")))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/api/admin/users/$member/block").signedInAs("desk").json(mapOf("days" to 7, "reason" to "")))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `the user list shows people with several rejected claims or reports, and finds anyone by email`() {
        makeStaff("desk")
        threeRejectedClaims("guesser")
        val spam = postItem("spammer", "Spam one")
        val spam2 = postItem("spammer", "Spam two")
        reportBy(spam, "a")
        reportBy(spam2, "b")
        signIn("quiet")

        val body = mvc.perform(get("/api/admin/users").signedInAs("desk")).andExpect(status().isOk).andReturn().response.contentAsString
        val users = json.readTree(body).get("users").elements().associate { it.get("email").asString() to it }
        assertThat(users.keys).containsExactlyInAnyOrder("guesser@campus.test", "spammer@campus.test")
        assertThat(users.getValue("guesser@campus.test").get("recentRejectedClaims").asInt()).isEqualTo(3)
        assertThat(users.getValue("spammer@campus.test").get("openReportsAgainst").asInt()).isEqualTo(2)

        mvc.perform(get("/api/admin/users").param("email", "QUIET@campus.test").signedInAs("desk"))
            .andExpect(jsonPath("$.users.length()").value(1))
            .andExpect(jsonPath("$.users[0].email").value("quiet@campus.test"))
    }
}
