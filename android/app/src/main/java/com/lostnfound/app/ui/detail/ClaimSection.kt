package com.lostnfound.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lostnfound.app.data.Claim
import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.formatDateTime

/**
 * The claims part of an item's page (decision 0018). Three views:
 * - someone who might own the item: "This is mine", then their claim's progress;
 * - whoever decides (the finder, or desk staff for items at the desk): the answers, with Approve and Reject;
 * - a finder whose item is at the desk: a note that the desk decides now.
 */
@Composable
fun ClaimSection(state: DetailUiState, vm: DetailViewModel) {
    val item = state.item ?: return
    if (item.type != ItemType.FOUND) return

    var claiming by rememberSaveable { mutableStateOf(false) }
    var approving by rememberSaveable { mutableStateOf<String?>(null) }
    var rejecting by rememberSaveable { mutableStateOf<String?>(null) }

    val mine = state.myClaim
    if (state.canClaim || mine != null || state.canDecide || item.mine) HorizontalDivider()

    if (mine != null && !state.canDecide) {
        MyClaimCard(mine, busy = state.claimBusy, onWithdraw = { vm.withdraw(mine.id) })
    }
    if (state.canClaim) {
        Button(onClick = { claiming = true }, enabled = !state.claimBusy, modifier = Modifier.fillMaxWidth()) {
            Text(if (mine?.status == ClaimStatus.WITHDRAWN) "Claim it again" else "This is mine")
        }
    }

    if (state.canDecide) {
        Text(
            if (state.toDecide.isEmpty()) "No claims waiting" else "Claims waiting (${state.toDecide.size})",
            style = MaterialTheme.typography.titleSmall,
        )
        state.toDecide.forEach { claim ->
            DecideCard(
                claim = claim,
                busy = state.claimBusy,
                onApprove = { approving = claim.id },
                onReject = { rejecting = claim.id },
            )
        }
        state.decided.forEach { DecidedCard(it) }
    } else if (item.mine && item.custody == Custody.AT_DESK) {
        Text(
            "This item is at the security desk, so desk staff check claims and hand it over.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    if (claiming) {
        ClaimDialog(
            question = item.claimQuestion.orEmpty(),
            onDismiss = { claiming = false },
            onSend = { answer -> if (vm.submitClaim(answer)) claiming = false },
        )
    }
    approving?.let { id ->
        AlertDialog(
            onDismissRequest = { approving = null },
            title = { Text("Approve this claim?") },
            text = {
                Text(
                    "The item is marked as claimed and any other claims are closed. " +
                        "You'll both see each other's email to arrange the handover.",
                )
            },
            confirmButton = { TextButton(onClick = { approving = null; vm.approve(id) }) { Text("Approve") } },
            dismissButton = { TextButton(onClick = { approving = null }) { Text("Cancel") } },
        )
    }
    rejecting?.let { id ->
        RejectDialog(onDismiss = { rejecting = null }, onReject = { note -> rejecting = null; vm.reject(id, note) })
    }
}

@Composable
private fun MyClaimCard(claim: Claim, busy: Boolean, onWithdraw: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Your claim: ${claim.status.label}", style = MaterialTheme.typography.titleSmall)
            Text("You answered: ${claim.answer}", style = MaterialTheme.typography.bodyMedium)
            claim.decisionNote?.let { Text("Note: $it", style = MaterialTheme.typography.bodyMedium) }
            Handover(claim)
            if (claim.status == ClaimStatus.PENDING) {
                TextButton(onClick = onWithdraw, enabled = !busy) { Text("Withdraw claim") }
            }
        }
    }
}

@Composable
private fun DecideCard(claim: Claim, busy: Boolean, onApprove: () -> Unit, onReject: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(claim.question, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(claim.answer, style = MaterialTheme.typography.bodyLarge)
            Text("Sent ${formatDateTime(claim.createdAt)}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onApprove, enabled = !busy) { Text("Approve") }
                OutlinedButton(onClick = onReject, enabled = !busy) { Text("Reject") }
            }
        }
    }
}

@Composable
private fun DecidedCard(claim: Claim) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${claim.status.label}: \"${claim.answer}\"", style = MaterialTheme.typography.bodyMedium)
        Handover(claim)
    }
}

/** After approval: what to do next, and the other side's email (selectable, to copy). */
@Composable
private fun Handover(claim: Claim) {
    claim.handover?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    claim.contactEmail?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyLarge) } }
}

@Composable
private fun ClaimDialog(question: String, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var answer by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Is this yours?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question, style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it.take(DetailViewModel.MAX_ANSWER) },
                    label = { Text("Your answer") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Only the person who decides sees your answer. A rejected claim can't be made again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSend(answer) }) { Text("Send claim") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RejectDialog(onDismiss: () -> Unit, onReject: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reject this claim?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("They won't be able to claim this item again.")
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(300) },
                    label = { Text("Note for them (optional)") },
                    supportingText = { Text("Don't reveal the right answer.") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onReject(note) }) { Text("Reject") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
