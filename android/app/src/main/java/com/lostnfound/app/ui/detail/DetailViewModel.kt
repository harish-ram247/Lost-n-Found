package com.lostnfound.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.MAX_PHOTOS
import com.lostnfound.app.data.PhotoUploader
import com.lostnfound.app.data.ProfileRepository
import com.lostnfound.app.data.isStaff
import com.lostnfound.app.data.userMessage
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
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
) {
    /** The owner, or staff, may delete the item and change its photos. The server checks this too. */
    val canManage: Boolean get() = item != null && (item.mine || staff)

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
}
