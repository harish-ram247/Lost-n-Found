package com.lostnfound.app.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ItemListState(
    val items: List<Item> = emptyList(),
    val nextCursor: String? = null,
    /** Loading the first page (or reloading it). */
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

/**
 * Paging, refresh and error handling shared by the feed and "My items".
 * Subclasses only say how to fetch one page.
 */
abstract class PagedItemsViewModel(repo: ItemRepository) : ViewModel() {

    private val _list = MutableStateFlow(ItemListState())
    val list: StateFlow<ItemListState> = _list.asStateFlow()

    /** The request in flight; a refresh cancels it so old results can't land late. */
    private var job: Job? = null

    protected abstract suspend fun loadPage(cursor: String?): ItemPage

    init {
        // Reload after an item is created or deleted anywhere in the app.
        // Subclasses call refresh() in their own init: calling it here would run
        // loadPage before the subclass's fields exist.
        viewModelScope.launch { repo.changes.collect { refresh() } }
    }

    /** Loads the first page again. [clear] empties the list first, e.g. when a filter changes. */
    fun refresh(clear: Boolean = false) {
        job?.cancel()
        _list.update {
            if (clear) ItemListState(loading = true) else it.copy(loading = true, loadingMore = false, error = null)
        }
        job = viewModelScope.launch {
            try {
                val page = loadPage(cursor = null)
                _list.update { it.copy(items = page.items, nextCursor = page.nextCursor, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _list.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** Called when the list scrolls near the end. Does nothing if a load is running or there's no more. */
    fun loadMore() {
        val s = _list.value
        val cursor = s.nextCursor ?: return
        if (s.loading || s.loadingMore) return
        _list.update { it.copy(loadingMore = true, error = null) }
        job = viewModelScope.launch {
            try {
                val page = loadPage(cursor)
                _list.update {
                    it.copy(
                        // distinctBy guards against an item showing twice if the list shifted between pages
                        items = (it.items + page.items).distinctBy(Item::id),
                        nextCursor = page.nextCursor,
                        loadingMore = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _list.update { it.copy(loadingMore = false, error = e.userMessage()) }
            }
        }
    }
}
