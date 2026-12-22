package com.vibeplayer.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vibeplayer.app.data.local.datastore.SettingsDataStore
import com.vibeplayer.app.data.repository.ActiveSessionManager
import com.vibeplayer.app.data.repository.MediaServerRepository
import com.vibeplayer.app.model.HomeLayout
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.model.MediaLibrary
import com.vibeplayer.app.model.ServiceType
import com.vibeplayer.app.security.PrivacyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val serverId: String = "",
    val serverName: String = "",
    val serviceType: ServiceType = ServiceType.EMBY,
    val continueWatching: List<MediaItem> = emptyList(),
    val libraries: List<MediaLibrary> = emptyList(),
    val suggestedSeries: List<MediaItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: MediaServerRepository,
    private val activeSessionManager: ActiveSessionManager,
    private val privacyManager: PrivacyManager,
    settings: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    val homeLayout = combine(settings.appearancePreferences, activeSessionManager.activeSession) { prefs, session ->
        if (session?.server?.serviceType == ServiceType.JELLYFIN) prefs.jellyfinHomeLayout else prefs.embyHomeLayout
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeLayout.TRENDY)

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            privacyManager.privacyMode.collect { unlocked ->
                val server = activeSessionManager.activeSession.value?.server
                if (!unlocked && server?.privateMode == true) _uiState.value = HomeUiState()
                else if (unlocked && server?.privateMode == true) load()
            }
        }
        load()
    }

    fun load() {
        val session = activeSessionManager.activeSession.value ?: return
        if (session.server.privateMode && !privacyManager.privacyMode.value) {
            _uiState.value = HomeUiState()
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = true,
                    error = null,
                    serverId = session.server.id,
                    serverName = session.server.name,
                    serviceType = session.server.serviceType
                )
            }
            val client = repository.clientFor(session.server.serviceType)
            coroutineScope {
                val continueDeferred = async { client.fetchContinueWatching(session, limit = 24) }
                val librariesDeferred = async { client.fetchLibraries(session) }
                val suggestionsDeferred = async { client.fetchSuggestedSeries(session, limit = 12) }

                val continueResult = continueDeferred.await()
                val continueWatching: List<MediaItem> = continueResult.getOrDefault(emptyList())
                val librariesResult = librariesDeferred.await()
                val libraries: List<MediaLibrary> = librariesResult.getOrDefault(emptyList())
                val suggestedResult = suggestionsDeferred.await()
                val suggested: List<MediaItem> = suggestedResult.getOrDefault(emptyList())

                // Match desktop client: recommendation failures fall back to continue watching
                // without surfacing an error banner when primary rails loaded successfully.
                val primaryError = continueResult.exceptionOrNull() ?: librariesResult.exceptionOrNull()
                val error = when {
                    primaryError != null && continueWatching.isEmpty() && libraries.isEmpty() ->
                        primaryError.message ?: "Failed to load home"
                    primaryError != null -> primaryError.message
                    continueWatching.isEmpty() && libraries.isEmpty() && suggested.isEmpty() ->
                        suggestedResult.exceptionOrNull()?.message
                    else -> null
                }

                _uiState.update {
                    it.copy(
                        continueWatching = continueWatching,
                        libraries = libraries,
                        suggestedSeries = suggested,
                        loading = false,
                        error = error
                    )
                }
            }
        }
    }
}
