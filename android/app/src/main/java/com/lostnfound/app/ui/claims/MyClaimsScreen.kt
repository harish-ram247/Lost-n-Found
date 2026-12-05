package com.lostnfound.app.ui.claims

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.Claim
import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.ui.formatDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyClaimsScreen(vm: MyClaimsViewModel, onBack: () -> Unit, onOpenItem: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My claims") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading && state.claims.isNotEmpty(),
            onRefresh = vm::refresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            when {
                state.claims.isNotEmpty() -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                    items(state.claims, key = Claim::id) { ClaimCard(it, onClick = { onOpenItem(it.itemId) }) }
                }

                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

                else -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.error ?: "You haven't claimed anything. Open a found item and tap \"This is mine\".")
                    if (state.error != null) TextButton(onClick = vm::refresh) { Text("Retry") }
                }
            }
        }
    }
}

@Composable
private fun ClaimCard(claim: Claim, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(claim.itemTitle, style = MaterialTheme.typography.titleMedium)
            Text(
                claim.status.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (claim.status == ClaimStatus.APPROVED) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            claim.handover?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            claim.contactEmail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            claim.decisionNote?.let { Text("Note: $it", style = MaterialTheme.typography.bodyMedium) }
            Text("Sent ${formatDateTime(claim.createdAt)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
