package com.lostnfound.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Claim
import com.lostnfound.app.data.ClaimRepository
import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.MAX_PHOTOS
import com.lostnfound.app.data.MatchMethod
import com.lostnfound.app.data.ModerationRepository
import com.lostnfound.app.data.ReportReason
import com.lostnfound.app.data.PhotoUploader
import com.lostnfound.app.data.ProfileRepository
import com.lostnfound.app.data.isStaff
import com.lostnfound.app.data.userMessage
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val item: Item? = null,
    val error: String? = null,
    val deleting: Boolean = false,
    val deleted: Boolean = false,
    /** Uploading or removing a photo. */
    val photoBusy: Boolean = false,
    /** Security desk staff: may change custody, and manage any item like its owner. */
    val staff: Boolean = false,
    /** Changing custody. */
    val custodyBusy: Boolean = false,
    /** Claims on this item: all of them if [canDecide], otherwise only the user's own. Newest first. */
    val claims: List<Claim> = emptyList(),
    /** From the server: this user approves or rejects claims (the finder, or desk staff at the desk). */
    val canDecide: Boolean = false,
    /** Sending a claim or a decision. */
    val claimBusy: Boolean = false,
    /** This user reported the item, in this visit (decision 0022). */
    val reported: Boolean = false,
    /** Sending a report, or staff restoring the item. */
    val moderationBusy: Boolean = false,
    /** A confirmation to show, e.g. "Thanks, staff will look at it." */
    val notice: String? = null,
    /** Possible matches for the user's own open item, best first (decision 0028). Null: not loaded. */
    val matches: List<Item>? = null,
    /** The server matched by words only, because the item has no embedding yet. */
    val matchesByWordsOnly: Boolean = false,
    /** Matches scoring at or above the alert cut-off: shown as "Strong match". */
    val strongMatchIds: Set<String> = emptySet(),
    val matchesError: String? = null,
    /** The match the user last said "Not mine" to, offered for undo while the screen is open (decision 0031). */
    val hiddenMatch: Item? = null,
) {
    /** The user's latest claim on this item, if any. */
    val myClaim: Claim? get() = claims.firstOrNull { it.mine }

    /**
     * Show "This is mine": an open found item someone else posted, with no live claim of ours.
     * A rejected claimant can't try again (decision 0006), so the button stays hidden for them.
     */
    val canClaim: Boolean
        get() = item != null && item.type == ItemType.FOUND && item.status == "OPEN" && !item.mine && !canDecide &&
            (myClaim == null || myClaim?.status == ClaimStatus.WITHDRAWN)

    /** Claims waiting for this user's decision. */
    val toDecide: List<Claim> get() = if (canDecide) claims.filter { it.status == ClaimStatus.PENDING } else emptyList()

    /** Decided claims, shown to the decider for the record. */
    val decided: List<Claim> get() = if (canDecide) claims.filter { it.status != ClaimStatus.PENDING } else emptyList()

    /** The owner, or staff, may delete the item and change its photos. The server checks this too. */
    val canManage: Boolean get() = item != null && (item.mine || staff)

    /** Anyone but its poster can report an item; staff remove it instead. */
    val canReport: Boolean get() = item != null && !item.mine && !staff && !reported

    /** Staff can show a hidden item again once they've looked at it. */
    val canRestore: Boolean get() = staff && item?.hidden == true

    /** Suggestions are for the poster's own open item. */
    val showMatches: Boolean get() = item != null && item.mine && item.status == "OPEN"

    /** Only the owner of a lost report can say a found item isn't theirs; the server checks this too. */
    val canSayNotMine: Boolean get() = showMatches && item?.type == ItemType.LOST

    /** Staff can record where an open found item is held. */
    val canSetCustody: Boolean get() = staff && item?.type == ItemType.FOUND && item.status == "OPEN"
}

/**
 * The item id comes from the navigation key, which Hilt can't know at compile time.
 * Assisted injection lets Hilt supply the repository while the screen supplies the id.
 */
