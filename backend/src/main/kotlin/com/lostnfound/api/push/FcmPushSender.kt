package com.lostnfound.api.push

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper

/**
 * Sends through Firebase Cloud Messaging's HTTP v1 API (decision 0017): one POST per device,
 * authorised with a short-lived OAuth access token made from our service-account key.
 *
 * [accessToken] returns a valid access token; Google's auth library caches and refreshes it.
 * Taking a function instead of the credentials keeps this class testable without a real key.
 */
class FcmPushSender(
    private val projectId: String,
    private val accessToken: () -> String,
    private val http: RestClient,
    private val json: JsonMapper,
) : PushSender {

    private val log = LoggerFactory.getLogger(javaClass)

    override val enabled = true

    override fun send(fid: String, message: PushMessage): SendResult {
        val body = mapOf(
            "message" to mapOf(
                // "fid" replaced "token" in 2026 (decision 0017); "token" is deprecated
                "fid" to fid,
                "notification" to mapOf("title" to message.title, "body" to message.body),
                "data" to message.data,
                "android" to mapOf(
                    // High priority wakes the phone promptly; fine for messages people are waiting for.
                    "priority" to "HIGH",
                    "notification" to listOfNotNull(
                        "channel_id" to CHANNEL_ID,
                        message.tag?.let { "tag" to it },
                    ).toMap(),
                ),
            ),
        )
        return try {
            http.post()
                .uri("https://fcm.googleapis.com/v1/projects/{project}/messages:send", projectId)
                .header("Authorization", "Bearer ${accessToken()}")
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.writeValueAsString(body))
                .exchange { _, response ->
                    if (response.statusCode.is2xxSuccessful) {
                        SendResult.Sent
                    } else {
                        classify(response.statusCode, response.body.readAllBytes().decodeToString())
                    }
                }
        } catch (e: Exception) {
            // Network errors, timeouts, or failing to get an access token
            log.warn("FCM send failed: {}", e.toString())
            SendResult.Failed(e.javaClass.simpleName)
        }
    }

    /**
     * FCM puts the precise reason in error.details[].errorCode. Only two codes mean the install is gone.
     * INVALID_ARGUMENT can also mean our own message is malformed, so it never deletes devices:
     * a bug in one send must not wipe every device.
     */
    internal fun classify(status: HttpStatusCode, body: String): SendResult {
        val code = try {
            json.readTree(body).path("error").path("details")
                .firstNotNullOfOrNull { it.path("errorCode").asString(null) }
        } catch (e: Exception) {
            null
        }
        return when (code) {
            "UNREGISTERED", "SENDER_ID_MISMATCH" -> SendResult.Gone
            else -> {
                // The FID itself is never logged: it is the device's address.
                log.warn("FCM rejected a message: HTTP {} {}", status.value(), code ?: "(no error code)")
                SendResult.Failed(code ?: "HTTP ${status.value()}")
            }
        }
    }

    companion object {
        /** Must match the channel the app creates (LostnFoundApp). */
        const val CHANNEL_ID = "general"
    }
}
