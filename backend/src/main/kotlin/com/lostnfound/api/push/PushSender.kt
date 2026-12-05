package com.lostnfound.api.push

/** What a notification says. [data] reaches the app even when the user dismisses the notification. */
data class PushMessage(
    val title: String,
    val body: String,
    val data: Map<String, String> = emptyMap(),
    /**
     * Android replaces a shown notification that has the same tag instead of adding another.
     * The outbox uses the notification ID, so a retried send never shows twice (decision 0020).
     */
    val tag: String? = null,
)

sealed interface SendResult {
    data object Sent : SendResult
    /** The install no longer exists or was unregistered (uninstalled, data cleared, signed out): forget it. */
    data object Gone : SendResult
    /** Something else went wrong (network, quota, our message). Keep the device; maybe retry later. */
    data class Failed(val reason: String) : SendResult
}

/**
 * Sends one notification to one app install, addressed by its Firebase Installation ID (FID).
 * An interface so tests use a recording fake, and so a server without a Firebase key can
 * still start, with notifications switched off.
 */
interface PushSender {
    /** False when notifications are switched off on this server. */
    val enabled: Boolean
    fun send(fid: String, message: PushMessage): SendResult
}

/** Used when no Firebase service-account key is configured. */
class DisabledPushSender : PushSender {
    override val enabled = false
    override fun send(fid: String, message: PushMessage): SendResult = SendResult.Failed("Notifications are off")
}
