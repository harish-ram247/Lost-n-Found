package com.lostnfound.api.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("app.auth")
data class AuthProperties(
    /** Firebase project ID. Tokens must be issued for this project. */
    val firebaseProjectId: String = "",
    /** Google's public keys for Firebase ID tokens. */
    val jwkSetUri: String =
        "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com",
    /** Only these email domains may use the app, e.g. ["citchennai.net"]. */
    val allowedEmailDomains: List<String> = emptyList(),
)

@ConfigurationProperties("app.photos")
data class PhotoProperties(
    /** Folder where photo files are stored. */
    val dir: String = "data/photos",
)

@ConfigurationProperties("app.cleanup")
data class CleanupProperties(
    /** Days after expiry before an item and its photos are deleted (decision 0014). */
    val graceDays: Long = 7,
    /** Items deleted per transaction. */
    val batchSize: Int = 100,
    /** Days a notification is kept, read or not (decision 0020). */
    val notificationDays: Long = 30,
)

@ConfigurationProperties("app.items")
data class ItemProperties(
    /** Days an item stays open before it expires. */
    val lifetimeDays: Long = 30,
)
