package ro.fitnesshub.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.data.auth.AuthUser
import ro.fitnesshub.sync.ServerSync
import ro.fitnesshub.sync.SyncBanner

data class SyncBannerUiState(
    val banner: SyncBanner = SyncBanner.None,
    /** A sync started from the Retry button is running. */
    val retrying: Boolean = false,
)

/**
 * State of the offline / server-unavailable banner, for the whole app (it lives as long as the activity).
 * Combines three sources: the phone's connection, who is signed in, and how the last sync ended.
 */
class SyncBannerViewModel(
    isOnline: Flow<Boolean>,
    currentUser: Flow<AuthUser?>,
    private val serverConfigured: Boolean,
    private val serverSync: ServerSync,
) : ViewModel() {

    private val retrying = MutableStateFlow(false)

    val state: StateFlow<SyncBannerUiState> = combine(isOnline, currentUser, serverSync.lastResult, retrying) { online, user, last, retrying ->
        SyncBannerUiState(
            banner = SyncBanner.of(usesServer = serverConfigured && user != null, online = online, lastSync = last),
            retrying = retrying,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncBannerUiState())

    init {
        // Back online (not the first value, which is just the current state): sync right away,
        // so the banner goes away without waiting for the background retry.
        viewModelScope.launch {
            isOnline.drop(1).filter { it }.collect { retry() }
        }
    }

    /** Runs a sync now; the banner follows its result through ServerSync.lastResult. */
    fun retry() {
        if (retrying.value) return
        viewModelScope.launch {
            retrying.value = true
            try {
                serverSync.sync()
            } finally {
                retrying.value = false
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as FitnessHubApp).container
                SyncBannerViewModel(
                    isOnline = container.networkMonitor.isOnline,
                    currentUser = container.authRepository.currentUser,
                    serverConfigured = container.fitnessApi.isConfigured,
                    serverSync = container.serverSync,
                )
            }
        }
    }
}
