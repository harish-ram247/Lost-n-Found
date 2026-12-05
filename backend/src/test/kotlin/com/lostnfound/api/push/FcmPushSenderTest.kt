package com.lostnfound.api.push

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper

/**
 * The HTTP conversation with FCM, against a fake server: what we send, and how each answer is read.
 * Error bodies are shaped like FCM's documented v1 errors.
 */
class FcmPushSenderTest {

    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val sender = FcmPushSender("demo-project", { "access-123" }, builder.build(), JsonMapper.builder().build())

    private val message = PushMessage("Title", "Body", mapOf("type" to "TEST"))

    private fun fcmError(status: String, errorCode: String?) = """
        {"error":{"code":0,"message":"x","status":"$status","details":[
          {"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError"${errorCode?.let { ""","errorCode":"$it"""" } ?: ""}}
        ]}}
    """.trimIndent()

    @Test
    fun `posts one message to the project's send URL with the access token`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer access-123"))
            .andExpect(jsonPath("$.message.fid").value("device-1"))
            .andExpect(jsonPath("$.message.token").doesNotExist())
            .andExpect(jsonPath("$.message.notification.title").value("Title"))
            .andExpect(jsonPath("$.message.data.type").value("TEST"))
            .andExpect(jsonPath("$.message.android.notification.channel_id").value(FcmPushSender.CHANNEL_ID))
            .andExpect(jsonPath("$.message.android.notification.tag").doesNotExist())
            .andRespond(withSuccess("""{"name":"projects/demo-project/messages/1"}""", MediaType.APPLICATION_JSON))

        assertThat(sender.send("device-1", message)).isEqualTo(SendResult.Sent)
        server.verify()
    }

    @Test
    fun `a tagged message carries the tag, so a repeat replaces the shown notification`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andExpect(jsonPath("$.message.android.notification.tag").value("n-42"))
            .andRespond(withSuccess("""{"name":"projects/demo-project/messages/2"}""", MediaType.APPLICATION_JSON))
        assertThat(sender.send("device-1", message.copy(tag = "n-42"))).isEqualTo(SendResult.Sent)
        server.verify()
    }

    @Test
    fun `UNREGISTERED means the install is gone`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body(fcmError("NOT_FOUND", "UNREGISTERED")))
        assertThat(sender.send("old", message)).isEqualTo(SendResult.Gone)
    }

    @Test
    fun `SENDER_ID_MISMATCH means the install is gone`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(fcmError("PERMISSION_DENIED", "SENDER_ID_MISMATCH")))
        assertThat(sender.send("other-project", message)).isEqualTo(SendResult.Gone)
    }

    @Test
    fun `INVALID_ARGUMENT keeps the device, because the fault may be our message`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(fcmError("INVALID_ARGUMENT", "INVALID_ARGUMENT")))
        assertThat(sender.send("device-1", message)).isEqualTo(SendResult.Failed("INVALID_ARGUMENT"))
    }

    @Test
    fun `server errors and unreadable bodies keep the device`() {
        server.expect(requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("<html>busy</html>"))
        assertThat(sender.send("device-1", message)).isEqualTo(SendResult.Failed("HTTP 503"))
    }

    @Test
    fun `failing to get an access token keeps the device`() {
        val noAuth = FcmPushSender("demo-project", { error("no network") }, RestClient.create(), JsonMapper.builder().build())
        assertThat(noAuth.send("device-1", message)).isInstanceOf(SendResult.Failed::class.java)
    }
}
