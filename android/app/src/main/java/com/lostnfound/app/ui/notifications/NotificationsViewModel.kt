package com.lostnfound.app.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.AppNotification
import com.lostnfound.app.data.NotificationRepository
import com.lostnfound.app.data.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationsState(
    val notifications: List<AppNotification> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

/**
 * The notification list. Opening it marks what it shows as read; the bold "unread" look stays
 * until the next visit, so the user can still see which ones are new.
 */
@HiltViewModel
class NotificationsViewModel @Inject constructor(private val repo: NotificationRepository) : ViewModel() {

    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                // distinctBy: never show the same notification twice, whatever the server or a retry sends
                val list = repo.list().notifications.distinctBy(AppNotification::id)
                _state.update { it.copy(notifications = list, loading = false) }
                markShownAsRead(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** A failure here only means the badge comes back next time; don't bother the user with it. */
    private suspend fun markShownAsRead(list: List<AppNotification>) {
        try {
            repo.markRead(list.filterNot { it.read }.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Stays unread on the server; marked again on the next visit
        }
    }
}

/** For the bell in the feed: the shared unread count, refreshed when the app opens or returns. */
@HiltViewModel
class UnreadViewModel @Inject constructor(private val repo: NotificationRepository) : ViewModel() {
    val unread: StateFlow<Int> = repo.unreadCount

    fun refresh() {
        viewModelScope.launch { repo.refreshUnread() }
    }

    fun clear() = repo.clear()
}
