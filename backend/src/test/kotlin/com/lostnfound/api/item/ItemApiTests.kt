package com.lostnfound.api.item

import com.lostnfound.api.TestcontainersConfiguration
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The items API end to end: HTTP request -> security -> controller -> real PostgreSQL.
 * Sign-in is simulated with test tokens (`jwt()`), so no Firebase project is needed;
 * FirebaseTokenValidatorTest covers checking real tokens.
 */
@SpringBootTest(
    properties = [
        "app.auth.firebase-project-id=lostnfound-test",
        "app.auth.allowed-email-domains=campus.test",
        "app.photos.dir=build/test-photos",
        "app.cleanup.enabled=false",
    ],
)
@Import(TestcontainersConfiguration::class)
class ItemApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
    }

    // --- helpers -------------------------------------------------------------

    private fun MockHttpServletRequestBuilder.signedInAs(
        uid: String,
        email: String = "$uid@campus.test",
        verified: Boolean = true,
    ) = with(jwt().jwt { it.subject(uid).claim("email", email).claim("email_verified", verified) })

    private fun foundItem(title: String = "Blue water bottle") = mapOf(
        "type" to "FOUND",
        "title" to title,
        "description" to "Steel bottle with a sticker",
        "category" to "BOTTLE",
        "placeNote" to "Library, 2nd floor",
        "eventTime" to Instant.now().minus(2, ChronoUnit.HOURS).toString(),
        "custody" to "AT_DESK",
    )

    private fun createItem(uid: String, body: Map<String, Any?> = foundItem()): String {
        val response = mvc.perform(
            post("/api/items").signedInAs(uid)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(response).get("id").asString()
    }

    // --- who may use the API -------------------------------------------------

    @Test
    fun `requests without a sign-in token are rejected`() {
        mvc.perform(get("/api/items")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `unverified email addresses are rejected`() {
        mvc.perform(get("/api/items").signedInAs("u1", verified = false))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `email addresses outside the campus domain are rejected`() {
        mvc.perform(get("/api/items").signedInAs("u1", email = "someone@gmail.com"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `first request creates the user`() {
        mvc.perform(get("/api/me").signedInAs("alice"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email").value("alice@campus.test"))
            .andExpect(jsonPath("$.role").value("MEMBER"))
    }

    // --- creating items -----------------------------------------------------

    @Test
    fun `a reported item appears in the feed, marked as mine only for its reporter`() {
        createItem("alice")

        mvc.perform(get("/api/items").signedInAs("alice"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items", hasSize<Any>(1)))
            .andExpect(jsonPath("$.items[0].title").value("Blue water bottle"))
            .andExpect(jsonPath("$.items[0].mine").value(true))

        mvc.perform(get("/api/items").signedInAs("bob"))
            .andExpect(jsonPath("$.items[0].mine").value(false))
    }

    @Test
    fun `a found item must say who holds it`() {
        val body = foundItem() - "custody"
        mvc.perform(
            post("/api/items").signedInAs("alice")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)),
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `a title that is too short is rejected`() {
        mvc.perform(
            post("/api/items").signedInAs("alice")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(foundItem(title = "ab"))),
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `items can't be dated in the future`() {
        val body = foundItem() + ("eventTime" to Instant.now().plus(1, ChronoUnit.DAYS).toString())
        mvc.perform(
            post("/api/items").signedInAs("alice")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)),
        ).andExpect(status().isBadRequest)
    }

    // --- ownership ----------------------------------------------------------

    @Test
    fun `only the reporter can delete an item`() {
        val id = createItem("alice")

        mvc.perform(delete("/api/items/$id").signedInAs("bob")).andExpect(status().isForbidden)
        mvc.perform(delete("/api/items/$id").signedInAs("alice")).andExpect(status().isNoContent)
        mvc.perform(get("/api/items/$id").signedInAs("alice")).andExpect(status().isNotFound)
    }

    // --- the feed -----------------------------------------------------------

    @Test
    fun `the feed pages through items without repeating any`() {
        val ids = (1..3).map { createItem("alice", foundItem(title = "Item number $it")) }

        val first = json.readTree(
            mvc.perform(get("/api/items?limit=2").signedInAs("alice"))
                .andExpect(jsonPath("$.items", hasSize<Any>(2)))
                .andReturn().response.contentAsString,
        )
        val cursor = first.get("nextCursor").asString()

        val second = json.readTree(
            mvc.perform(get("/api/items?limit=2&cursor=$cursor").signedInAs("alice"))
                .andExpect(jsonPath("$.items", hasSize<Any>(1)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()))
                .andReturn().response.contentAsString,
        )

        val seen = (first.get("items") + second.get("items")).map { it.get("id").asString() }
        kotlin.test.assertEquals(ids.reversed(), seen, "newest first, each item exactly once")
    }

    @Test
    fun `the feed can be filtered by type`() {
        createItem("alice")

        mvc.perform(get("/api/items?type=LOST").signedInAs("alice"))
            .andExpect(jsonPath("$.items", hasSize<Any>(0)))
        mvc.perform(get("/api/items?type=FOUND").signedInAs("alice"))
            .andExpect(jsonPath("$.items", hasSize<Any>(1)))
    }

    // --- my items -------------------------------------------------------------

    @Test
    fun `my items lists only my reports, including expired and closed ones`() {
        val open = createItem("alice")
        val expired = createItem("alice", foundItem(title = "Old umbrella"))
        val closed = createItem("alice", foundItem(title = "Returned keys"))
        createItem("bob", foundItem(title = "Bob's charger"))
        jdbc.sql("UPDATE items SET expires_at = now() - interval '1 day', created_at = now() - interval '31 days' WHERE id = CAST(:id AS uuid)")
            .param("id", expired).update()
        jdbc.sql("UPDATE items SET status = 'CLOSED' WHERE id = CAST(:id AS uuid)").param("id", closed).update()

        val body = json.readTree(
            mvc.perform(get("/api/me/items").signedInAs("alice"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.items", hasSize<Any>(3)))
                .andReturn().response.contentAsString,
        )
        val items = body.get("items").let { arr -> (0 until arr.size()).map { arr.get(it) } }
        kotlin.test.assertEquals(setOf(open, expired, closed), items.map { it.get("id").asString() }.toSet())
        kotlin.test.assertTrue(items.all { it.get("mine").asBoolean() })

        // The public feed still hides the expired and closed ones.
        mvc.perform(get("/api/items").signedInAs("alice")).andExpect(jsonPath("$.items", hasSize<Any>(2)))
    }

    @Test
    fun `my items pages like the feed`() {
        repeat(3) { createItem("alice", foundItem(title = "Item number $it")) }
        val first = json.readTree(
            mvc.perform(get("/api/me/items?limit=2").signedInAs("alice"))
                .andExpect(jsonPath("$.items", hasSize<Any>(2)))
                .andReturn().response.contentAsString,
        )
        mvc.perform(get("/api/me/items?limit=2&cursor=${first.get("nextCursor").asString()}").signedInAs("alice"))
            .andExpect(jsonPath("$.items", hasSize<Any>(1)))
            .andExpect(jsonPath("$.nextCursor").value(nullValue()))
    }
}
