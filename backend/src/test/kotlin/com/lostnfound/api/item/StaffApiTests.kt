package com.lostnfound.api.item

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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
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

/** The staff role (decision 0016): what desk staff can do that members can't, and the audit trail. */
@ApiTest
class StaffApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update() // role_changes go too (ON DELETE CASCADE)
    }

    // --- helpers -------------------------------------------------------------

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    /** Creates the user by calling the API once, then sets their role the way the admin script does. */
    private fun makeStaff(uid: String, role: String = "STAFF", by: String = "test-admin", reason: String = "Main desk") {
        mvc.perform(get("/api/me").signedInAs(uid)).andExpect(status().isOk)
        setRole(uid, role, by, reason)
    }

    private fun setRole(uid: String, role: String, by: String = "test-admin", reason: String = "test") {
        // Same statements as scripts/set-role.ps1, in one transaction so set_config(..., true) applies.
        jdbc.sql(
            """
            WITH who AS (SELECT set_config('app.changed_by', :by, true), set_config('app.reason', :reason, true))
            UPDATE users SET role = :role FROM who WHERE firebase_uid = :uid
            """,
        ).param("by", by).param("reason", reason).param("role", role).param("uid", uid).update()
    }

    private fun foundItem(custody: String) = mapOf(
        "type" to "FOUND",
        "title" to "Black umbrella",
        "description" to "Folding umbrella, wooden handle",
        "category" to "OTHER",
        "placeNote" to "Canteen",
        "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
        "custody" to custody,
    )

    private fun lostItem() = foundItem("WITH_FINDER") + mapOf("type" to "LOST") - "custody"

    private fun post(uid: String, body: Map<String, Any?>) = mvc.perform(
        post("/api/items").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
    )

    private fun createItem(uid: String, body: Map<String, Any?>): String =
        json.readTree(post(uid, body).andExpect(status().isCreated).andReturn().response.contentAsString)
            .get("id").asString()

    private fun setCustody(uid: String, itemId: String, custody: String) = mvc.perform(
        put("/api/items/$itemId/custody").signedInAs(uid)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"custody":"$custody"}"""),
    )

    // --- posting items --------------------------------------------------------

    @Test
    fun `members can't post an item as at the desk`() {
        post("alice", foundItem("AT_DESK")).andExpect(status().isForbidden)
        post("alice", foundItem("WITH_FINDER")).andExpect(status().isCreated)
    }

    @Test
    fun `staff can post items handed in at the desk`() {
        makeStaff("desk")
        post("desk", foundItem("AT_DESK"))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.custody").value("AT_DESK"))
    }

    // --- marking custody ------------------------------------------------------

    @Test
    fun `staff mark a finder's item as handed in, and can undo it`() {
        makeStaff("desk")
        val id = createItem("alice", foundItem("WITH_FINDER"))

        setCustody("desk", id, "AT_DESK").andExpect(status().isOk).andExpect(jsonPath("$.custody").value("AT_DESK"))
        // The finder sees the change on their own item
        mvc.perform(get("/api/items/$id").signedInAs("alice")).andExpect(jsonPath("$.custody").value("AT_DESK"))

        setCustody("desk", id, "WITH_FINDER").andExpect(status().isOk).andExpect(jsonPath("$.custody").value("WITH_FINDER"))
    }

    @Test
    fun `admins count as staff`() {
        makeStaff("boss", role = "ADMIN")
        val id = createItem("alice", foundItem("WITH_FINDER"))
        setCustody("boss", id, "AT_DESK").andExpect(status().isOk)
    }

    @Test
    fun `members can't change custody, not even on their own item`() {
        val id = createItem("alice", foundItem("WITH_FINDER"))
        setCustody("alice", id, "AT_DESK").andExpect(status().isForbidden)
        setCustody("bob", id, "AT_DESK").andExpect(status().isForbidden)
    }

    @Test
    fun `custody applies only to open found items`() {
        makeStaff("desk")
        val lost = createItem("alice", lostItem())
        setCustody("desk", lost, "AT_DESK").andExpect(status().isBadRequest)

        val returned = createItem("alice", foundItem("WITH_FINDER"))
        jdbc.sql("UPDATE items SET status = 'RETURNED' WHERE id = CAST(:id AS uuid)").param("id", returned).update()
        setCustody("desk", returned, "AT_DESK").andExpect(status().isConflict)

        setCustody("desk", "00000000-0000-0000-0000-000000000000", "AT_DESK").andExpect(status().isNotFound)
    }

    @Test
    fun `removing the staff role takes effect on the next request`() {
        makeStaff("desk")
        val id = createItem("alice", foundItem("WITH_FINDER"))
        setCustody("desk", id, "AT_DESK").andExpect(status().isOk)

        setRole("desk", "MEMBER", reason = "Left the desk")
        // Same token as before: the role comes from the database, not the token
        setCustody("desk", id, "WITH_FINDER").andExpect(status().isForbidden)
    }

    @Test
    fun `staff can delete any item, members only their own`() {
        makeStaff("desk")
        val id = createItem("alice", foundItem("WITH_FINDER"))
        mvc.perform(delete("/api/items/$id").signedInAs("bob")).andExpect(status().isForbidden)
        mvc.perform(delete("/api/items/$id").signedInAs("desk")).andExpect(status().isNoContent)
    }

    // --- audit trail ----------------------------------------------------------

    @Test
    fun `every role change is recorded with who, why and the old and new role`() {
        makeStaff("desk", by = "harish", reason = "Main gate desk")
        setRole("desk", "MEMBER", by = "harish", reason = "Left the desk")
        setRole("desk", "MEMBER", by = "harish", reason = "No-op") // same role: not recorded

        val rows = jdbc.sql(
            """
            SELECT c.old_role, c.new_role, c.changed_by, c.reason
            FROM role_changes c JOIN users u ON u.id = c.user_id
            WHERE u.firebase_uid = 'desk' ORDER BY c.id
            """,
        ).query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)) }.list()

        assertThat(rows).containsExactly(
            listOf("MEMBER", "STAFF", "harish", "Main gate desk"),
            listOf("STAFF", "MEMBER", "harish", "Left the desk"),
        )
    }

    @Test
    fun `a change made by hand without the script is still recorded, under the database login`() {
        mvc.perform(get("/api/me").signedInAs("desk")).andExpect(status().isOk)
        jdbc.sql("UPDATE users SET role = 'STAFF' WHERE firebase_uid = 'desk'").update()

        val by = jdbc.sql("SELECT changed_by FROM role_changes").query(String::class.java).single()
        assertThat(by).isNotBlank() // Testcontainers' database user
    }
}
