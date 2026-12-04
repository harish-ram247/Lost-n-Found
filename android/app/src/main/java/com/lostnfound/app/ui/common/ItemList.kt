package com.lostnfound.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lostnfound.app.data.Item
import com.lostnfound.app.ui.formatDate
import java.time.Instant

/**
 * A pull-to-refresh list of item cards that loads the next page when scrolled to the end.
 * Used by the feed and by "My items".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagedItemList(
    state: ItemListState,
    emptyText: String,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    showStatus: Boolean = false,
) {
    PullToRefreshBox(
        isRefreshing = state.loading && state.items.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        when {
            state.loading && state.items.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            state.items.isEmpty() -> EmptyOrError(state.error, emptyText, onRetry = onRefresh)

            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.items, key = Item::id) { item ->
                    ItemCard(item, showStatus, onClick = { onOpenItem(item.id) })
                }
                if (state.nextCursor != null) {
                    item(key = "more") {
                        if (state.error != null && !state.loadingMore) {
                            TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                Text("Couldn't load more. Retry")
                            }
                        } else {
                            // Reaching this row means the user scrolled to the end: fetch the next page.
                            LaunchedEffect(state.items.size) { onLoadMore() }
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Expired", "Closed" and so on; null for an item that is open and live. */
fun Item.statusLabel(now: Instant = Instant.now()): String? = when {
    status != "OPEN" -> status.lowercase().replaceFirstChar(Char::uppercase)
    runCatching { Instant.parse(expiresAt).isBefore(now) }.getOrDefault(false) -> "Expired"
    else -> null
}

@Composable
private fun ItemCard(item: Item, showStatus: Boolean, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
      Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        item.photos.firstOrNull()?.let { photo ->
            // The 320 px thumbnail, not the full photo: a page of 20 cards stays light on mobile data
            AsyncImage(
                model = photo.url(thumb = true),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = onClick, label = { Text(item.type.label) })
                Text(item.category.label, style = MaterialTheme.typography.labelLarge)
                if (showStatus) {
                    item.statusLabel()?.let {
                        Text("· $it", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    }
                } else if (item.mine) {
                    Text("· Yours", style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(item.place?.name ?: item.placeNote, formatDate(item.eventTime)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
      }
    }
}

@Composable
private fun EmptyOrError(error: String?, emptyText: String, onRetry: () -> Unit) {
    // A LazyColumn (not a Box) so pull-to-refresh still works on an empty screen.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(32.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    error ?: emptyText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) TextButton(onClick = onRetry) { Text("Retry") }
            }
        }
    }
}
