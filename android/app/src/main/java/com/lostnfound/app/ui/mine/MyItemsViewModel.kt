package com.lostnfound.app.ui.mine

import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.ui.common.PagedItemsViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** The signed-in user's own reports, in any status. */
@HiltViewModel
class MyItemsViewModel @Inject constructor(private val repo: ItemRepository) : PagedItemsViewModel(repo) {

    init {
        refresh()
    }

    override suspend fun loadPage(cursor: String?): ItemPage = repo.mine(cursor)
}
