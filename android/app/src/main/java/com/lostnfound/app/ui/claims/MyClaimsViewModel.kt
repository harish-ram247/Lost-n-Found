package com.lostnfound.app.ui.claims

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.data.Claim
import com.lostnfound.app.data.ClaimRepository
import com.lostnfound.app.data.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MyClaimsState(
    val claims: List<Claim> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

/**
 * The signed-in user's claims, newest first. No paging: the server caps claims at 5 a day
 * and returns the latest 100, which is plenty for one screen.
 */
@HiltViewModel
class MyClaimsViewModel @Inject constructor(private val repo: ClaimRepository) : ViewModel() {

    private val _state = MutableStateFlow(MyClaimsState())
    val state: StateFlow<MyClaimsState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refresh()
        // A claim made or withdrawn on an item page shows here without pulling to refresh.
        viewModelScope.launch { repo.changes.collect { refresh() } }
    }

    fun refresh() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val claims = repo.mine()
                _state.update { it.copy(claims = claims, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }
}
