package com.lostnfound.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The signed-in user's notifications (decision 0020). The server's list is the source of truth:
 * a push that never arrived is still here when the app opens.
 */
interface NotificationRepository {
    /** For the badge. Shared by every screen; 0 when signed out. */
    val unreadCount: StateFlow<Int>

    /** Newest first. Also updates [unreadCount]. */
    suspend fun list(): NotificationList

    suspend fun markRead(ids: List<String>)

    /** Re-reads the unread count. Never throws: a stale badge is better than an error. */
    suspend fun refreshUnread()

    /** At sign-out, so the next person on this phone doesn't see the old count. */
    fun clear()
}

@Singleton
class ApiNotificationRepository @Inject constructor(private val api: LostnFoundApi) : NotificationRepository {

    private val _unread = MutableStateFlow(0)
    override val unreadCount: StateFlow<Int> = _unread.asStateFlow()

    override suspend fun list(): NotificationList =
        api.notifications(LIMIT).also { _unread.value = it.unreadCount }

    override suspend fun markRead(ids: List<String>) {
        if (ids.isEmpty()) return
        val response = api.markNotificationsRead(MarkReadRequest(ids))
        if (!response.isSuccessful) throw HttpException(response)
        _unread.update { (it - ids.size).coerceAtLeast(0) }
    }

    override suspend fun refreshUnread() {
        try {
            _unread.value = api.notifications(limit = 1).unreadCount
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline or signed out: keep the last count.
        }
    }

    override fun clear() {
        _unread.value = 0
    }

    companion object {
        const val LIMIT = 50
    }
}
