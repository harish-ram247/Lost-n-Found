package com.lostnfound.api.cleanup

import com.lostnfound.api.TestcontainersConfiguration
import com.lostnfound.api.photo.PhotoStorage
import com.lostnfound.api.photo.TestImages
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The nightly cleanup (decision 0014) against real PostgreSQL. Same settings as the API tests, so they share one app. */
@SpringBootTest(
    properties = [
        "app.auth.firebase-project-id=lostnfound-test",
        "app.auth.allowed-email-domains=campus.test",
        "app.photos.dir=build/test-photos",
        "app.cleanup.enabled=false",
    ],
)
@Import(TestcontainersConfiguration::class)
class ExpiredItemCleanupTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var storage: PhotoStorage
    @Autowired lateinit var cleanup: ExpiredItemCleanup
    @Autowired lateinit var tx: TransactionTemplate

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
    }

    private fun <B : AbstractMockHttpServletRequestBuilder<B>> B.signedInAs(uid: String): B =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun createItem(title: String = "Grey hoodie"): String {
        val body = mapOf(
            "type" to "LOST", "title" to title, "description" to "Size M", "category" to "CLOTHING",
            "placeNote" to "Gym", "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
        )
        val response = mvc.perform(
            post("/api/items").signedInAs("alice").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(response).get("id").asString()
    }

    private fun addPhoto(itemId: String): String {
        val response = mvc.perform(
            multipart("/api/items/$itemId/photos")
                .file(MockMultipartFile("photo", "p.jpg", "image/jpeg", TestImages.jpeg()))
                .signedInAs("alice"),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(response).get("id").asString()
    }

    /** Pretend the item expired [days] days ago. created_at moves too, to satisfy the expiry-after-creation rule. */
    private fun expire(itemId: String, days: Long) {
        jdbc.sql(
            """
            UPDATE items SET created_at = now() - make_interval(days => :days + 30),
                             expires_at = now() - make_interval(days => :days)
            WHERE id = CAST(:id AS uuid)
            """,
        ).param("days", days.toInt()).param("id", itemId).update()
    }

    private fun exists(itemId: String) =
        jdbc.sql("SELECT count(*) FROM items WHERE id = CAST(:id AS uuid)").param("id", itemId).query(Int::class.java).single() == 1

    @Test
    fun `deletes items more than 7 days past expiry, with their photos, and keeps the rest`() {
        val old = createItem("Old umbrella")
        val oldPhoto = addPhoto(old)
        expire(old, days = 10)
        val recent = createItem("Recently expired")
        expire(recent, days = 3)
        val live = createItem("Still in the feed")

        val result = cleanup.run()

        assertEquals(ExpiredItemCleanup.Result(items = 1, photos = 1), result)
        assertEquals(false, exists(old))
        assertNull(storage.load("$oldPhoto/large.jpg"), "photo file deleted")
        assertNull(storage.load("$oldPhoto/thumb.jpg"))
        assertEquals(true, exists(recent), "still within the 7-day grace period")
        assertEquals(true, exists(live))
    }

    @Test
    fun `works through a backlog in batches`() {
        val ids = (1..5).map { createItem("Item number $it").also { id -> expire(id, days = 20) } }

        val result = cleanup.run(batchSize = 2)

        assertEquals(5, result.items)
        ids.forEach { assertEquals(false, exists(it)) }
    }

    @Test
    fun `skips rows another server is already deleting, instead of waiting`() {
        val held = createItem("Locked by the other server")
        val free = createItem("Free to delete")
        expire(held, days = 10)
        expire(free, days = 10)

        // Another "server" locks one row and keeps its transaction open
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val other = thread {
            tx.execute {
                jdbc.sql("SELECT id FROM items WHERE id = CAST(:id AS uuid) FOR UPDATE").param("id", held).query().listOfRows()
                locked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        locked.await(10, TimeUnit.SECONDS)

        val started = System.nanoTime()
        val result = cleanup.run()
        val waited = Duration.ofNanos(System.nanoTime() - started)
        release.countDown()
        other.join()

        assertEquals(1, result.items)
        assertEquals(false, exists(free))
        assertEquals(true, exists(held), "the locked row was skipped, not deleted twice")
        assert(waited < Duration.ofSeconds(5)) { "the job must not wait for the other lock (took $waited)" }
    }

    @Test
    fun `responses say when an item will be deleted`() {
        val id = createItem()
        val body = json.readTree(
            mvc.perform(get("/api/items/$id").signedInAs("alice")).andReturn().response.contentAsString,
        )
        val expires = Instant.parse(body.get("expiresAt").asString())
        val deletes = Instant.parse(assertNotNull(body.get("deletesAt")).asString())
        assertEquals(Duration.ofDays(7), Duration.between(expires, deletes))
    }
}
