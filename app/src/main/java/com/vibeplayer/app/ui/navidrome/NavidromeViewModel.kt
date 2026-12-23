package com.vibeplayer.app.ui.navidrome

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vibeplayer.app.R
import com.vibeplayer.app.data.remote.navidrome.NavidromeApiResult
import com.vibeplayer.app.data.remote.navidrome.NavidromeClient
import com.vibeplayer.app.data.remote.navidrome.NavidromeErrorKind
import com.vibeplayer.app.data.repository.MediaServerRepository
import com.vibeplayer.app.data.repository.NavidromeSessionManager
import com.vibeplayer.app.di.ApplicationScope
import com.vibeplayer.app.domain.navidrome.NavidromeLyrics
import com.vibeplayer.app.model.NavidromeItem
import com.vibeplayer.app.model.NavidromeItemKind
import com.vibeplayer.app.model.NavidromeLyricsState
import com.vibeplayer.app.model.NavidromePlaybackMode
import com.vibeplayer.app.model.NavidromeSection
import com.vibeplayer.app.model.PlaybackSource
import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.player.PlaybackQueueItem
import com.vibeplayer.app.player.PlaybackQueueScope
import com.vibeplayer.app.player.PlayerManager
import com.vibeplayer.app.security.PrivacyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class NavidromeUiState(
    val serverId: String = "",
    val serverName: String = "",
    val section: NavidromeSection = NavidromeSection.NEWEST,
    val parentSection: NavidromeSection = NavidromeSection.NEWEST,
    val query: String = "",
    val detail: NavidromeItem? = null,
    val tiles: List<NavidromeItem> = emptyList(),
    val songs: List<NavidromeItem> = emptyList(),
    val pageNumber: Int = 1,
    val pageVersion: Long = 0L,
    val hasMore: Boolean = false,
    val canGoBackInLibrary: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val needsSignIn: Boolean = false,
    // Independent audio playback queue & live state
    val queue: List<NavidromeItem> = emptyList(),
    val queueIndex: Int = -1,
    val playbackMode: NavidromePlaybackMode = NavidromePlaybackMode.SEQUENTIAL,
    val playbackActive: Boolean = false,
    val playerExpanded: Boolean = false,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1f,
    // Lyrics state for current track
    val lyrics: NavidromeLyrics = NavidromeLyrics.EMPTY,
    val lyricsState: NavidromeLyricsState = NavidromeLyricsState.IDLE,
    // Local cached cover files keyed by coverId (never signed URLs)
    val covers: Map<String, File> = emptyMap()
) {
    val currentTrack: NavidromeItem? get() = queue.getOrNull(queueIndex)
    val isFeaturedHome: Boolean
        get() = section == NavidromeSection.NEWEST && pageNumber == 1 && tiles.isNotEmpty()
    val heroItem: NavidromeItem?
        get() = if (isFeaturedHome) tiles.firstOrNull() else detail
    val gridTiles: List<NavidromeItem>
        get() = if (isFeaturedHome && tiles.size > 1) tiles.drop(1) else tiles
}

private data class NavidromeLocation(
    val section: NavidromeSection = NavidromeSection.NEWEST,
    val query: String = "",
    val item: NavidromeItem? = null,
    val offset: Int = 0
)

