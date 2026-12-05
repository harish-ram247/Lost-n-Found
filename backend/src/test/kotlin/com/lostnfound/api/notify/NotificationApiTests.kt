package com.lostnfound.api.notify

import com.lostnfound.api.ApiTest
import com.lostnfound.api.cleanup.ExpiredItemCleanup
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.context.WebApplicationContext
import java.util.UUID

/** The in-app notification list (decision 0020): your own only, unread count, mark as read, retention. */
@ApiTest
class NotificationApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var outbox: NotificationOutbox
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var cleanup: ExpiredItemCleanup

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update() // notifications go too
    }

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    /** Creates the user through the API, the way the app would on first sign-in. */
    private fun userId(uid: String): UUID {
        mvc.perform(get("/api/me").signedInAs(uid)).andExpect(status().isOk)
        return jdbc.sql("SELECT id FROM users WHERE firebase_uid = :uid").param("uid", uid).query(UUID::class.java).single()
    }

    private fun notify(user: UUID, title: String): UUID = tx.execute {
        outbox.enqueue(user, NotificationType.CLAIM_RECEIVED, title, "Someone says it's theirs.", mapOf("itemId" to "item-1"))
    }!!

    private fun markRead(uid: String, vararg ids: UUID) = mvc.perform(
        post("/api/me/notifications/read").signedInAs(uid)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"ids":[${ids.joinToString { "\"$it\"" }}]}"""),
    )

    @Test
    fun `lists only my notifications, newest first, with the unread count`() {
        val alice = userId("alice")
        notify(alice, "First")
        notify(alice, "Second")
        notify(userId("bob"), "Bob's")

        mvc.perform(get("/api/me/notifications").signedInAs("alice"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.unreadCount").value(2))
            .andExpect(jsonPath("$.notifications.length()").value(2))
            .andExpect(jsonPath("$.notifications[0].title").value("Second"))
            .andExpect(jsonPath("$.notifications[0].read").value(false))
            .andExpect(jsonPath("$.notifications[0].type").value("CLAIM_RECEIVED"))
            .andExpect(jsonPath("$.notifications[0].data.itemId").value("item-1"))
    }

    @Test
    fun `marking read is idempotent and lowers the count`() {
        val alice = userId("alice")
        val first = notify(alice, "First")
        notify(alice, "Second")

        markRead("alice", first).andExpect(status().isNoContent)
        markRead("alice", first).andExpect(status().isNoContent)

        mvc.perform(get("/api/me/notifications").signedInAs("alice"))
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications[1].read").value(true))
    }

    @Test
    fun `nobody can mark someone else's notifications`() {
        val bobs = notify(userId("bob"), "Bob's")
        userId("alice")
        markRead("alice", bobs, UUID.randomUUID()).andExpect(status().isNoContent)
        mvc.perform(get("/api/me/notifications").signedInAs("bob")).andExpect(jsonPath("$.unreadCount").value(1))
    }

    @Test
    fun `rejects bad requests`() {
        userId("alice")
        mvc.perform(get("/api/me/notifications?limit=0").signedInAs("alice")).andExpect(status().isBadRequest)
        mvc.perform(get("/api/me/notifications?limit=101").signedInAs("alice")).andExpect(status().isBadRequest)
        markRead("alice").andExpect(status().isBadRequest) // empty list
        markRead("alice", *Array(101) { UUID.randomUUID() }).andExpect(status().isBadRequest)
        mvc.perform(get("/api/me/notifications")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `the nightly cleanup deletes notifications older than 30 days`() {
        val alice = userId("alice")
        val old = notify(alice, "Old")
        notify(alice, "New")
        jdbc.sql("UPDATE notifications SET created_at = now() - interval '31 days' WHERE id = :id").param("id", old).update()

        assertThat(cleanup.deleteOldNotifications()).isEqualTo(1)
        mvc.perform(get("/api/me/notifications").signedInAs("alice"))
            .andExpect(jsonPath("$.notifications.length()").value(1))
            .andExpect(jsonPath("$.notifications[0].title").value("New"))
    }
}
