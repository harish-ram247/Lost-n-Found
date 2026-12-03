package com.lostnfound.app.ui.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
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

data class FeedUiState(
    /** null = show both lost and found. */
    val filter: ItemType? = null,
    val items: List<Item> = emptyList(),
    val nextCursor: String? = null,
    /** Loading the first page (or reloading it). */
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class FeedViewModel @Inject constructor(private val repo: ItemRepository) : ViewModel() {

    private val _state = MutableStateFlow(FeedUiState())
    val state: StateFlow<FeedUiState> = _state.asStateFlow()

    /** The request in flight; a new filter or a refresh cancels it so old results can't land late. */
    private var job: Job? = null

    init {
        refresh()
        viewModelScope.launch { repo.changes.collect { refresh() } }
    }

    fun setFilter(type: ItemType?) {
        if (type == _state.value.filter) return
        _state.update { it.copy(filter = type, items = emptyList(), nextCursor = null) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        _state.update { it.copy(loading = true, loadingMore = false, error = null) }
        val filter = _state.value.filter
        job = viewModelScope.launch {
            try {
                val page = repo.feed(filter, cursor = null)
                _state.update { it.copy(items = page.items, nextCursor = page.nextCursor, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** Called when the list scrolls near the end. Does nothing if a load is running or there's no more. */
    fun loadMore() {
        val s = _state.value
        val cursor = s.nextCursor ?: return
        if (s.loading || s.loadingMore) return
        _state.update { it.copy(loadingMore = true, error = null) }
        job = viewModelScope.launch {
            try {
                val page = repo.feed(s.filter, cursor)
                _state.update {
                    it.copy(
                        // distinctBy guards against an item showing twice if the feed shifted between pages
                        items = (it.items + page.items).distinctBy(Item::id),
                        nextCursor = page.nextCursor,
                        loadingMore = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingMore = false, error = e.userMessage()) }
            }
        }
    }
}
