package com.lostnfound.api.photo

import com.lostnfound.api.TestcontainersConfiguration
import org.hamcrest.Matchers.hasSize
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Photo upload, viewing and deletion against real PostgreSQL. Same settings as ItemApiTests, so they share one app. */
@SpringBootTest(
    properties = [
        "app.auth.firebase-project-id=lostnfound-test",
        "app.auth.allowed-email-domains=campus.test",
        "app.photos.dir=build/test-photos",
        "app.cleanup.enabled=false",
    ],
)
@Import(TestcontainersConfiguration::class)
class PhotoApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var storage: PhotoStorage

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
    }

    /** Works for normal and multipart requests; in Spring 7 both extend AbstractMockHttpServletRequestBuilder. */
    private fun <B : AbstractMockHttpServletRequestBuilder<B>> B.signedInAs(uid: String): B =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun createItem(uid: String): String {
        val body = mapOf(
            "type" to "LOST", "title" to "Black backpack", "description" to "Wildcraft, torn strap",
            "category" to "BAG", "placeNote" to "Canteen",
            "eventTime" to Instant.now().minus(1, ChronoUnit.HOURS).toString(),
        )
        val response = mvc.perform(
            post("/api/items").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)),
        ).andExpect(status().isCreated).andReturn().response.contentAsString
        return json.readTree(response).get("id").asString()
    }

    private fun upload(itemId: String, uid: String, bytes: ByteArray = TestImages.jpeg()) =
        mvc.perform(
            multipart("/api/items/$itemId/photos")
                .file(MockMultipartFile("photo", "photo.jpg", "image/jpeg", bytes))
                .signedInAs(uid),
        )

    private fun uploadOk(itemId: String, uid: String): String =
        json.readTree(upload(itemId, uid).andExpect(status().isCreated).andReturn().response.contentAsString)
            .get("id").asString()

    @Test
    fun `the reporter uploads a photo and everyone signed in can see it`() {
        val itemId = createItem("alice")
        val photoId = uploadOk(itemId, "alice")

        mvc.perform(get("/api/items/$itemId").signedInAs("bob"))
            .andExpect(jsonPath("$.photos", hasSize<Any>(1)))
            .andExpect(jsonPath("$.photos[0].id").value(photoId))
            .andExpect(jsonPath("$.photos[0].width").value(400))
        mvc.perform(get("/api/items").signedInAs("bob"))
            .andExpect(jsonPath("$.items[0].photos", hasSize<Any>(1)))

        mvc.perform(get("/api/photos/$photoId?size=thumb").signedInAs("bob"))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.IMAGE_JPEG))
            .andExpect(header().string("Cache-Control", "max-age=604800, private"))
    }

    @Test
    fun `photos need a sign-in`() {
        val photoId = uploadOk(createItem("alice"), "alice")
        mvc.perform(get("/api/photos/$photoId")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `only the reporter can add or delete photos`() {
        val itemId = createItem("alice")
        upload(itemId, "bob").andExpect(status().isForbidden)

        val photoId = uploadOk(itemId, "alice")
        mvc.perform(delete("/api/photos/$photoId").signedInAs("bob")).andExpect(status().isForbidden)
        mvc.perform(delete("/api/photos/$photoId").signedInAs("alice")).andExpect(status().isNoContent)
        mvc.perform(get("/api/photos/$photoId").signedInAs("alice")).andExpect(status().isNotFound)
    }

    @Test
    fun `an item takes at most three photos, and a freed slot can be reused`() {
        val itemId = createItem("alice")
        val first = uploadOk(itemId, "alice")
        uploadOk(itemId, "alice")
        uploadOk(itemId, "alice")
        upload(itemId, "alice").andExpect(status().isConflict)

        mvc.perform(delete("/api/photos/$first").signedInAs("alice")).andExpect(status().isNoContent)
        uploadOk(itemId, "alice")
    }

    @Test
    fun `non-images are rejected`() {
        val itemId = createItem("alice")
        upload(itemId, "alice", "not an image".toByteArray())
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value("Not a JPEG or PNG image."))
    }

    @Test
    fun `deleting an item deletes its photo files`() {
        val itemId = createItem("alice")
        val photoId = uploadOk(itemId, "alice")
        assertNotNull(storage.load("$photoId/large.jpg"))

        mvc.perform(delete("/api/items/$itemId").signedInAs("alice")).andExpect(status().isNoContent)

        assertNull(storage.load("$photoId/large.jpg"))
        assertNull(storage.load("$photoId/thumb.jpg"))
    }

    @Test
    fun `unknown photos and bad sizes are reported clearly`() {
        mvc.perform(get("/api/photos/${UUID.randomUUID()}").signedInAs("alice")).andExpect(status().isNotFound)
        val photoId = uploadOk(createItem("alice"), "alice")
        mvc.perform(get("/api/photos/$photoId?size=huge").signedInAs("alice")).andExpect(status().isBadRequest)
    }
}
