package com.lostnfound.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lostnfound.app.data.Item
import com.lostnfound.app.ui.timeAgo
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * A pull-to-refresh list of item cards that loads the next page when scrolled to the end.
 * Used by the feed and by "My items".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagedItemList(
    state: ItemListState,
    empty: EmptyState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    showStatus: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    /** Space for a see-through header drawn over the list; the list scrolls under it. */
    topInset: Dp = 0.dp,
    /** When set, the list is the backdrop that frosted-glass bars and buttons blur (Haze). */
    hazeState: HazeState? = null,
) {
    val refreshState = rememberPullToRefreshState()
    val isRefreshing = state.loading && state.items.isNotEmpty()
    // Ids whose entrance has played, so cards animate in once, not every time they scroll back into view
    val appeared = remember { mutableSetOf<String>() }
    // The screen colour is part of the backdrop, so glass over an empty area still has something to tint
    val backdrop = if (hazeState != null) Modifier.hazeSource(hazeState).background(MaterialTheme.colorScheme.background) else Modifier
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
        state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = topInset),
            )
        },
    ) {
        when {
            state.loading && state.items.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            state.items.isEmpty() -> EmptyOrError(state.error, empty, onRetry = onRefresh, topInset = topInset, modifier = backdrop)

            else -> LazyColumn(
                state = listState,
                modifier = backdrop.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset + 8.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                    // animateItem: cards glide to their new places when the list changes (filter, refresh)
                    Box(Modifier.animateItem()) {
                        EntranceOnce(firstTime = appeared.add(item.id), index = index) {
                            ItemCard(item, showStatus, onClick = { onOpenItem(item.id) })
                        }
                    }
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

/**
 * A card's first appearance: fades in and rises a little, each card slightly after the one above,
 * so a page settles in from the top. Cards already seen appear instantly.
 */
@Composable
private fun EntranceOnce(firstTime: Boolean, index: Int, content: @Composable () -> Unit) {
    // Only opacity and offset animate, never size, so the list's scroll position isn't disturbed
    val progress = remember { Animatable(if (firstTime) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(index.coerceAtMost(8) * 40L)
            progress.animateTo(1f, tween(durationMillis = 320, easing = EaseOutCubic))
        }
    }
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 24.dp.toPx()
        },
    ) { content() }
}

@Composable
private fun ItemCard(item: Item, showStatus: Boolean, onClick: () -> Unit) {
    // Pressing a card sinks it slightly, so a tap feels physical before the next screen opens
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "press")
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
        interactionSource = interaction,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemThumbnail(item)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeLabel(item.type)
                    val note = if (showStatus) item.statusLabel() else if (item.mine) "Yours" else null
                    note?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (showStatus) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(item.place?.name ?: item.placeNote, timeAgo(item.eventTime)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The first photo, or the category's icon when there's none, so every card lines up. */
@Composable
private fun ItemThumbnail(item: Item) {
    val shape = MaterialTheme.shapes.medium
    val photo = item.photos.firstOrNull()
    if (photo != null) {
        // The 320 px thumbnail, not the full photo: a page of 20 cards stays light on mobile data
        AsyncImage(
            model = photo.url(thumb = true),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(64.dp).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
        )
    } else {
        Box(
            Modifier.size(64.dp).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.category.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun EmptyOrError(error: String?, empty: EmptyState, onRetry: () -> Unit, topInset: Dp, modifier: Modifier) {
    // A LazyColumn (not a Box) so pull-to-refresh still works on an empty screen.
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = topInset + 64.dp, bottom = 64.dp),
    ) {
        item {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    if (error != null) Icons.Outlined.CloudOff else empty.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    if (error != null) "Couldn't load the list" else empty.title,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    error ?: empty.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (error != null) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                } else {
                    empty.action?.let { (label, onClick) -> FilledTonalButton(onClick = onClick) { Text(label) } }
                }
            }
        }
    }
}

/** What an empty list says: an icon, a short title, one line of help, and maybe a button. */
data class EmptyState(
    val icon: ImageVector,
    val title: String,
    val text: String,
    val action: Pair<String, () -> Unit>? = null,
)
