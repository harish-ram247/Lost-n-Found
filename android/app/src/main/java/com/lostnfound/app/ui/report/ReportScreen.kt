package com.lostnfound.app.ui.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.Category
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.MAX_PHOTOS
import com.lostnfound.app.data.Place
import com.lostnfound.app.ui.common.PhotoRow
import com.lostnfound.app.ui.common.PhotoTile
import com.lostnfound.app.ui.common.rememberPhotoPicker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(vm: ReportViewModel, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val form by vm.form.collectAsStateWithLifecycle()
    var pickingDate by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val pickPhotos = rememberPhotoPicker(vm::addPhotos)
    LaunchedEffect(form.createdId) {
        val id = form.createdId ?: return@LaunchedEffect
        if (form.failedPhotos > 0) {
            android.widget.Toast.makeText(
                context,
                "Posted, but ${form.failedPhotos} photo(s) didn't upload. You can add them from the item's page.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        onCreated(id)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Report an item") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ItemType.entries.forEachIndexed { i, type ->
                    SegmentedButton(
                        selected = form.type == type,
                        onClick = { vm.setType(type) },
                        shape = SegmentedButtonDefaults.itemShape(i, ItemType.entries.size),
                    ) { Text("I ${if (type == ItemType.LOST) "lost" else "found"} something") }
                }
            }

            OutlinedTextField(
                value = form.title,
                onValueChange = vm::setTitle,
                label = { Text("Title") },
                placeholder = { Text("Black HP laptop charger") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.description,
                onValueChange = vm::setDescription,
                label = { Text("Description") },
                supportingText = {
                    Text(
                        if (form.type == ItemType.FOUND) "Leave out one detail only the owner would know; ask for it when they claim."
                        else "Colour, brand, stickers, what was inside.",
                    )
                },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Photos (optional, up to $MAX_PHOTOS)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Location data is removed before upload. Don't show ID numbers, names or faces.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PhotoRow(
                photos = form.photos.mapIndexed { i, uri -> PhotoTile(uri, uri, "Photo ${i + 1}") },
                tileSize = 96.dp,
                onRemove = vm::removePhoto,
                onAdd = pickPhotos,
                enabled = !form.submitting,
            )

            Text("Category", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category.entries.forEach { c ->
                    FilterChip(selected = form.category == c, onClick = { vm.setCategory(c) }, label = { Text(c.label) })
                }
            }

            val where = if (form.type == ItemType.LOST) "Where did you lose it?" else "Where did you find it?"
            if (form.places.isNotEmpty()) {
                PlacePicker(form.places, form.placeId, label = where, onPick = vm::setPlace)
            }
            OutlinedTextField(
                value = form.placeNote,
                onValueChange = vm::setPlaceNote,
                // With a place picked, the note is extra detail; without one, it's the place itself.
                label = { Text(if (form.places.isNotEmpty() && form.placeId != null) "More detail (optional)" else if (form.places.isNotEmpty()) "Or describe the place" else where) },
                placeholder = { Text(if (form.placeId != null) "Room 203, back row" else "Library, 2nd floor reading room") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth()) {
                Text("When: " + if (form.date == vm.today) "Today" else form.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
            }

            if (form.type == ItemType.FOUND && form.staff) {
                Text("Where is it now?", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Custody.entries.forEach { c ->
                        FilterChip(selected = form.custody == c, onClick = { vm.setCustody(c) }, label = { Text(c.label) })
                    }
                }
            } else if (form.type == ItemType.FOUND) {
                Text(
                    "Keep it safe until the owner claims it. If you hand it in at the security desk instead, " +
                        "the desk will mark it as handed in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (form.type == ItemType.FOUND) {
                OutlinedTextField(
                    value = form.claimQuestion,
                    onValueChange = vm::setClaimQuestion,
                    label = { Text("Question for the owner (optional)") },
                    placeholder = { Text("What's on the keyring?") },
                    supportingText = {
                        Text("Anyone can read this, so don't give the answer away. Leave it out of the description too.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            form.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Button(onClick = vm::submit, enabled = !form.submitting, modifier = Modifier.fillMaxWidth()) {
                if (form.submitting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    form.progress?.let { Text("  $it") }
                } else {
                    Text("Post")
                }
            }
        }
    }

    if (pickingDate) {
        DateDialog(
            initial = form.date,
            today = vm.today,
            onPick = { vm.setDate(it); pickingDate = false },
            onDismiss = { pickingDate = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The Material date picker works in UTC milliseconds at midnight of each day.
    fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val earliest = today.minusDays(ReportViewModel.MAX_DAYS_BACK)
    val selectable = remember(today) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                utcTimeMillis in earliest.millis()..today.millis()
        }
    }
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.millis(), selectableDates = selectable)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

/** A dropdown of campus places. The last option, "Not in the list", clears the choice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlacePicker(places: List<Place>, selectedId: String?, label: String, onPick: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = places.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text("Pick a place") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            singleLine = true,
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            places.forEach { place ->
                DropdownMenuItem(text = { Text(place.name) }, onClick = { onPick(place.id); expanded = false })
            }
            DropdownMenuItem(text = { Text("Not in the list") }, onClick = { onPick(null); expanded = false })
        }
    }
}
