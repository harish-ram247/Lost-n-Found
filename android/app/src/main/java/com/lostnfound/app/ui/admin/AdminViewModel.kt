package com.lostnfound.app.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.AdminUser
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ModerationRepository
import com.lostnfound.app.data.ReportedItem
import com.lostnfound.app.data.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AdminTab(val label: String) { REPORTS("Reports"), USERS("Users") }

data class AdminUiState(
    val tab: AdminTab = AdminTab.REPORTS,
    val loading: Boolean = false,
    /** Items with open reports, hidden ones first (the server's order). */
    val queue: List<ReportedItem> = emptyList(),
    /** Users worth a look, or the one found by email. */
    val users: List<AdminUser> = emptyList(),
    /** The email last searched for; empty = the flagged list. */
    val search: String = "",
    /** Item or user ids with a request in flight, so their buttons can be disabled. */
    val busy: Set<String> = emptySet(),
    val error: String? = null,
    val notice: String? = null,
)

/**
 * The minimal staff screen (decision 0022): review reported items, and block or unblock users.
 * Only staff reach it from the app, but that's for clarity: the server checks the role on every call.
 */
@HiltViewModel
class AdminViewModel @Inject constructor(
    private val moderation: ModerationRepository,
    private val items: ItemRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AdminUiState())
    val state: StateFlow<AdminUiState> = _state.asStateFlow()

    init {
        refresh()
        // A post deleted from its own page (opened from this screen) leaves the queue too.
        viewModelScope.launch { items.changes.collect { refresh() } }
    }

    fun selectTab(tab: AdminTab) = _state.update { it.copy(tab = tab, error = null, notice = null) }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val queue = moderation.queue()
                val users = moderation.users(_state.value.search.ifBlank { null })
                _state.update { it.copy(loading = false, queue = queue, users = users) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** Find one user by email; a blank search goes back to the flagged list. */
    fun search(email: String) {
        _state.update { it.copy(search = email.trim(), tab = AdminTab.USERS) }
        act(key = "search") {
            val users = moderation.users(email.trim().ifEmpty { null })
            _state.update { it.copy(users = users, notice = if (users.isEmpty()) "No user with that email." else null) }
        }
    }

    /** The item is fine: back in the feed, its reports closed. */
    fun restore(itemId: String) = act(itemId) {
        moderation.restore(itemId)
        _state.update { st -> st.copy(queue = st.queue.filterNot { it.item.id == itemId }, notice = "Restored.") }
    }

    /** The item breaks the rules: delete it (and its photos). The server logs who did it. */
    fun remove(itemId: String) = act(itemId) {
        items.delete(itemId)
        _state.update { st -> st.copy(queue = st.queue.filterNot { it.item.id == itemId }, notice = "Removed.") }
    }

    /** Returns false (and says why) if the reason is too short to send. */
    fun block(userId: String, days: Int, reason: String): Boolean {
        if (reason.trim().length < MIN_REASON) {
            _state.update { it.copy(error = "Give a reason: the user will see it.") }
            return false
        }
        act(userId) {
            val updated = moderation.block(userId, days, reason.trim())
            _state.update { it.copy(users = it.users.upsert(updated), notice = "Blocked ${updated.email} for $days days.") }
        }
        return true
    }

    fun unblock(userId: String) = act(userId) {
        val updated = moderation.unblock(userId)
        _state.update { it.copy(users = it.users.upsert(updated), notice = "Unblocked ${updated.email}.") }
    }

    /** Runs one request, marking [key] busy, and shows any error. */
    private fun act(key: String, block: suspend () -> Unit) {
        if (key in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + key, error = null, notice = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(busy = it.busy - key) }
            }
        }
    }

    /** Replaces the user in the list, or adds them at the top (blocked from the Reports tab). */
    private fun List<AdminUser>.upsert(user: AdminUser) =
        if (any { it.id == user.id }) map { if (it.id == user.id) user else it } else listOf(user) + this

    companion object {
        const val MIN_REASON = 3
        /** Choices offered in the block dialog. The server allows 1 to 365. */
        val BLOCK_DAYS = listOf(1, 7, 30)
    }
}
