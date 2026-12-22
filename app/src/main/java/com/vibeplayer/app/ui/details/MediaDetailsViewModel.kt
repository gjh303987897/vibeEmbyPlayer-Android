package com.vibeplayer.app.ui.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vibeplayer.app.data.remote.MediaServerClient
import com.vibeplayer.app.data.repository.ActiveSessionManager
import com.vibeplayer.app.data.repository.MediaServerRepository
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.model.UserSession
import com.vibeplayer.app.security.PrivacyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailsUiState(
    val item: MediaItem? = null,
    val seasons: List<MediaItem> = emptyList(),
    val selectedSeasonId: String = "",
    val episodes: List<MediaItem> = emptyList(),
    val selectedEpisodeId: String = "",
    val loading: Boolean = false,
    val episodesLoading: Boolean = false,
    val error: String? = null
) {
    /**
     * Resolves the concrete playable item for the primary Play button:
     * for a Series, targets the highlighted/resumable episode instead of the
     * non-playable Series container itself.
     */
    val activePlaybackItem: MediaItem?
        get() {
            val current = item ?: return null
            val isSeries = current.itemType.equals("Series", ignoreCase = true)
            val isEpisode = current.itemType.equals("Episode", ignoreCase = true)
            if (isSeries || isEpisode) {
                episodes.firstOrNull { it.id == selectedEpisodeId }?.let { return it }
                if (isEpisode) return current
                return episodes.firstOrNull()
            }
            return current
        }
}

@HiltViewModel
class MediaDetailsViewModel @Inject constructor(
    private val repository: MediaServerRepository,
    private val activeSessionManager: ActiveSessionManager,
    private val privacyManager: PrivacyManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailsUiState())
    val uiState: StateFlow<DetailsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var seasonJob: Job? = null

    fun load(itemId: String) {
        val session = activeSessionManager.activeSession.value ?: return
        if (session.server.privateMode && !privacyManager.privacyMode.value) {
            _uiState.value = DetailsUiState(error = "Service is locked")
            return
        }
        loadJob?.cancel()
        seasonJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            val client = repository.clientFor(session.server.serviceType)
            val itemResult = client.fetchItemDetails(session, itemId)
            val item = itemResult.getOrNull()
            if (item == null) {
                _uiState.update {
                    it.copy(loading = false, error = itemResult.exceptionOrNull()?.message ?: "Item not found")
                }
                return@launch
            }
            val isSeries = item.itemType.equals("Series", ignoreCase = true)
            val isEpisode = item.itemType.equals("Episode", ignoreCase = true)
            _uiState.update {
                it.copy(
                    item = item,
                    selectedEpisodeId = if (isEpisode) item.id else "",
                    seasons = emptyList(),
                    selectedSeasonId = "",
                    episodes = emptyList(),
                    loading = false
                )
            }

            if (isSeries || isEpisode) {
                loadSeasons(client, item)
            }
        }
    }

    private suspend fun loadSeasons(
        client: MediaServerClient,
        item: MediaItem
    ) {
        val session = activeSessionManager.activeSession.value ?: return
        val seriesId = item.seriesId.ifEmpty { item.id }
        val seasonsResult = client.fetchSeriesSeasons(session, seriesId)
        val seasons = seasonsResult.getOrNull() ?: emptyList()
        if (seasonsResult.isFailure) {
            _uiState.update {
                it.copy(error = seasonsResult.exceptionOrNull()?.message ?: "Failed to load seasons")
            }
            return
        }

        // For an episode, prefer the season that owns it (via ParentId).
        val initialSeason = seasons.firstOrNull { it.id == item.parentId } ?: seasons.firstOrNull()
        val selectedId = initialSeason?.id ?: ""
        _uiState.update {
            it.copy(seasons = seasons, selectedSeasonId = selectedId)
        }
        if (selectedId.isNotEmpty()) {
            loadEpisodes(session, client, seriesId, selectedId, preferredEpisodeId = item.id)
        }
    }

    fun selectSeason(seasonId: String) {
        val session = activeSessionManager.activeSession.value ?: return
        val item = _uiState.value.item ?: return
        if (seasonId == _uiState.value.selectedSeasonId && _uiState.value.episodes.isNotEmpty()) return
        seasonJob?.cancel()
        seasonJob = viewModelScope.launch {
            _uiState.update { it.copy(selectedSeasonId = seasonId) }
            val client = repository.clientFor(session.server.serviceType)
            val seriesId = item.seriesId.ifEmpty { item.id }
            loadEpisodes(session, client, seriesId, seasonId, preferredEpisodeId = "")
        }
    }

    fun selectEpisode(episodeId: String) {
        _uiState.update { it.copy(selectedEpisodeId = episodeId) }
    }

    private suspend fun loadEpisodes(
        session: UserSession,
        client: MediaServerClient,
        seriesId: String,
        seasonId: String,
        preferredEpisodeId: String
    ) {
        _uiState.update { it.copy(episodesLoading = true) }
        val result = client.fetchSeasonEpisodes(session, seriesId, seasonId)
        val episodes = (result.getOrNull() ?: emptyList())
            .sortedWith(compareBy({ it.indexNumber.toIntOrNull() ?: Int.MAX_VALUE }, { it.name }))
        val pickedEpisodeId = pickDefaultEpisodeId(episodes, preferredEpisodeId)
        _uiState.update {
            it.copy(
                episodes = episodes,
                selectedEpisodeId = pickedEpisodeId,
                episodesLoading = false,
                error = result.exceptionOrNull()?.message ?: if (result.isFailure) "Failed to load episodes" else null
            )
        }
    }

    fun retry(itemId: String) = load(itemId)
}

internal fun pickDefaultEpisodeId(episodes: List<MediaItem>, preferredId: String): String {
    if (episodes.isEmpty()) return preferredId
    if (preferredId.isNotBlank() && episodes.any { it.id == preferredId }) return preferredId
    return episodes.firstOrNull { it.playbackPositionTicks > 0L }?.id
        ?: episodes.firstOrNull { !it.played }?.id
        ?: episodes.first().id
}
