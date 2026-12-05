package com.lostnfound.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.lostnfound.app.MainActivity
import com.lostnfound.app.R
import com.lostnfound.app.data.DeviceRegistrar
import com.lostnfound.app.data.NotificationRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Receives events from Firebase Cloud Messaging (decision 0017).
 *
 * When the app is in the background, Android shows notification messages by itself, using the
 * channel and icon from AndroidManifest.xml; this class isn't called. When the app is open,
 * Android hands the message here instead, and we show it ourselves.
 */
@AndroidEntryPoint
class PushService : FirebaseMessagingService() {

    @Inject lateinit var registrar: DeviceRegistrar
    @Inject lateinit var notifications: NotificationRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** FCM registered this install, possibly with a new FID (decision 0017). */
    override fun onRegistered(installationId: String) {
        scope.launch { registrar.onRegistered(installationId) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val n = message.notification ?: return // data-only messages: nothing to show yet
        // Same tag as the server gives Android in the background: a repeat replaces, not adds (decision 0020)
        show(this, n.title ?: getString(R.string.app_name), n.body.orEmpty(), tag = message.data["notificationId"])
        // The app is open: bring the bell's badge up to date
        scope.launch { notifications.refreshUnread() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Must match FcmPushSender.CHANNEL_ID on the server. */
        const val CHANNEL_ID = "general"

        /** Android 8+ needs a channel before any notification shows; users can mute it in settings. */
        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Matches, claims and other updates about your items"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        /** [tag]: the notification's ID. A second notification with the same tag replaces the first. */
        fun show(context: Context, title: String, body: String, tag: String? = null) {
            val manager = NotificationManagerCompat.from(context)
            // Android 13+: nothing to do without the permission (the user said no, or wasn't asked yet)
            if (!manager.areNotificationsEnabled()) return
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try {
                if (tag != null) manager.notify(tag, 0, notification)
                else manager.notify(System.currentTimeMillis().toInt(), notification)
            } catch (e: SecurityException) {
                // Permission withdrawn between the check and here
            }
        }
    }
}
