package com.lostnfound.app.ui.mine

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.ui.common.EmptyState
import com.lostnfound.app.ui.common.PagedItemList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyItemsScreen(vm: MyItemsViewModel, onBack: () -> Unit, onOpenItem: (String) -> Unit) {
    val list by vm.list.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My items") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        PagedItemList(
            state = list,
            empty = EmptyState(
                icon = Icons.Outlined.Inventory2,
                title = "No reports yet",
                text = "Items you post appear here, with their matches and claims.",
            ),
            onRefresh = { vm.refresh() },
            onLoadMore = vm::loadMore,
            onOpenItem = onOpenItem,
            modifier = Modifier.padding(padding),
            // Unlike the feed, this list includes expired and closed items, so label them.
            showStatus = true,
        )
    }
}
