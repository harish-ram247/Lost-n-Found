package com.lostnfound.app.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.AdminUser
import com.lostnfound.app.data.ReportedItem
import com.lostnfound.app.data.UserRef
import com.lostnfound.app.ui.formatDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(vm: AdminViewModel, onBack: () -> Unit, onOpenItem: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var blockingId by rememberSaveable { mutableStateOf<String?>(null) }
    var blockingEmail by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Staff") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = !state.loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                AdminTab.entries.forEach { tab ->
                    val count = if (tab == AdminTab.REPORTS) state.queue.size else state.users.size
                    Tab(
                        selected = state.tab == tab,
                        onClick = { vm.selectTab(tab) },
                        text = { Text(if (count > 0) "${tab.label} ($count)" else tab.label) },
                    )
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            state.notice?.let { Text(it, modifier = Modifier.padding(16.dp)) }

            when (state.tab) {
                AdminTab.REPORTS -> ReportsTab(
                    queue = state.queue,
                    busy = state.busy,
                    loading = state.loading,
                    onOpen = onOpenItem,
                    onRestore = vm::restore,
                    onRemove = { removing = it },
                    onBlock = { blockingId = it.id; blockingEmail = it.email },
                )
                AdminTab.USERS -> UsersTab(
                    users = state.users,
                    busy = state.busy,
                    search = state.search,
                    loading = state.loading,
                    onSearch = vm::search,
                    onBlock = { blockingId = it.id; blockingEmail = it.email },
                    onUnblock = vm::unblock,
                )
            }
        }
    }

    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this post?") },
            text = { Text("It's deleted with its photos and claims. This can't be undone, and it's logged under your name.") },
            confirmButton = { TextButton(onClick = { removing = null; vm.remove(id) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    blockingId?.let { id ->
        BlockDialog(
            email = blockingEmail,
            onDismiss = { blockingId = null },
            onBlock = { days, reason -> if (vm.block(id, days, reason)) blockingId = null },
        )
    }
}

@Composable
private fun ReportsTab(
    queue: List<ReportedItem>,
    busy: Set<String>,
    loading: Boolean,
    onOpen: (String) -> Unit,
    onRestore: (String) -> Unit,
    onRemove: (String) -> Unit,
    onBlock: (UserRef) -> Unit,
) {
    if (queue.isEmpty() && !loading) {
        Text("No reported posts. Nothing to review.", modifier = Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(queue, key = { it.item.id }) { entry ->
            val id = entry.item.id
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.item.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (entry.item.hidden) "Hidden · " else "") +
                            "${entry.reports.size} report${if (entry.reports.size == 1) "" else "s"} · " +
                            "${entry.item.type.label}, posted by ${entry.postedBy.email}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (entry.item.hidden) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    entry.reports.forEach { r ->
                        Text(
                            "• ${r.reason.label}" + (r.note?.let { ": $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onOpen(id) }) { Text("Open") }
                        TextButton(onClick = { onRestore(id) }, enabled = id !in busy) { Text("Restore") }
                        TextButton(onClick = { onRemove(id) }, enabled = id !in busy) { Text("Remove") }
                        TextButton(onClick = { onBlock(entry.postedBy) }, enabled = entry.postedBy.id !in busy) {
                            Text("Block poster")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsersTab(
    users: List<AdminUser>,
    busy: Set<String>,
    search: String,
    loading: Boolean,
    onSearch: (String) -> Unit,
    onBlock: (AdminUser) -> Unit,
    onUnblock: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(search) }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Find by email") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            trailingIcon = {
                IconButton(onClick = { onSearch(query) }, enabled = "search" !in busy) {
                    Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        Text(
            if (search.isBlank()) "Blocked users, and anyone with several rejected claims or reported posts."
            else "Search results. Clear the box and search to see the flagged list again.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (users.isEmpty() && !loading) {
            Text("Nobody needs a look right now.", modifier = Modifier.padding(16.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(users, key = { it.id }) { user ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(user.email, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${user.role.lowercase().replaceFirstChar(Char::uppercase)} · " +
                                "${user.recentRejectedClaims} rejected claims this week · " +
                                "${user.openReportsAgainst} open reports",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        user.blockedUntil?.let {
                            Text(
                                "Blocked until ${formatDate(it)}" + (user.blockedReason?.let { r -> ": $r" } ?: ""),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        when {
                            user.isStaff -> Text("Staff accounts can't be blocked.", style = MaterialTheme.typography.bodySmall)
                            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onBlock(user) }, enabled = user.id !in busy) {
                                    Text(if (user.blockedUntil != null) "Change block" else "Block")
                                }
                                // Unblock also lifts an automatic claim pause, so it's offered to anyone flagged.
                                TextButton(onClick = { onUnblock(user.id) }, enabled = user.id !in busy) {
                                    Text(if (user.blockedUntil != null) "Unblock" else "Lift claim pause")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockDialog(email: String, onDismiss: () -> Unit, onBlock: (Int, String) -> Unit) {
    var days by rememberSaveable { mutableStateOf(AdminViewModel.BLOCK_DAYS[1]) }
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Block $email?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "They can still browse, but can't post, claim, upload photos or report until the block ends. " +
                        "They'll see the reason.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminViewModel.BLOCK_DAYS.forEach { d ->
                        FilterChip(selected = days == d, onClick = { days = d }, label = { Text(if (d == 1) "1 day" else "$d days") })
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { if (it.length <= 300) reason = it },
                    label = { Text("Reason") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onBlock(days, reason) }) { Text("Block") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
