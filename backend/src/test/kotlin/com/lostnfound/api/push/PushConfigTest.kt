package com.lostnfound.api.push

import com.lostnfound.api.config.AuthProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.nio.file.Path
import java.security.KeyPairGenerator
import java.util.Base64

/** When the server turns notifications on, and the safety check on the key's project. */
class PushConfigTest {

    @TempDir lateinit var dir: Path

    private val json = JsonMapper.builder().build()

    /** A service-account key file with a freshly generated, throwaway private key. */
    private fun fakeKey(projectId: String): File {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
        val pem = "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.encoded) +
            "\n-----END PRIVATE KEY-----\n"
        val file = dir.resolve("key.json").toFile()
        file.writeText(
            json.writeValueAsString(
                mapOf(
                    "type" to "service_account",
                    "project_id" to projectId,
                    "private_key_id" to "test",
                    "private_key" to pem,
                    "client_email" to "sender@$projectId.iam.gserviceaccount.com",
                    "client_id" to "1",
                    "token_uri" to "https://oauth2.googleapis.com/token",
                ),
            ),
        )
        return file
    }

    private fun senderFor(file: String, signInProject: String) =
        PushConfig().pushSender(PushProperties(credentialsFile = file), AuthProperties(firebaseProjectId = signInProject), json)

    @Test
    fun `no key configured means notifications are off`() {
        assertThat(senderFor("", "demo").enabled).isFalse()
        assertThat(senderFor(dir.resolve("missing.json").toString(), "demo").enabled).isFalse()
    }

    @Test
    fun `a key for the sign-in project turns notifications on`() {
        val sender = senderFor(fakeKey("demo").path, "demo")
        assertThat(sender).isInstanceOf(FcmPushSender::class.java)
    }

    @Test
    fun `a key for a different project is refused, so sends can't wipe every device`() {
        assertThat(senderFor(fakeKey("someone-else").path, "demo").enabled).isFalse()
    }
}
