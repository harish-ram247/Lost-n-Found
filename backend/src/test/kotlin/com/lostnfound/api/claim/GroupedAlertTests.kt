package com.lostnfound.api.claim

import com.lostnfound.api.ApiTest
import com.lostnfound.api.RecordingPushSender
import com.lostnfound.api.notify.NotificationOutboxJob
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Grouped claim alerts (decision 0021): one push per item until the decider has looked. */
@ApiTest
class GroupedAlertTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var sender: RecordingPushSender
    @Autowired lateinit var job: NotificationOutboxJob

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
        sender.reset()
    }

    // --- helpers -------------------------------------------------------------

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun MockHttpServletRequestBuilder.json(body: Any) =
        contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))

    private fun device(uid: String) {
        mvc.perform(put("/api/me/devices").signedInAs(uid).json(mapOf("fid" to "$uid-phone"))).andExpect(status().isNoContent)
    }

    private fun makeStaff(uid: String) {
        mvc.perform(get("/api/me").signedInAs(uid)).andExpect(status().isOk)
        jdbc.sql("UPDATE users SET role = 'STAFF' WHERE firebase_uid = :uid").param("uid", uid).update()
    }

    private fun foundItem(uid: String, title: String = "Book", custody: String = "WITH_FINDER"): String {
        val body = mapOf(
            "type" to "FOUND", "title" to title, "description" to "TOC book", "category" to "BOOKS",
            "placeNote" to "Tea express", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
            "custody" to custody,
        )
        val response = mvc.perform(post("/api/items").signedInAs(uid).json(body))
            .andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(response).get("id").asString()
    }

    private fun claim(uid: String, itemId: String) {
        mvc.perform(post("/api/items/$itemId/claims").signedInAs(uid).json(mapOf("answer" to "It is blue")))
            .andExpect(status().isCreated)
    }

    private data class Row(val title: String, val body: String, val count: Int, val push: String)

    private fun notificationsOf(uid: String): List<Row> =
        jdbc.sql(
            """
            SELECT n.title, n.body, n.group_count, n.push_status FROM notifications n JOIN users u ON u.id = n.user_id
            WHERE u.firebase_uid = :uid ORDER BY n.created_at
            """,
        ).param("uid", uid).query { rs, _ ->
            Row(rs.getString("title"), rs.getString("body"), rs.getInt("group_count"), rs.getString("push_status"))
        }.list()

    /** What the app does when the user opens the notification list. */
    private fun readAll(uid: String) {
        val ids = jdbc.sql(
            "SELECT n.id::text FROM notifications n JOIN users u ON u.id = n.user_id WHERE u.firebase_uid = :uid",
        ).param("uid", uid).query(String::class.java).list()
        mvc.perform(post("/api/me/notifications/read").signedInAs(uid).json(mapOf("ids" to ids)))
            .andExpect(status().isNoContent)
    }

    private fun pushesTo(uid: String) = sender.sent.filter { it.first == "$uid-phone" }.map { it.second }

    // --- tests -----------------------------------------------------------------

    @Test
    fun `claims that arrive before the push goes out become one push with the count`() {
        device("finder")
        val item = foundItem("finder")
        claim("a", item)
        claim("b", item)
        claim("c", item)

        assertThat(notificationsOf("finder")).containsExactly(
            Row("New claims", "3 people say \"Book\" is theirs. Check their answers.", 3, "PENDING"),
        )
        job.run()
        assertThat(pushesTo("finder").map { it.body }).containsExactly("3 people say \"Book\" is theirs. Check their answers.")
    }

    @Test
    fun `after the first push, more claims update the notification without pushing again`() {
        device("finder")
        val item = foundItem("finder")
        claim("a", item)
        job.run()
        claim("b", item)
        job.run()

        assertThat(pushesTo("finder")).hasSize(1)
        assertThat(pushesTo("finder").single().body).isEqualTo("Someone says \"Book\" is theirs. Check their answer.")
        assertThat(notificationsOf("finder")).containsExactly(
            Row("New claims", "2 people say \"Book\" is theirs. Check their answers.", 2, "SENT"),
        )
    }

    @Test
    fun `once the finder has read it, the next claim pushes again`() {
        device("finder")
        val item = foundItem("finder")
        claim("a", item)
        job.run()
        readAll("finder")

        claim("b", item)
        job.run()

        assertThat(pushesTo("finder")).hasSize(2)
        assertThat(notificationsOf("finder").map { it.count }).containsExactly(1, 1)
    }

    @Test
    fun `each item is its own group`() {
        device("finder")
        val book = foundItem("finder", title = "Book")
        val bottle = foundItem("finder", title = "Bottle")
        claim("a", book)
        claim("a", bottle)
        job.run()

        assertThat(pushesTo("finder").map { it.body }).containsExactlyInAnyOrder(
            "Someone says \"Book\" is theirs. Check their answer.",
            "Someone says \"Bottle\" is theirs. Check their answer.",
        )
    }

    @Test
    fun `each desk staff member has their own group`() {
        makeStaff("desk1")
        makeStaff("desk2")
        device("desk1")
        device("desk2")
        val item = foundItem("desk1", custody = "AT_DESK")
        claim("a", item)
        job.run()
        readAll("desk1") // desk1 has looked; desk2 hasn't

        claim("b", item)
        job.run()

        assertThat(pushesTo("desk1")).hasSize(2)
        assertThat(pushesTo("desk2")).hasSize(1)
        assertThat(notificationsOf("desk2").single().count).isEqualTo(2)
    }

    @Test
    fun `claims made at the same moment still make one notification`() {
        val item = foundItem("finder")
        val start = CountDownLatch(1)
        val threads = (1..4).map { n -> thread { start.await(); claim("user$n", item) } }
        start.countDown()
        threads.forEach { it.join(30_000) }

        assertThat(notificationsOf("finder").map { it.count }).containsExactly(4)
    }
}
