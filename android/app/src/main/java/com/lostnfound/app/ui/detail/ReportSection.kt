package com.lostnfound.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lostnfound.app.data.ReportReason

/** Shown at the top of a hidden item, which only its poster and staff can open (decision 0022). */
@Composable
fun HiddenNotice(mine: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            if (mine) "Hidden from the feed. Several people reported this post, so security desk staff will review it."
            else "Hidden from the feed after several reports. Restore it if it's fine, or delete it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** "Report this post" for members, and "Restore" for staff on a hidden item. */
@Composable
fun ReportSection(state: DetailUiState, vm: DetailViewModel) {
    var reporting by rememberSaveable { mutableStateOf(false) }

    state.notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (state.canRestore) {
        Button(onClick = vm::restore, enabled = !state.moderationBusy, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.moderationBusy) "Restoring…" else "Restore: it's fine")
        }
    }
    if (state.canReport) {
        TextButton(onClick = { reporting = true }, enabled = !state.moderationBusy) { Text("Report this post") }
    }

    if (reporting) {
        ReportDialog(
            onDismiss = { reporting = false },
            onReport = { reason, note -> reporting = false; vm.report(reason, note) },
        )
    }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onReport: (ReportReason, String?) -> Unit) {
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report this post") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Security desk staff will see your reason, but not who sent it. " +
                        "If several people report a post, it's hidden until staff look at it.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Column(Modifier.selectableGroup()) {
                    ReportReason.entries.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = reason == r, onClick = null)
                            Text(r.label, Modifier.padding(start = 8.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= MAX_NOTE) note = it },
                    label = { Text("Anything staff should know (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { reason?.let { onReport(it, note) } }, enabled = reason != null) { Text("Report") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val MAX_NOTE = 300