@HiltViewModel
class NavidromeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MediaServerRepository,
    private val navidromeClient: NavidromeClient,
    private val navidromeSessions: NavidromeSessionManager,
    private val playerManager: PlayerManager,
    private val privacyManager: PrivacyManager,
    @ApplicationScope private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(NavidromeUiState(volume = playerManager.currentVolume()))
    val uiState: StateFlow<NavidromeUiState> = _uiState.asStateFlow()

    private var server: ServerConfig? = null
    private var password: String = ""
    private var initializedServerId: String? = null
    private var location = NavidromeLocation()
    private val history = ArrayDeque<NavidromeLocation>()
    private var localTiles: List<NavidromeItem> = emptyList()
    private var pageJob: Job? = null
    private var pageRevision = 0L
    private var lyricsJob: Job? = null
    private var lyricsRevision = 0L
    private var lyricsVisible = false
    private var playingSongId: String = ""
    private val inFlightCovers = ConcurrentHashMap.newKeySet<String>()
    private val inFlightStars = ConcurrentHashMap.newKeySet<String>()

    init {
        viewModelScope.launch {
            privacyManager.privacyMode.collect { unlocked ->
                if (!unlocked && server?.privateMode == true) {
                    stopPlayback()
                    _uiState.update { it.copy(error = "Service is locked", tiles = emptyList(), songs = emptyList()) }
                }
            }
        }
        viewModelScope.launch {
            playerManager.state.collect { p ->
                if (_uiState.value.playbackActive && playerManager.queue.owns(this@NavidromeViewModel)) {
                    val trackDurationMs = _uiState.value.currentTrack?.durationSec?.let { it * 1000L } ?: 0L
                    _uiState.update {
                        it.copy(
                            isPlaying = p.isPlaying,
                            buffering = p.buffering,
                            positionMs = p.positionMs,
                            durationMs = if (p.durationMs > 0L) p.durationMs else trackDurationMs,
                            volume = p.volume
                        )
                    }
                }
            }
        }
    }

    fun open(serverId: String) {
        if (initializedServerId == serverId && server != null) return
        viewModelScope.launch {
            val cfg = repository.getServer(serverId)
            if (cfg == null) {
                _uiState.update { it.copy(error = context.getString(R.string.message_error_not_found)) }
                return@launch
            }
            if (cfg.privateMode && !privacyManager.privacyMode.value) {
                _uiState.update { it.copy(error = "Service is locked") }
                return@launch
            }
            val pwd = navidromeSessions.password(serverId)
                ?: withContext(Dispatchers.IO) { repository.savedPassword(cfg) }
                    ?.also { navidromeSessions.putPassword(serverId, it) }
            server = cfg
            initializedServerId = serverId
            _uiState.update { it.copy(serverId = cfg.id, serverName = cfg.name, error = null) }
            if (pwd.isNullOrEmpty()) {
                _uiState.update { it.copy(needsSignIn = true) }
                return@launch
            }
            password = pwd
            browse(NavidromeSection.NEWEST)
        }
    }

    fun signInAndOpen(enteredPassword: String, savePassword: Boolean) {
        val cfg = server ?: return
        if (enteredPassword.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            when (val res = navidromeClient.ping(cfg, enteredPassword)) {
                is NavidromeApiResult.Ok -> {
                    password = enteredPassword
                    navidromeSessions.putPassword(cfg.id, enteredPassword)
                    if (savePassword) {
                        repository.savePassword(cfg, enteredPassword)
                        if (!cfg.autoLogin) repository.updateServer(cfg.copy(autoLogin = true))
                    }
                    _uiState.update { it.copy(needsSignIn = false, busy = false) }
                    browse(NavidromeSection.NEWEST)
                }
                is NavidromeApiResult.Error -> {
                    _uiState.update { it.copy(busy = false, error = errorText(res)) }
                }
            }
        }
    }

    fun browse(section: NavidromeSection) {
        if (!section.isPrimaryNav) return
        loadLocation(NavidromeLocation(section = section), push = false, autoplay = false)
    }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            browse(NavidromeSection.NEWEST)
        } else {
            loadLocation(
                NavidromeLocation(section = NavidromeSection.SEARCH, query = trimmed),
                push = location.section != NavidromeSection.SEARCH,
                autoplay = false
            )
        }
    }

    fun openTile(item: NavidromeItem, autoplay: Boolean = false) {
        val targetSection = when (item.kind) {
            NavidromeItemKind.ALBUM -> NavidromeSection.ALBUM
            NavidromeItemKind.ARTIST -> NavidromeSection.ARTIST
            NavidromeItemKind.PLAYLIST -> NavidromeSection.PLAYLIST
            NavidromeItemKind.SONG -> return
        }
        loadLocation(
            NavidromeLocation(section = targetSection, item = item),
            push = true,
            autoplay = autoplay
        )
    }

    fun refresh() {
        loadLocation(location, push = false, autoplay = false)
    }

    fun changePage(step: Int) {
        if (step != -1 && step != 1) return
        if (step == 1 && !_uiState.value.hasMore) return
        val nextOffset = location.offset + step * PAGE_SIZE
        if (nextOffset < 0) return
        val nextLoc = location.copy(offset = nextOffset)
        if (localTiles.isEmpty()) {
            loadLocation(nextLoc, push = false, autoplay = false)
            return
        }
        location = nextLoc
        val slice = localTiles.drop(nextOffset).take(PAGE_SIZE)
        _uiState.update {
            it.copy(
                tiles = slice,
                pageNumber = nextOffset / PAGE_SIZE + 1,
                pageVersion = it.pageVersion + 1,
                hasMore = nextOffset + PAGE_SIZE < localTiles.size
            )
        }
        prefetchCovers(slice.map { it.coverId })
    }

    /** Pops internal library stack or cancels an in-flight load; returns false at library root. */
    fun navigateBackInLibrary(): Boolean {
        if (_uiState.value.playerExpanded) {
            _uiState.update { it.copy(playerExpanded = false) }
            return true
        }
        if (_uiState.value.busy) {
            pageJob?.cancel()
            pageRevision++
            _uiState.update { it.copy(busy = false) }
            if (_uiState.value.tiles.isNotEmpty() || _uiState.value.songs.isNotEmpty() || _uiState.value.detail != null) {
                return true
            }
        }
        val previous = history.removeLastOrNull() ?: return false
        loadLocation(previous, push = false, autoplay = false)
        return true
    }

    fun playFromCurrentSongs(startIndex: Int, shuffle: Boolean = false) {
        val songs = _uiState.value.songs
        if (songs.isEmpty() || startIndex !in songs.indices) return
        val queue = if (shuffle) songs.shuffled() else songs
        val index = if (shuffle) 0 else startIndex
        _uiState.update {
            it.copy(
                queue = queue,
                queueIndex = index,
                playbackMode = if (shuffle) NavidromePlaybackMode.SHUFFLE else it.playbackMode,
                playerExpanded = true
            )
        }
        startQueueTrack(index)
    }

    fun selectQueueTrack(index: Int) {
        if (index !in _uiState.value.queue.indices) return
        _uiState.update { it.copy(queueIndex = index) }
        startQueueTrack(index)
    }

    fun playNext() {
        val state = _uiState.value
        val size = state.queue.size
        if (size == 0) return
        val next = when (state.playbackMode) {
            NavidromePlaybackMode.REPEAT_ONE -> state.queueIndex.coerceIn(0, size - 1)
            NavidromePlaybackMode.SHUFFLE -> if (size == 1) 0 else {
                var candidate = (0 until size).random()
                if (candidate == state.queueIndex) candidate = (state.queueIndex + 1) % size
                candidate
            }
            NavidromePlaybackMode.REPEAT_ALL -> (state.queueIndex + 1) % size
            NavidromePlaybackMode.SEQUENTIAL -> {
                val n = state.queueIndex + 1
                if (n < size) n else return
            }
        }
        selectQueueTrack(next)
    }

    fun playPrevious() {
        val state = _uiState.value
        val size = state.queue.size
        if (size == 0) return
        if (state.positionMs > 4_000L) {
            seekTo(0L)
            return
        }
        val prev = when {
            state.queueIndex > 0 -> state.queueIndex - 1
            state.playbackMode == NavidromePlaybackMode.REPEAT_ALL -> size - 1
            else -> 0
        }
        selectQueueTrack(prev)
    }

    fun setPlaybackMode(mode: NavidromePlaybackMode) {
        _uiState.update { it.copy(playbackMode = mode) }
    }

    fun cyclePlaybackMode() {
        val modes = NavidromePlaybackMode.entries
        val next = modes[(modes.indexOf(_uiState.value.playbackMode) + 1) % modes.size]
        setPlaybackMode(next)
    }

    fun togglePlayPause() = playerManager.togglePlayPause()

    fun seekTo(positionMs: Long) = playerManager.seekTo(positionMs.coerceAtLeast(0L))

    fun setVolume(fraction: Float) = playerManager.setVolume(fraction)

    fun currentVolume(): Float = playerManager.currentVolume()

    fun setPlayerExpanded(expanded: Boolean) {
        _uiState.update { it.copy(playerExpanded = expanded) }
    }

    fun stopPlayback() {
        if (playerManager.queue.owns(this)) {
            playerManager.stop()
        }
        lyricsJob?.cancel()
        lyricsRevision++
        playingSongId = ""
        _uiState.update {
            it.copy(
                playbackActive = false,
                playerExpanded = false,
                isPlaying = false,
                buffering = false,
                positionMs = 0L,
                durationMs = 0L,
                queue = emptyList(),
                queueIndex = -1,
                lyrics = NavidromeLyrics.EMPTY,
                lyricsState = NavidromeLyricsState.IDLE
            )
        }
    }

    fun toggleFavorite(song: NavidromeItem) {
        val cfg = server ?: return
        if (password.isEmpty() || song.id.isBlank() || !inFlightStars.add(song.id)) return
        val wasStarred = song.starred
        viewModelScope.launch {
            try {
                val res = navidromeClient.request(
                    server = cfg,
                    password = password,
                    endpoint = if (wasStarred) "unstar" else "star",
                    params = listOf("id" to song.id)
                )
                if (res is NavidromeApiResult.Ok) {
                    val newStarred = !wasStarred
                    _uiState.update { state ->
                        val updatedSongs = state.songs.mapNotNull { row ->
                            if (row.id != song.id) row
                            else if (wasStarred && state.section == NavidromeSection.FAVORITES) null
                            else row.copy(starred = newStarred)
                        }
                        val updatedQueue = state.queue.map { row ->
                            if (row.id == song.id) row.copy(starred = newStarred) else row
                        }
                        state.copy(songs = updatedSongs, queue = updatedQueue)
                    }
                } else if (res is NavidromeApiResult.Error) {
                    _uiState.update { it.copy(error = errorText(res)) }
                }
            } finally {
                inFlightStars.remove(song.id)
            }
        }
    }

    fun setLyricsVisible(visible: Boolean) {
        lyricsVisible = visible
        if (visible && _uiState.value.lyricsState == NavidromeLyricsState.IDLE && playingSongId.isNotBlank()) {
            loadLyrics()
        }
    }

    fun retryLyrics() {
        if (playingSongId.isNotBlank()) {
            _uiState.update { it.copy(lyricsState = NavidromeLyricsState.IDLE) }
            loadLyrics()
        }
    }

    fun seekToLyric(index: Int) {
        val targetMs = _uiState.value.lyrics.timeMsAt(index)
        if (targetMs >= 0L) {
            playerManager.seekTo(targetMs)
        }
    }

    fun requestCover(coverId: String) {
        val cfg = server ?: return
        if (coverId.isBlank() || password.isEmpty()) return
        if (_uiState.value.covers.containsKey(coverId)) return
        if (!inFlightCovers.add(coverId)) return
        viewModelScope.launch {
            try {
                val file = navidromeClient.fetchCoverFile(cfg, password, coverId)
                if (file != null) {
                    _uiState.update { state ->
                        state.copy(covers = state.covers + (coverId to file))
                    }
                }
            } finally {
                inFlightCovers.remove(coverId)
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun startQueueTrack(index: Int) {
        val cfg = server ?: return
        val queue = _uiState.value.queue
        val track = queue.getOrNull(index) ?: return
        val streamUrl = navidromeClient.streamUrl(cfg, password, track.id) ?: return

        val queueItems = queue.map { PlaybackQueueItem(it.id, it.name, it.artist.ifBlank { it.album }) }
        playerManager.queue.attach(
            owner = this,
            scope = PlaybackQueueScope(PlaybackSource.NAVIDROME, cfg.id),
            initial = queueItems[index],
            onSelect = { selected ->
                val idx = _uiState.value.queue.indexOfFirst { it.id == selected.id }
                if (idx >= 0) selectQueueTrack(idx)
            },
            onCompleted = { handleTrackCompleted() },
            onClosed = {
                _uiState.update { it.copy(playbackActive = false, playerExpanded = false, isPlaying = false) }
            }
        )
        playerManager.queue.update(this, queueItems)

        val subtitle = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
        _uiState.update {
            it.copy(
                playbackActive = true,
                buffering = true,
                positionMs = 0L,
                durationMs = track.durationSec * 1000L
            )
        }
        if (track.coverId.isNotBlank()) requestCover(track.coverId)
        updatePlayingSongForLyrics(track.id)

        playerManager.play(
            url = streamUrl,
            title = track.name,
            subtitle = subtitle.ifBlank { cfg.name },
            trustSelfSignedCertificate = cfg.trustSelfSignedCertificate,
            privatePlayback = cfg.privateMode,
            allowInsecureHttp = cfg.allowInsecureHttp,
            audioOnly = true
        )
    }

    private fun handleTrackCompleted() {
        val state = _uiState.value
        val size = state.queue.size
        if (size == 0) return
        when (state.playbackMode) {
            NavidromePlaybackMode.REPEAT_ONE -> startQueueTrack(state.queueIndex.coerceIn(0, size - 1))
            NavidromePlaybackMode.REPEAT_ALL -> selectQueueTrack((state.queueIndex + 1) % size)
            NavidromePlaybackMode.SHUFFLE -> playNext()
            NavidromePlaybackMode.SEQUENTIAL -> {
                if (state.queueIndex + 1 < size) selectQueueTrack(state.queueIndex + 1)
                else _uiState.update { it.copy(isPlaying = false) }
            }
        }
    }

    private fun updatePlayingSongForLyrics(songId: String) {
        if (playingSongId == songId) return
        lyricsJob?.cancel()
        lyricsRevision++
        playingSongId = songId
        _uiState.update {
            it.copy(lyrics = NavidromeLyrics.EMPTY, lyricsState = NavidromeLyricsState.IDLE)
        }
        if (lyricsVisible && songId.isNotBlank()) {
            loadLyrics()
        }
    }

    private fun loadLyrics() {
        val cfg = server ?: return
        val songId = playingSongId
        if (songId.isBlank() || password.isEmpty()) return
        val current = _uiState.value.lyricsState
        if (current != NavidromeLyricsState.IDLE && current != NavidromeLyricsState.ERROR) return

        lyricsJob?.cancel()
        val rev = ++lyricsRevision
        _uiState.update { it.copy(lyricsState = NavidromeLyricsState.LOADING) }
        lyricsJob = viewModelScope.launch {
            val result = navidromeClient.request(
                server = cfg,
                password = password,
                endpoint = "getLyricsBySongId",
                params = listOf("id" to songId, "enhanced" to "true")
            )
            if (rev != lyricsRevision) return@launch
            when (result) {
                is NavidromeApiResult.Error -> {
                    _uiState.update { it.copy(lyricsState = NavidromeLyricsState.ERROR) }
                }
                is NavidromeApiResult.Ok -> {
                    val parsed = withContext(Dispatchers.Default) {
                        NavidromeLyrics.fromResponse(result.response)
                    }
                    if (rev != lyricsRevision) return@launch
                    val nextState = when {
                        parsed.timed -> NavidromeLyricsState.TIMED
                        parsed.isEmpty -> NavidromeLyricsState.EMPTY
                        else -> NavidromeLyricsState.PLAIN
                    }
                    _uiState.update { it.copy(lyrics = parsed, lyricsState = nextState) }
                }
            }
        }
    }

    private fun loadLocation(target: NavidromeLocation, push: Boolean, autoplay: Boolean) {
        val cfg = server ?: return
        if (password.isEmpty()) {
            _uiState.update { it.copy(needsSignIn = true) }
            return
        }
        pageJob?.cancel()
        val rev = ++pageRevision
        _uiState.update { it.copy(busy = true, error = null) }

        val sizeParam = (PAGE_SIZE + 1).toString()
        val offsetParam = target.offset.toString()
        val (endpoint, params) = when (target.section) {
            NavidromeSection.SEARCH -> "search3" to listOf(
                "query" to target.query,
                "albumCount" to sizeParam,
                "songCount" to sizeParam,
                "artistCount" to sizeParam,
                "albumOffset" to offsetParam,
                "songOffset" to offsetParam,
                "artistOffset" to offsetParam
            )
            NavidromeSection.ARTISTS -> "getArtists" to emptyList()
            NavidromeSection.PLAYLISTS -> "getPlaylists" to emptyList()
            NavidromeSection.FAVORITES -> "getStarred2" to emptyList()
            NavidromeSection.ALBUM -> "getAlbum" to listOf("id" to target.item?.id.orEmpty())
            NavidromeSection.ARTIST -> "getArtist" to listOf("id" to target.item?.id.orEmpty())
            NavidromeSection.PLAYLIST -> "getPlaylist" to listOf("id" to target.item?.id.orEmpty())
            NavidromeSection.NEWEST, NavidromeSection.FREQUENT, NavidromeSection.ALBUMS -> {
                val type = if (target.section == NavidromeSection.ALBUMS) "alphabeticalByName" else target.section.key
                "getAlbumList2" to listOf("type" to type, "size" to sizeParam, "offset" to offsetParam)
            }
        }

        pageJob = viewModelScope.launch {
            val result = navidromeClient.request(cfg, password, endpoint, params)
            if (rev != pageRevision) return@launch
            when (result) {
                is NavidromeApiResult.Error -> {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            error = errorText(result),
                            needsSignIn = result.kind == NavidromeErrorKind.AUTH
                        )
                    }
                }
                is NavidromeApiResult.Ok -> {
                    val parsed = withContext(Dispatchers.Default) {
                        parsePage(target, result.response)
                    }
                    if (rev != pageRevision) return@launch
                    if (parsed == null) {
                        _uiState.update { it.copy(busy = false, error = context.getString(R.string.music_invalid_response)) }
                        return@launch
                    }
                    if (push) history.addLast(location)
                    if (!push && target.item == null && target.section != NavidromeSection.SEARCH) {
                        history.clear()
                    }
                    location = parsed.normalizedLocation
                    localTiles = parsed.localTilesBuffer
                    val parent = history.firstOrNull()?.section ?: target.section
                    _uiState.update {
                        it.copy(
                            section = target.section,
                            parentSection = parent,
                            query = target.query,
                            detail = parsed.detail,
                            tiles = parsed.tiles,
                            songs = parsed.songs,
                            pageNumber = parsed.normalizedLocation.offset / PAGE_SIZE + 1,
                            pageVersion = it.pageVersion + 1,
                            hasMore = parsed.hasMore,
                            canGoBackInLibrary = history.isNotEmpty(),
                            busy = false,
                            error = null
                        )
                    }
                    val coversToWarm = buildList {
                        parsed.detail?.coverId?.takeIf(String::isNotBlank)?.let(::add)
                        parsed.tiles.take(18).mapNotNull { it.coverId.takeIf(String::isNotBlank) }.forEach(::add)
                        parsed.songs.take(12).mapNotNull { it.coverId.takeIf(String::isNotBlank) }.forEach(::add)
                    }
                    prefetchCovers(coversToWarm)
                    if (autoplay && parsed.songs.isNotEmpty()) {
                        playFromCurrentSongs(0, shuffle = false)
                    }
                }
            }
        }
    }

    private fun prefetchCovers(coverIds: List<String>) {
        coverIds.distinct().forEach(::requestCover)
    }

    private fun errorText(err: NavidromeApiResult.Error): String = when (err.kind) {
        NavidromeErrorKind.AUTH -> context.getString(R.string.music_auth_failed)
        NavidromeErrorKind.NETWORK -> context.getString(R.string.music_network_failed)
        NavidromeErrorKind.INVALID -> err.message.ifBlank { context.getString(R.string.music_invalid_response) }
    }

    override fun onCleared() {
        pageJob?.cancel()
        lyricsJob?.cancel()
        if (playerManager.queue.owns(this)) {
            playerManager.stop()
        }
        appScope.launch { navidromeClient.clearCoverCache() }
        super.onCleared()
    }

    private data class ParsedPage(
        val normalizedLocation: NavidromeLocation,
        val detail: NavidromeItem?,
        val tiles: List<NavidromeItem>,
        val songs: List<NavidromeItem>,
        val hasMore: Boolean,
        val localTilesBuffer: List<NavidromeItem>
    )

    private fun parsePage(target: NavidromeLocation, root: JsonObject): ParsedPage? {
        var detail: NavidromeItem? = null
        val tiles = mutableListOf<NavidromeItem>()
        val songs = mutableListOf<NavidromeItem>()
        var hasMore = false

        when (target.section) {
            NavidromeSection.ARTISTS -> {
                val indices = root["artists"]?.jsonObject?.get("index") as? JsonArray ?: JsonArray(emptyList())
                for (groupElem in indices) {
                    val arr = groupElem.jsonObject["artist"] as? JsonArray ?: continue
                    appendItems(tiles, arr, NavidromeItemKind.ARTIST)
                }
            }
            NavidromeSection.PLAYLISTS -> {
                val arr = root["playlists"]?.jsonObject?.get("playlist") as? JsonArray ?: JsonArray(emptyList())
                appendItems(tiles, arr, NavidromeItemKind.PLAYLIST)
            }
            NavidromeSection.FAVORITES, NavidromeSection.SEARCH -> {
                val containerKey = if (target.section == NavidromeSection.FAVORITES) "starred2" else "searchResult3"
                val group = root[containerKey] as? JsonObject ?: JsonObject(emptyMap())
                val paged = target.section == NavidromeSection.SEARCH
                for (kind in listOf(NavidromeItemKind.ALBUM, NavidromeItemKind.ARTIST, NavidromeItemKind.SONG)) {
                    val arr = group[kind.key] as? JsonArray ?: continue
                    if (paged && arr.size > PAGE_SIZE) hasMore = true
                    appendItems(
                        out = if (kind == NavidromeItemKind.SONG) songs else tiles,
                        array = arr,
                        kind = kind,
                        limit = if (paged) PAGE_SIZE else Int.MAX_VALUE
                    )
                }
            }
            NavidromeSection.ALBUM, NavidromeSection.ARTIST, NavidromeSection.PLAYLIST -> {
                val expectedId = target.item?.id.orEmpty()
                val doc = root[target.section.key] as? JsonObject ?: return null
                if (doc["id"]?.jsonPrimitive?.contentOrNull != expectedId) return null
                val kind = NavidromeItemKind.fromKey(target.section.key)
                var parsedDetail = parseItem(doc, kind)
                if (parsedDetail.coverId.isBlank() && !target.item?.coverId.isNullOrBlank()) {
                    parsedDetail = parsedDetail.copy(coverId = target.item!!.coverId)
                }
                detail = parsedDetail
                if (target.section == NavidromeSection.ARTIST) {
                    val arr = doc["album"] as? JsonArray ?: JsonArray(emptyList())
                    appendItems(tiles, arr, NavidromeItemKind.ALBUM)
                } else {
                    val songKey = if (target.section == NavidromeSection.ALBUM) "song" else "entry"
                    val arr = doc[songKey] as? JsonArray ?: JsonArray(emptyList())
                    appendItems(songs, arr, NavidromeItemKind.SONG)
                    for (i in songs.indices) {
                        var s = songs[i]
                        if (s.coverId.isBlank()) s = s.copy(coverId = parsedDetail.coverId)
                        if (target.section == NavidromeSection.ALBUM) {
                            if (s.album.isBlank()) s = s.copy(album = parsedDetail.name)
                            if (s.artist.isBlank()) s = s.copy(artist = parsedDetail.artist)
                            if (s.genre.isBlank()) s = s.copy(genre = parsedDetail.genre)
                            if (s.year == 0) s = s.copy(year = parsedDetail.year)
                        }
                        songs[i] = s
                    }
                }
            }
            NavidromeSection.NEWEST, NavidromeSection.FREQUENT, NavidromeSection.ALBUMS -> {
                val arr = root["albumList2"]?.jsonObject?.get("album") as? JsonArray ?: JsonArray(emptyList())
                hasMore = arr.size > PAGE_SIZE
                appendItems(tiles, arr, NavidromeItemKind.ALBUM, PAGE_SIZE)
            }
        }

        // Local paging for non-paginated Subsonic endpoints (mirrors QT NavidromeViewModel).
        var normalizedLoc = target
        var buffer: List<NavidromeItem> = emptyList()
        var visibleTiles: List<NavidromeItem> = tiles
        if (target.section == NavidromeSection.ARTISTS ||
            target.section == NavidromeSection.ARTIST ||
            target.section == NavidromeSection.PLAYLISTS ||
            target.section == NavidromeSection.FAVORITES
        ) {
            val safeOffset = if (target.offset >= tiles.size) 0 else target.offset
            normalizedLoc = target.copy(offset = safeOffset)
            if (tiles.size > PAGE_SIZE) {
                buffer = tiles.toList()
                visibleTiles = buffer.drop(safeOffset).take(PAGE_SIZE)
                hasMore = safeOffset + PAGE_SIZE < buffer.size
            }
        }

        return ParsedPage(
            normalizedLocation = normalizedLoc,
            detail = detail,
            tiles = visibleTiles,
            songs = songs,
            hasMore = hasMore,
            localTilesBuffer = buffer
        )
    }

    private fun appendItems(
        out: MutableList<NavidromeItem>,
        array: JsonArray,
        kind: NavidromeItemKind,
        limit: Int = Int.MAX_VALUE
    ) {
        var remaining = limit
        for (elem in array) {
            if (remaining <= 0) break
            val obj = elem as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (id.isEmpty()) continue
            out.add(parseItem(obj, kind))
            remaining--
        }
    }

    private fun parseItem(obj: JsonObject, kind: NavidromeItemKind): NavidromeItem = NavidromeItem(
        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        kind = kind,
        name = obj[if (kind == NavidromeItemKind.SONG) "title" else "name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        album = obj["album"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        coverId = obj["coverArt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        durationSec = obj["duration"]?.jsonPrimitive?.intOrNull ?: 0,
        genre = obj["genre"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        year = obj["year"]?.jsonPrimitive?.intOrNull ?: 0,
        count = obj[if (kind == NavidromeItemKind.ARTIST) "albumCount" else "songCount"]?.jsonPrimitive?.intOrNull ?: 0,
        starred = !obj["starred"]?.jsonPrimitive?.contentOrNull.isNullOrEmpty()
    )

    companion object {
        private const val PAGE_SIZE = 36
    }
}
