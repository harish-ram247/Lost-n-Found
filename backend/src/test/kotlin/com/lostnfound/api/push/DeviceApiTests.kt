package com.lostnfound.api.push

import com.lostnfound.api.ApiTest
import com.lostnfound.api.RecordingPushSender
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/** Device registration and sending (decision 0017), with the recording fake instead of FCM. */
@ApiTest
class DeviceApiTests {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var sender: RecordingPushSender
    @Autowired lateinit var props: PushProperties

    lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update() // devices go too (ON DELETE CASCADE)
        sender.reset()
    }

    private fun MockHttpServletRequestBuilder.signedInAs(uid: String) =
        with(jwt().jwt { it.subject(uid).claim("email", "$uid@campus.test").claim("email_verified", true) })

    private fun register(uid: String, fid: String) = mvc.perform(
        put("/api/me/devices").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content("""{"fid":"$fid"}"""),
    )

    private fun unregister(uid: String, fid: String) = mvc.perform(
        delete("/api/me/devices").signedInAs(uid).contentType(MediaType.APPLICATION_JSON).content("""{"fid":"$fid"}"""),
    )

    private fun sendTest(uid: String) = mvc.perform(post("/api/me/devices/test").signedInAs(uid))

    private fun fidsOf(uid: String): List<String> =
        jdbc.sql(
            """
            SELECT d.fid FROM devices d JOIN users u ON u.id = d.user_id
            WHERE u.firebase_uid = :uid ORDER BY d.fid
            """,
        ).param("uid", uid).query(String::class.java).list().filterNotNull()

    @Test
    fun `registering twice keeps one row`() {
        register("alice", "tok-a").andExpect(status().isNoContent)
        register("alice", "tok-a").andExpect(status().isNoContent)
        assertThat(fidsOf("alice")).containsExactly("tok-a")
    }

    @Test
    fun `a phone that changes accounts stops getting the old account's notifications`() {
        register("alice", "shared-phone")
        register("bob", "shared-phone")

        assertThat(fidsOf("alice")).isEmpty()
        assertThat(fidsOf("bob")).containsExactly("shared-phone")
        sendTest("alice").andExpect(jsonPath("$.devices").value(0))
        assertThat(sender.sent).isEmpty()
    }

    @Test
    fun `only the owner can unregister a device`() {
        register("alice", "tok-a")
        unregister("bob", "tok-a").andExpect(status().isNoContent) // says nothing about whose device it is
        assertThat(fidsOf("alice")).containsExactly("tok-a")

        unregister("alice", "tok-a").andExpect(status().isNoContent)
        assertThat(fidsOf("alice")).isEmpty()
    }

    @Test
    fun `a user keeps at most the most recent devices`() {
        val max = props.maxDevicesPerUser
        (0..max).forEach { register("alice", "tok-%02d".format(it)) } // one more than allowed
        val kept = fidsOf("alice")
        assertThat(kept).hasSize(max)
        assertThat(kept).doesNotContain("tok-00") // the oldest went
    }

    @Test
    fun `blank FIDs and FIDs with spaces are rejected`() {
        register("alice", "").andExpect(status().isBadRequest)
        register("alice", "two words").andExpect(status().isBadRequest)
    }

    @Test
    fun `the test notification goes to all my devices and nobody else's`() {
        register("alice", "phone")
        register("alice", "tablet")
        register("bob", "bobs-phone")

        sendTest("alice")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.devices").value(2))
            .andExpect(jsonPath("$.sent").value(2))

        assertThat(sender.sent.map { it.first }).containsExactlyInAnyOrder("phone", "tablet")
        assertThat(sender.sent.first().second.data).containsEntry("type", "TEST")
    }

    @Test
    fun `gone installs are forgotten, failed ones kept for another try`() {
        register("alice", "uninstalled")
        register("alice", "flaky")
        register("alice", "fine")
        sender.goneFids += "uninstalled"
        sender.failingFids += "flaky"

        sendTest("alice")
            .andExpect(jsonPath("$.sent").value(1))
            .andExpect(jsonPath("$.removed").value(1))
            .andExpect(jsonPath("$.failed").value(1))
        assertThat(fidsOf("alice")).containsExactly("fine", "flaky")
    }

    @Test
    fun `without a Firebase key the test endpoint says notifications are off`() {
        register("alice", "phone")
        sender.enabled = false
        sendTest("alice").andExpect(status().isServiceUnavailable)
    }

    @Test
    fun `device endpoints need a sign-in`() {
        mvc.perform(put("/api/me/devices").contentType(MediaType.APPLICATION_JSON).content("""{"fid":"x"}"""))
            .andExpect(status().isUnauthorized)
    }
}
