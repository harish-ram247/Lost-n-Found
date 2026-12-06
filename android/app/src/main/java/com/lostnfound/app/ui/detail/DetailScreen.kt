package com.lostnfound.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.MAX_PHOTOS
import com.lostnfound.app.ui.common.PhotoRow
import com.lostnfound.app.ui.common.PhotoTile
import com.lostnfound.app.ui.common.rememberPhotoPicker
import com.lostnfound.app.ui.common.statusLabel
import com.lostnfound.app.ui.formatDate
import com.lostnfound.app.ui.formatDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(vm: DetailViewModel, onBack: () -> Unit, onOpenItem: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    val pickPhotos = rememberPhotoPicker(vm::addPhotos)

    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.item?.type?.let { "${it.label} item" } ?: "Item") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val item = state.item
        when {
            item != null -> ItemDetails(
                item = item,
                matches = {
                    MatchSection(
                        state, onRetry = vm::loadMatches, onOpenItem = onOpenItem,
                        onNotMine = vm::notMine, onUndoNotMine = vm::undoNotMine,
                    )
                },
                claims = { ClaimSection(state, vm) },
                report = { ReportSection(state, vm) },
                error = state.error,
                deleting = state.deleting,
                photoBusy = state.photoBusy,
                canManage = state.canManage,
                canSetCustody = state.canSetCustody,
                custodyBusy = state.custodyBusy,
                onSetCustody = vm::setCustody,
                onDelete = { confirming = true },
                onAddPhoto = pickPhotos,
                onRemovePhoto = vm::removePhoto,
                modifier = Modifier.padding(padding),
            )

            state.loading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            else -> Column(
                Modifier.padding(padding).fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = vm::load) { Text("Retry") }
            }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Delete this report?") },
            text = { Text("It will be removed from the feed. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirming = false; vm.delete() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ItemDetails(
    item: Item,
    matches: @Composable () -> Unit,
    claims: @Composable () -> Unit,
    report: @Composable () -> Unit,
    error: String?,
    deleting: Boolean,
    photoBusy: Boolean,
    canManage: Boolean,
    canSetCustody: Boolean,
    custodyBusy: Boolean,
    onSetCustody: (Custody) -> Unit,
    onDelete: () -> Unit,
    onAddPhoto: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (item.hidden) HiddenNotice(mine = item.mine)
        if (item.photos.isNotEmpty() || canManage) {
            PhotoRow(
                photos = item.photos.mapIndexed { i, p -> PhotoTile(p.id, p.url(), "Photo ${i + 1} of ${item.title}") },
                tileSize = 200.dp,
                onRemove = if (canManage) onRemovePhoto else null,
                onAdd = if (canManage && item.photos.size < MAX_PHOTOS) onAddPhoto else null,
                enabled = !photoBusy,
            )
            if (photoBusy) Text("Updating photos…", style = MaterialTheme.typography.bodySmall)
        }
        Text(item.title, style = MaterialTheme.typography.headlineSmall)
        item.statusLabel()?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error) }
        Text(item.description, style = MaterialTheme.typography.bodyLarge)
        HorizontalDivider()
        Field("Category", item.category.label)
        Field(if (item.type == ItemType.LOST) "Lost at" else "Found at", item.place?.name ?: item.placeNote.orEmpty())
        Field(if (item.type == ItemType.LOST) "Lost on" else "Found on", formatDate(item.eventTime))
        item.custody?.let { Field("Where it is now", it.label) }
        Field("Posted", formatDateTime(item.createdAt))
        Field("Leaves the feed", formatDate(item.expiresAt))
        // Only the owner needs this; it tells them their data doesn't stay forever.
        if (item.mine) item.deletesAt?.let { Field("Deleted from the server", formatDate(it)) }

        if (canSetCustody) {
            HorizontalDivider()
            Text("Security desk", style = MaterialTheme.typography.titleSmall)
            if (item.custody == Custody.AT_DESK) {
                Text("Marked as held at the desk.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { onSetCustody(Custody.WITH_FINDER) }, enabled = !custodyBusy) {
                    Text("Not at the desk after all")
                }
            } else {
                Button(onClick = { onSetCustody(Custody.AT_DESK) }, enabled = !custodyBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (custodyBusy) "Saving…" else "Mark as handed in at the desk")
                }
            }
        }

        matches()
        claims()
        report()

        if (canManage) {
            HorizontalDivider()
            Text(
                if (item.mine) "You posted this." else "You can remove this post as security desk staff.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (canManage) {
            OutlinedButton(onClick = onDelete, enabled = !deleting, modifier = Modifier.fillMaxWidth()) {
                Text(if (deleting) "Deleting…" else "Delete report")
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
