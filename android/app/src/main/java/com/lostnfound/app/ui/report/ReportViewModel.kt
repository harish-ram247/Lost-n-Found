package com.lostnfound.app.ui.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Category
import com.lostnfound.app.data.CreateItemRequest
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

data class ReportForm(
    val type: ItemType = ItemType.LOST,
    val title: String = "",
    val description: String = "",
    val category: Category? = null,
    val placeNote: String = "",
    /** The day it was lost or found, in the phone's time zone. */
    val date: LocalDate,
    val custody: Custody? = null,
    val submitting: Boolean = false,
    /** Shown under the form after a failed submit. */
    val error: String? = null,
    /** Set when the server accepted the report; the screen then closes. */
    val createdId: String? = null,
)

@HiltViewModel
class ReportViewModel @Inject constructor(
    private val repo: ItemRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _form = MutableStateFlow(ReportForm(date = LocalDate.now(clock)))
    val form: StateFlow<ReportForm> = _form.asStateFlow()

    val today: LocalDate get() = LocalDate.now(clock)

    fun setType(type: ItemType) = _form.update {
        // Custody only applies to found items; the server rejects it on lost ones.
        it.copy(type = type, custody = if (type == ItemType.FOUND) it.custody else null, error = null)
    }

    fun setTitle(v: String) = _form.update { it.copy(title = v.take(MAX_TITLE), error = null) }
    fun setDescription(v: String) = _form.update { it.copy(description = v.take(MAX_DESCRIPTION), error = null) }
    fun setCategory(v: Category) = _form.update { it.copy(category = v, error = null) }
    fun setPlaceNote(v: String) = _form.update { it.copy(placeNote = v.take(MAX_PLACE), error = null) }
    fun setDate(v: LocalDate) = _form.update { it.copy(date = v, error = null) }
    fun setCustody(v: Custody) = _form.update { it.copy(custody = v, error = null) }

    fun submit() {
        val f = _form.value
        if (f.submitting) return
        validate(f)?.let { problem ->
            _form.update { it.copy(error = problem) }
            return
        }
        _form.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            try {
                val created = repo.create(
                    CreateItemRequest(
                        type = f.type,
                        title = f.title.trim(),
                        description = f.description.trim(),
                        category = f.category!!,
                        placeNote = f.placeNote.trim(),
                        eventTime = eventTime(f.date).toString(),
                        custody = if (f.type == ItemType.FOUND) f.custody else null,
                    ),
                )
                _form.update { it.copy(submitting = false, createdId = created.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(submitting = false, error = e.userMessage()) }
            }
        }
    }

    /**
     * The form asks only for a day. Today means "just now"; an earlier day becomes midday,
     * which is never in the future and is within a few hours of the real time.
     */
    internal fun eventTime(date: LocalDate): Instant =
        if (!date.isBefore(today)) clock.instant()
        else date.atTime(LocalTime.NOON).atZone(clock.zone).toInstant()

    /** Mirrors the server's rules (backend ItemService) so most mistakes are caught before sending. */
    internal fun validate(f: ReportForm): String? = when {
        f.title.trim().length < 3 -> "Give it a short title (at least 3 characters)."
        f.description.isBlank() -> "Add a description: colour, brand, marks, what's inside."
        f.category == null -> "Pick a category."
        f.placeNote.isBlank() -> "Say where it was ${if (f.type == ItemType.LOST) "lost" else "found"}."
        f.date.isAfter(today) -> "The date can't be in the future."
        f.date.isBefore(today.minusDays(MAX_DAYS_BACK)) -> "Only items from the last $MAX_DAYS_BACK days can be reported."
        f.type == ItemType.FOUND && f.custody == null -> "Say who has the item now."
        else -> null
    }

    companion object {
        const val MAX_TITLE = 80
        const val MAX_DESCRIPTION = 1000
        const val MAX_PLACE = 200
        const val MAX_DAYS_BACK = 90L
    }
}
