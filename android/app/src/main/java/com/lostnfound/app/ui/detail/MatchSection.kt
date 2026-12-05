package com.lostnfound.app.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.formatDate

/**
 * "Possible matches" on the user's own open item (decision 0028): the server's best suggestions
 * of the other kind (found items for a lost report, lost reports for a found item). Tapping one
 * opens it, where the usual claim flow applies.
 */
@Composable
fun MatchSection(state: DetailUiState, onRetry: () -> Unit, onOpenItem: (String) -> Unit) {
    val item = state.item ?: return
    if (!state.showMatches) return
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Possible matches", style = MaterialTheme.typography.titleSmall)
        val matches = state.matches
        when {
            state.matchesError != null && matches == null -> {
                Text(state.matchesError, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry) { Text("Try again") }
            }
            matches == null -> Text("Looking…", style = MaterialTheme.typography.bodyMedium)
            matches.isEmpty() -> Text(
                if (item.type == ItemType.LOST) "No found items look like this yet. Check back later."
                else "No lost reports look like this yet. Check back later.",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> {
                Text(
                    if (item.type == ItemType.LOST) "Found items that look like yours, closest first. Open one to claim it."
                    else "Lost reports that look like this, closest first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.matchesByWordsOnly) {
                    Text(
                        "Matched by shared words only for now. Better suggestions appear in a minute.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                matches.forEach { MatchCard(it, onClick = { onOpenItem(it.id) }) }
            }
        }
    }
}

@Composable
private fun MatchCard(item: Item, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(item.category.label, item.place?.name ?: item.placeNote, formatDate(item.eventTime)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
