package com.lostnfound.app.ui.feed

import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.Me
import com.lostnfound.app.data.ProfileRepository
import com.lostnfound.app.ui.common.PagedItemsViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Everyone's open items, optionally only lost or only found. */
@HiltViewModel
class FeedViewModel @Inject constructor(
    private val repo: ItemRepository,
    private val profile: ProfileRepository,
) : PagedItemsViewModel(repo) {

    /** null = show both lost and found. */
    private val _filter = MutableStateFlow<ItemType?>(null)
    val filter: StateFlow<ItemType?> = _filter.asStateFlow()

    /** The signed-in user: staff get the staff screen, a blocked user sees why (decision 0022). */
    private val _me = MutableStateFlow<Me?>(null)
    val me: StateFlow<Me?> = _me.asStateFlow()

    init {
        refresh()
    }

    override suspend fun loadPage(cursor: String?): ItemPage = repo.feed(_filter.value, cursor)

    fun setFilter(type: ItemType?) {
        if (type == _filter.value) return
        _filter.value = type
        refresh(clear = true)
    }

    /**
     * Called each time the feed comes to the front, so a block or a new role shows up without
     * signing out. If it fails, keep what we had: the server checks every action anyway.
     */
    fun loadMe() {
        viewModelScope.launch {
            try {
                _me.value = profile.me()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last known profile
            }
        }
    }
}
