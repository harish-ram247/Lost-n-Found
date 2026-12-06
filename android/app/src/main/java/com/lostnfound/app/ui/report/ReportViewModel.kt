package com.lostnfound.app.ui.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Category
import com.lostnfound.app.data.CreateItemRequest
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.MAX_PHOTOS
import com.lostnfound.app.data.Place
import com.lostnfound.app.data.PhotoUploader
import com.lostnfound.app.data.ProfileRepository
import com.lostnfound.app.data.isStaff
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
    /** Campus places for the picker, loaded when the form opens. Empty: only the note is shown. */
    val places: List<Place> = emptyList(),
    /** The picked campus place. The matching score adds a bonus for the same place (decision 0027). */
    val placeId: String? = null,
    /** Optional detail ("room 203, back row"), or the whole place when none in the list fits. */
    val placeNote: String = "",
    /** The day it was lost or found, in the phone's time zone. */
    val date: LocalDate,
    /** Only staff choose custody; a member's found item is always WITH_FINDER (decision 0016). */
    val custody: Custody? = null,
    /** Security desk staff see the custody choice. Loaded from the server when the form opens. */
    val staff: Boolean = false,
    /** FOUND only: the finder's question for claimants (decision 0018). Blank: the server's default. */
    val claimQuestion: String = "",
    /** Picked photos (content:// addresses), uploaded after the item is created. */
    val photos: List<String> = emptyList(),
    val submitting: Boolean = false,
    /** What the Post button says while working, e.g. "Uploading photo 2 of 3". */
    val progress: String? = null,
    /** Shown under the form after a failed submit. */
    val error: String? = null,
    /** Set when the server accepted the report; the screen then closes. */
    val createdId: String? = null,
    /** Photos that failed to upload; the item was still posted, and photos can be added from its page. */
    val failedPhotos: Int = 0,
)

@HiltViewModel
class ReportViewModel @Inject constructor(
    private val repo: ItemRepository,
    private val clock: Clock,
    private val uploader: PhotoUploader,
    private val profile: ProfileRepository,
) : ViewModel() {

    private val _form = MutableStateFlow(ReportForm(date = LocalDate.now(clock)))
    val form: StateFlow<ReportForm> = _form.asStateFlow()

    init {
        viewModelScope.launch {
            // Without the list the form still works: the note alone is enough for the server.
            try {
                val places = repo.places()
                _form.update { it.copy(places = places) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        viewModelScope.launch {
            if (profile.isStaff()) {
                // Staff mostly post items handed in at the desk, so that's the default.
                _form.update { it.copy(staff = true, custody = if (it.type == ItemType.FOUND) Custody.AT_DESK else null) }
            }
        }
    }

    val today: LocalDate get() = LocalDate.now(clock)

    fun setType(type: ItemType) = _form.update {
        // Custody only applies to found items; the server rejects it on lost ones.
        it.copy(type = type, custody = if (type == ItemType.FOUND) it.custody ?: defaultCustody(it.staff) else null, error = null)
    }

    fun setTitle(v: String) = _form.update { it.copy(title = v.take(MAX_TITLE), error = null) }
    fun setDescription(v: String) = _form.update { it.copy(description = v.take(MAX_DESCRIPTION), error = null) }
    fun setCategory(v: Category) = _form.update { it.copy(category = v, error = null) }
    /** null: "not in the list", so the note says where. */
    fun setPlace(id: String?) = _form.update { it.copy(placeId = id, error = null) }
    fun setPlaceNote(v: String) = _form.update { it.copy(placeNote = v.take(MAX_PLACE), error = null) }
    fun setDate(v: LocalDate) = _form.update { it.copy(date = v, error = null) }
    fun setClaimQuestion(v: String) = _form.update { it.copy(claimQuestion = v.take(MAX_QUESTION), error = null) }
    fun setCustody(v: Custody) = _form.update { if (it.staff) it.copy(custody = v, error = null) else it }

    private fun defaultCustody(staff: Boolean) = if (staff) Custody.AT_DESK else Custody.WITH_FINDER

    fun addPhotos(uris: List<String>) = _form.update {
        it.copy(photos = (it.photos + uris).distinct().take(MAX_PHOTOS), error = null)
    }

    fun removePhoto(uri: String) = _form.update { it.copy(photos = it.photos - uri) }

    fun submit() {
        val f = _form.value
        if (f.submitting) return
        validate(f)?.let { problem ->
            _form.update { it.copy(error = problem) }
            return
        }
        _form.update { it.copy(submitting = true, error = null, progress = "Posting…") }
        viewModelScope.launch {
            try {
                val created = repo.create(
                    CreateItemRequest(
                        type = f.type,
                        title = f.title.trim(),
                        description = f.description.trim(),
                        category = f.category!!,
                        placeId = f.placeId,
                        placeNote = f.placeNote.trim().ifEmpty { null },
                        eventTime = eventTime(f.date).toString(),
                        custody = when {
                            f.type == ItemType.LOST -> null
                            f.staff -> f.custody
                            else -> Custody.WITH_FINDER // the server refuses AT_DESK from members
                        },
                        // Only found items have one; the server refuses it on lost items.
                        claimQuestion = f.claimQuestion.trim().takeIf { f.type == ItemType.FOUND && it.isNotEmpty() },
                    ),
                )
                // The item exists now. Photo failures don't undo it; they're reported instead.
                val failed = uploader.upload(created.id, f.photos) { done ->
                    _form.update { it.copy(progress = "Uploading photo ${done + 1} of ${f.photos.size}…") }
                }
                _form.update { it.copy(submitting = false, progress = null, failedPhotos = failed, createdId = created.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(submitting = false, progress = null, error = e.userMessage()) }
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
        f.placeId == null && f.placeNote.isBlank() ->
            "Pick where it was ${if (f.type == ItemType.LOST) "lost" else "found"}, or describe the place."
        f.date.isAfter(today) -> "The date can't be in the future."
        f.date.isBefore(today.minusDays(MAX_DAYS_BACK)) -> "Only items from the last $MAX_DAYS_BACK days can be reported."
        f.type == ItemType.FOUND && f.staff && f.custody == null -> "Say who has the item now."
        f.type == ItemType.FOUND && f.claimQuestion.isNotBlank() && f.claimQuestion.trim().length < MIN_QUESTION ->
            "Make the question for the owner a little longer, or leave it empty."
        else -> null
    }

    companion object {
        const val MAX_TITLE = 80
        const val MAX_DESCRIPTION = 1000
        const val MAX_PLACE = 200
        const val MIN_QUESTION = 5
        const val MAX_QUESTION = 200
        const val MAX_DAYS_BACK = 90L
    }
}