@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
class DetailViewModel @AssistedInject constructor(
    @Assisted private val itemId: String,
    private val repo: ItemRepository,
    private val uploader: PhotoUploader,
    private val profile: ProfileRepository,
    private val claimRepo: ClaimRepository,
    private val moderation: ModerationRepository,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(itemId: String): DetailViewModel
    }

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            val staff = profile.isStaff()
            _state.update { it.copy(staff = staff) }
        }
    }

    fun load() {
        _state.update { it.copy(loading = it.item == null, error = null) }
        viewModelScope.launch {
            try {
                val item = repo.item(itemId)
                _state.update { it.copy(loading = false, item = item) }
                if (_state.value.showMatches) loadMatches()
                if (item.type == ItemType.FOUND) loadClaims()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    fun addPhotos(uris: List<String>) {
        val item = _state.value.item ?: return
        if (!_state.value.canManage || _state.value.photoBusy) return
        val room = MAX_PHOTOS - item.photos.size
        if (room <= 0 || uris.isEmpty()) return
        _state.update { it.copy(photoBusy = true, error = null) }
        viewModelScope.launch {
            val failed = uploader.upload(item.id, uris.take(room))
            _state.update {
                it.copy(photoBusy = false, error = if (failed > 0) "$failed photo(s) couldn't be uploaded. Try again." else null)
            }
            load()
        }
    }

    fun removePhoto(photoId: String) {
        val item = _state.value.item ?: return
        if (!_state.value.canManage || _state.value.photoBusy) return
        _state.update { it.copy(photoBusy = true, error = null) }
        viewModelScope.launch {
            try {
                repo.deletePhoto(photoId)
                _state.update { it.copy(photoBusy = false) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(photoBusy = false, error = e.userMessage()) }
            }
        }
    }

    fun delete() {
        val item = _state.value.item ?: return
        if (!_state.value.canManage || _state.value.deleting) return
        _state.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            try {
                repo.delete(item.id)
                _state.update { it.copy(deleting = false, deleted = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(deleting = false, error = e.userMessage()) }
            }
        }
    }

    /** Staff: a finder handed the item in (AT_DESK), or undo that (WITH_FINDER). */
    fun setCustody(custody: Custody) {
        val st = _state.value
        val item = st.item ?: return
        if (!st.canSetCustody || st.custodyBusy || item.custody == custody) return
        _state.update { it.copy(custodyBusy = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = repo.setCustody(item.id, custody)
                _state.update { it.copy(custodyBusy = false, item = updated) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(custodyBusy = false, error = e.userMessage()) }
            }
        }
    }

    // --- Possible matches (decision 0028) ----------------------------------------------------

    /** A failure here is shown in the matches section only; the item itself still shows. */
    fun loadMatches() {
        viewModelScope.launch {
            try {
                val result = repo.matches(itemId)
                _state.update {
                    it.copy(
                        matches = result.matches.map { m -> m.item },
                        matchesByWordsOnly = result.method == MatchMethod.TEXT,
                        // Word-match scores are on a different scale, so only hybrid scores count.
                        strongMatchIds = if (result.method != MatchMethod.HYBRID) emptySet()
                        else result.matches.filter { m -> m.score >= STRONG_MATCH_SCORE }.map { m -> m.item.id }.toSet(),
                        matchesError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(matchesError = e.userMessage()) }
            }
        }
    }

    /**
     * "Not mine" (decision 0031): the card goes at once, and comes back with the error if the
     * server didn't take it. The next-best match appears on the next load.
     */
    fun notMine(match: Item) {
        val st = _state.value
        if (!st.canSayNotMine) return
        _state.update { s -> s.copy(matches = s.matches?.filter { it.id != match.id }, hiddenMatch = match, error = null) }
        notMineJob = viewModelScope.launch {
            try {
                repo.setNotMine(itemId, match.id, notMine = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only drop the undo line if it's still about this match, not one hidden since
                _state.update { s -> s.copy(hiddenMatch = s.hiddenMatch?.takeIf { it.id != match.id }, error = e.userMessage()) }
                loadMatches()
            }
        }
    }

    /**
     * The last "Not mine" request. Undo waits for it: sent side by side, the undo could reach the
     * server first, and the "Not mine" landing after it would hide the match for good.
     */
    private var notMineJob: Job? = null

    fun undoNotMine() {
        val match = _state.value.hiddenMatch ?: return
        _state.update { it.copy(hiddenMatch = null, error = null) }
        viewModelScope.launch {
            notMineJob?.join()
            try {
                repo.setNotMine(itemId, match.id, notMine = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(hiddenMatch = match, error = e.userMessage()) }
                return@launch
            }
            loadMatches()
        }
    }

    // --- Claims (decision 0018) ------------------------------------------------------------

    /** Errors here are shown, but don't hide the item itself. */
    private suspend fun loadClaims() {
        try {
            val result = claimRepo.claimsOn(itemId)
            _state.update { it.copy(claims = result.claims, canDecide = result.canDecide) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.userMessage()) }
        }
    }

    /** Returns false (and shows why) if the answer is too short to send. */
    fun submitClaim(answer: String): Boolean {
        val st = _state.value
        if (!st.canClaim || st.claimBusy) return false
        if (answer.trim().length < MIN_ANSWER) {
            _state.update { it.copy(error = "Write a little more, so the finder can tell it's yours.") }
            return false
        }
        claimAction { claimRepo.claim(itemId, answer.trim()) }
        return true
    }

    fun withdraw(claimId: String) = claimAction { claimRepo.withdraw(claimId) }

    fun approve(claimId: String) = claimAction(reloadItem = true) { claimRepo.approve(claimId) }

    fun reject(claimId: String, note: String?) = claimAction { claimRepo.reject(claimId, note?.trim()?.ifEmpty { null }) }

    /** Runs one claim request, then reloads the claims (and the item, whose status an approval changes). */
    private fun claimAction(reloadItem: Boolean = false, block: suspend () -> Unit) {
        if (_state.value.claimBusy) return
        _state.update { it.copy(claimBusy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            }
            // Reload either way: after a 409 the screen should show what actually happened.
            if (reloadItem) {
                try {
                    val item = repo.item(itemId)
                    _state.update { it.copy(item = item) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep the old item; the claims below still show the outcome.
                }
            }
            loadClaims()
            _state.update { it.copy(claimBusy = false) }
        }
    }

    // --- Reports (decision 0022) -----------------------------------------------------------

    fun report(reason: ReportReason, note: String?) {
        val st = _state.value
        if (!st.canReport || st.moderationBusy) return
        _state.update { it.copy(moderationBusy = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                moderation.report(itemId, reason, note?.trim()?.ifEmpty { null })
                _state.update {
                    it.copy(moderationBusy = false, reported = true, notice = "Thanks. Security desk staff will look at it.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(moderationBusy = false, error = e.userMessage()) }
            }
        }
    }

    /** Staff: the item is fine. Shows it again and closes its reports. */
    fun restore() {
        val st = _state.value
        if (!st.canRestore || st.moderationBusy) return
        _state.update { it.copy(moderationBusy = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                val item = moderation.restore(itemId)
                _state.update { it.copy(moderationBusy = false, item = item, notice = "Restored. It's back in the feed.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(moderationBusy = false, error = e.userMessage()) }
            }
        }
    }

    companion object {
        const val MIN_ANSWER = 3
        const val MAX_ANSWER = 500
    }
}

/**
 * The server's alert cut-off (decision 0029, app.matching.alert-threshold): a hybrid score this high
 * is what sends a push, so the app calls it a strong match. Change both together.
 */
const val STRONG_MATCH_SCORE = 0.85
