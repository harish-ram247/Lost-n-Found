package com.lostnfound.app.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.common.PagedItemList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    vm: FeedViewModel,
    onOpenItem: (String) -> Unit,
    onReport: () -> Unit,
    onMyItems: () -> Unit,
    onMyClaims: () -> Unit,
    unread: Int,
    onNotifications: () -> Unit,
    onSignOut: () -> Unit,
) {
    val list by vm.list.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("LostnFound") },
                actions = {
                    IconButton(onClick = onNotifications) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = if (unread > 0) "Notifications, $unread unread" else "Notifications",
                            )
                        }
                    }
                    IconButton(onClick = onMyClaims) {
                        Icon(Icons.Filled.Inventory2, contentDescription = "My claims")
                    }
                    IconButton(onClick = onMyItems) {
                        Icon(Icons.Filled.Person, contentDescription = "My items")
                    }
                    IconButton(onClick = onSignOut) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onReport,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Report") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter == null, onClick = { vm.setFilter(null) }, label = { Text("All") })
                ItemType.entries.forEach { type ->
                    FilterChip(selected = filter == type, onClick = { vm.setFilter(type) }, label = { Text(type.label) })
                }
            }
            PagedItemList(
                state = list,
                emptyText = "Nothing reported yet. If you've lost or found something, tap Report.",
                onRefresh = { vm.refresh() },
                onLoadMore = vm::loadMore,
                onOpenItem = onOpenItem,
            )
        }
    }
}
