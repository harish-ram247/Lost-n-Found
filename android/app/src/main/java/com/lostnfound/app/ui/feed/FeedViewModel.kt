package com.lostnfound.app.ui.feed

import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.common.PagedItemsViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** Everyone's open items, optionally only lost or only found. */
@HiltViewModel
class FeedViewModel @Inject constructor(private val repo: ItemRepository) : PagedItemsViewModel(repo) {

    /** null = show both lost and found. */
    private val _filter = MutableStateFlow<ItemType?>(null)
    val filter: StateFlow<ItemType?> = _filter.asStateFlow()

    init {
        refresh()
    }

    override suspend fun loadPage(cursor: String?): ItemPage = repo.feed(_filter.value, cursor)

    fun setFilter(type: ItemType?) {
        if (type == _filter.value) return
        _filter.value = type
        refresh(clear = true)
    }
}
