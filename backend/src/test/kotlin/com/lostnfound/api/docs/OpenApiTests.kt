package com.lostnfound.api.docs

import com.lostnfound.api.ApiTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The OpenAPI description (decision 0015), with docs switched on as in local development. */
@ApiTest
class OpenApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var json: JsonMapper

    private fun spec(): JsonNode {
        val mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        // No token: the description itself is public when docs are on
        val body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk).andReturn().response.contentAsString
        return json.readTree(body)
    }

    private fun JsonNode.fieldNames(): List<String> = properties().map { it.key }

    @Test
    fun `lists every API endpoint and nothing else`() {
        val paths = spec().get("paths").fieldNames().toSet()
        assertEquals(
            setOf(
                "/api/me", "/api/me/items", "/api/me/devices", "/api/me/devices/test", "/api/places",
                "/api/items", "/api/items/{id}", "/api/items/{id}/custody", "/api/items/{id}/matches", "/api/items/{id}/matches/{matchId}/not-mine", "/api/items/{itemId}/photos", "/api/photos/{id}",
                "/api/items/{itemId}/claims", "/api/me/claims", "/api/me/notifications", "/api/me/notifications/read",
                "/api/claims/{id}/approve", "/api/claims/{id}/reject", "/api/claims/{id}/withdraw",
                "/api/items/{itemId}/reports", "/api/admin/reports", "/api/admin/items/{itemId}/restore",
                "/api/admin/users", "/api/admin/users/{userId}/block", "/api/admin/users/{userId}/unblock",
            ),
            paths,
        )
    }

    @Test
    fun `every endpoint needs the Firebase bearer token`() {
        val spec = spec()
        val scheme = spec.get("components").get("securitySchemes").get("firebase")
        assertEquals("http", scheme.get("type").asString())
        assertEquals("bearer", scheme.get("scheme").asString())
        assertEquals("firebase", spec.get("security").get(0).fieldNames().single())
    }

    @Test
    fun `the signed-in user is not shown as a request parameter`() {
        // AppUser comes from the token; listing it would tell clients to send it themselves
        val text = spec().toString()
        assertFalse(text.contains("AppUser"))
        assertFalse(text.contains("firebaseUid"))
    }

    @Test
    fun `item responses document the photo and deletion fields`() {
        val item = spec().get("components").get("schemas").get("ItemResponse").get("properties").fieldNames()
        assertTrue("photos" in item && "deletesAt" in item && "mine" in item, "ItemResponse fields: $item")
        assertFalse("reporterId" in item, "the reporter's identity is never exposed")
    }
}
