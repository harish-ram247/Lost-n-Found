package com.lostnfound.app.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.formatDate

/**
 * "Possible matches" on the user's own open item (decision 0028): the server's best suggestions
 * of the other kind (found items for a lost report, lost reports for a found item). Tapping one
 * opens it, where the usual claim flow applies. On a lost report, "Not mine" rules a found item out
 * (decision 0031), with an undo while the screen is open.
 */
@Composable
fun MatchSection(
    state: DetailUiState,
    onRetry: () -> Unit,
    onOpenItem: (String) -> Unit,
    onNotMine: (Item) -> Unit,
    onUndoNotMine: () -> Unit,
) {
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
                matches.forEach { m ->
                    MatchCard(m, strong = m.id in state.strongMatchIds, onClick = { onOpenItem(m.id) }, onNotMine = if (state.canSayNotMine) ({ onNotMine(m) }) else null)
                }
            }
        }
        state.hiddenMatch?.let { hidden ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Hidden \"${hidden.title}\". You won't be alerted about it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUndoNotMine) { Text("Undo") }
            }
        }
    }
}

@Composable
private fun MatchCard(item: Item, strong: Boolean, onClick: () -> Unit, onNotMine: (() -> Unit)?) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        // A strong match is tinted with the brand colour, so the best candidate stands out at a glance
        colors = if (strong) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (strong) StrongMatchLabel()
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(item.category.label, item.place?.name ?: item.placeNote, formatDate(item.eventTime)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onNotMine != null) TextButton(onClick = onNotMine) { Text("Not mine") }
        }
    }
}

/** The same cut-off that sends a match alert, so "strong" means something specific. */
@Composable
private fun StrongMatchLabel() {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.TaskAlt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Text("Strong match", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
