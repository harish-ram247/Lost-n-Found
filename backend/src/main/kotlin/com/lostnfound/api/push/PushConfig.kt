package com.lostnfound.api.push

import com.google.auth.oauth2.GoogleCredentials
import com.google.auth.oauth2.ServiceAccountCredentials
import com.lostnfound.api.config.AuthProperties
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.net.http.HttpClient
import java.time.Duration

@ConfigurationProperties("app.push")
data class PushProperties(
    /**
     * Path to the Firebase service-account key (JSON). Empty or missing: notifications are off.
     * The key is a secret: keep it out of git (decision 0017).
     */
    val credentialsFile: String = "",
    /** A user's oldest devices beyond this are forgotten when a new one registers. */
    val maxDevicesPerUser: Int = 10,
)

@Configuration
class PushConfig {

    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun pushSender(props: PushProperties, auth: AuthProperties, json: JsonMapper): PushSender {
        val file = props.credentialsFile.takeIf { it.isNotBlank() }?.let(::File)
        if (file == null || !file.isFile) {
            log.info("Push notifications are off: no service-account key at '{}'", props.credentialsFile)
            return DisabledPushSender()
        }
        val credentials = file.inputStream().use { GoogleCredentials.fromStream(it) }
            .createScoped("https://www.googleapis.com/auth/firebase.messaging")
        val projectId = (credentials as? ServiceAccountCredentials)?.projectId
        if (projectId.isNullOrBlank()) {
            log.error("Push notifications are off: {} is not a service-account key", file)
            return DisabledPushSender()
        }
        // A key from another project would make every send fail with SENDER_ID_MISMATCH,
        // and each failure deletes a device. Refuse instead of wiping everyone's devices.
        if (auth.firebaseProjectId.isNotBlank() && projectId != auth.firebaseProjectId) {
            log.error(
                "Push notifications are off: the key is for project '{}', but sign-in uses '{}'",
                projectId, auth.firebaseProjectId,
            )
            return DisabledPushSender()
        }
        log.info("Push notifications are on for Firebase project '{}'", projectId)

        val http = RestClient.builder()
            .requestFactory(
                JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                ).apply { setReadTimeout(Duration.ofSeconds(10)) },
            )
            .build()
        return FcmPushSender(
            projectId = projectId,
            accessToken = {
                credentials.refreshIfExpired() // cached; only calls Google when the token is about to expire
                credentials.accessToken?.tokenValue ?: error("Google returned no access token")
            },
            http = http,
            json = json,
        )
    }
}
