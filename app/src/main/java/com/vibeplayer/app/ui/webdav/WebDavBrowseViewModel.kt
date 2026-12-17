package com.vibeplayer.app.ui.webdav

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.vibeplayer.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vibeplayer.app.data.repository.MediaServerRepository
import com.vibeplayer.app.data.repository.TransferRepository
import com.vibeplayer.app.data.repository.WebDavRepository
import com.vibeplayer.app.data.local.datastore.SettingsDataStore
import com.vibeplayer.app.domain.browse.sortWebDavItems
import com.vibeplayer.app.model.BrowseSortOrder
import com.vibeplayer.app.model.BrowseSource
import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.model.MessageTone
import com.vibeplayer.app.security.PrivacyManager
import com.vibeplayer.app.model.WebDavItem
import com.vibeplayer.app.model.PlaybackSource
import com.vibeplayer.app.player.PlaybackQueue
import com.vibeplayer.app.player.PlaybackQueueItem
import com.vibeplayer.app.player.PlaybackQueueScope
import com.vibeplayer.app.player.hls.EncryptedHlsManager
import com.vibeplayer.app.player.hls.EncryptedHlsMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext

data class WebDavUiState(
    val server: ServerConfig? = null,
    val path: String = "",
    val items: List<WebDavItem> = emptyList(),
    val sortOrder: BrowseSortOrder = BrowseSortOrder.NAME_ASC,
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val messageTone: MessageTone = MessageTone.INFO,
    val needPassword: Boolean = false,
    /**
     * Directories visited on the way to [path]. Browsing is a stack, so the
     * system back button returns to the folder the user actually came from
     * instead of leaving the service or jumping to its root.
     */
    val backStack: List<String> = emptyList()
) {
    val currentDirectoryName: String
        get() = path.split("/").filter { it.isNotBlank() }.lastOrNull() ?: server?.name ?: "/"

    /** True while a back press should step into the previous folder. */
    val canNavigateBack: Boolean
        get() = backStack.isNotEmpty() || path.isNotEmpty()
}

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class WebDavBrowseViewModel @Inject constructor(
    private val repository: MediaServerRepository,
    private val webDavRepository: WebDavRepository,
    private val transferRepository: TransferRepository,
    private val encryptedHlsManager: EncryptedHlsManager,
    @ApplicationContext private val appContext: Context,
    private val privacyManager: PrivacyManager,
    private val playbackQueue: PlaybackQueue,
    private val settings: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(WebDavUiState())
    private val previews = MutableStateFlow<Map<String, EncryptedHlsMetadata>>(emptyMap())
    private var visiblePaths: List<String> = emptyList()

    fun setVisiblePaths(paths: List<String>) { visiblePaths = paths }

    val uiState: StateFlow<WebDavUiState> = combine(_uiState, settings.browseSortOrder(BrowseSource.WEBDAV)) { state, order ->
        state to order
    }.mapLatest { (state, order) ->
        if (state.items.isEmpty()) state.copy(sortOrder = order)
        else withContext(Dispatchers.Default) { state.copy(items = sortWebDavItems(state.items, order), sortOrder = order) }
    }.combine(previews) { state, metadata ->
        if (metadata.isEmpty()) state else withContext(Dispatchers.Default) {
            state.copy(items = state.items.map { item ->
                val result = metadata[item.path]
                if (result == null || !item.isEncryptedHls) item else item.copy(
                    identifierPreview = result.identifierPreview,
                    sourceFileName = result.sourceFileName,
                    metadataLoading = false,
                    metadataUnavailable = !result.available
                )
            })
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WebDavUiState())

    fun setSortOrder(order: BrowseSortOrder) {
        viewModelScope.launch {
            val error = appContext.getString(R.string.browse_sort_save_failed)
            try {
                settings.setBrowseSortOrder(BrowseSource.WEBDAV, order)
                _uiState.update { if (it.error == error) it.copy(error = null) else it }
            } catch (_: java.io.IOException) { _uiState.update { it.copy(error = error) } }
        }
    }

    fun preparePlayback(item: WebDavItem) {
        val state = uiState.value
        val server = state.server ?: return
        metadataJob?.cancel()
        val videos = state.items.filter { !it.isDirectory && it.isVideo }
        playbackQueue.stage(PlaybackQueueScope(PlaybackSource.WEBDAV, server.id),
            videos.map { PlaybackQueueItem(it.path, it.sourceFileName ?: it.name, server.name) }, item.path)
    }
    private var browseJob: Job? = null
    private var metadataJob: Job? = null
    private var browseRequestId = 0L
    private var loadedServerId: String? = null

    private val metadataCache = WebDavPreviewCache()

    fun load(serverId: String) {
        if (loadedServerId == serverId) {
            // Compose re-enters this screen when the player is popped. Reloading
            // the root here used to discard the folder the user was browsing, so
            // only the current directory is refreshed.
            retryCurrent()
            return
        }
        loadedServerId = serverId
        viewModelScope.launch {
            val server = repository.getServer(serverId) ?: run {
                loadedServerId = null
                return@launch
            }
            if (server.privateMode && !privacyManager.privacyMode.value) {
                _uiState.value = WebDavUiState()
                loadedServerId = null
                return@launch
            }
            val needPassword = !webDavRepository.hasPassword(server)
            _uiState.update { it.copy(server = server, needPassword = needPassword) }
            if (!needPassword) browse(server, "", emptyList())
        }
        viewModelScope.launch {
            privacyManager.privacyMode.collect { unlocked ->
                if (!unlocked && _uiState.value.server?.privateMode == true) {
                    browseJob?.cancel()
                    metadataJob?.cancel()
                    metadataCache.clear()
                    previews.value = emptyMap()
                    _uiState.value = WebDavUiState()
                    loadedServerId = null
                }
            }
        }
    }

    fun savePassword(password: String) {
        val server = _uiState.value.server ?: return
        webDavRepository.saveCredentials(server, password)
        _uiState.update {
            it.copy(
                needPassword = false,
                message = appContext.getString(R.string.webdav_password_saved),
                messageTone = MessageTone.SUCCESS
            )
        }
        browse(server, "", emptyList())
    }

    /** Enters [path], remembering where the user came from. */
    fun navigateTo(path: String) {
        val state = _uiState.value
        val server = state.server ?: return
        if (path == state.path) return
        browse(server, path, state.backStack + state.path)
    }

    /**
     * Steps to the previously visited folder. Returns false when the user is
     * already at the service root so the caller can leave the screen instead.
     */
    fun navigateBack(): Boolean {
        val state = _uiState.value
        val server = state.server ?: return false
        if (state.backStack.isNotEmpty()) {
            browse(server, state.backStack.last(), state.backStack.dropLast(1))
            return true
        }
        val parent = parentPath(state.path) ?: return false
        browse(server, parent, emptyList())
        return true
    }

    /** Toolbar up affordance: same stack semantics, but never leaves the screen. */
    fun goUp() {
        val state = _uiState.value
        if (state.backStack.isNotEmpty()) {
            navigateBack()
            return
        }
        val server = state.server ?: return
        val parent = parentPath(state.path) ?: return
        browse(server, parent, emptyList())
    }

    /** Retries the current directory without changing the navigation stack. */
    fun retryCurrent() {
        val state = _uiState.value
        val server = state.server ?: return
        if (state.needPassword) return
        browse(server, state.path, state.backStack)
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun browse(server: ServerConfig, path: String, backStack: List<String>) {
        browseJob?.cancel()
        metadataJob?.cancel()
        metadataJob = null
        previews.value = emptyMap()
        val requestId = ++browseRequestId
        browseJob = viewModelScope.launch {
            // Clear stale rows immediately. Keeping the previous directory on
            // screen made a failed child PROPFIND look like a frozen navigation.
            _uiState.update {
                it.copy(path = path, items = emptyList(), loading = true, error = null, backStack = backStack)
            }
            webDavRepository.list(server, path).fold(
                onSuccess = { items ->
                    if (requestId == browseRequestId) {
                        // Show encrypted-HLS rows immediately. Their identifier
                        // and authenticated source name resolve in the
                        // background, so the UI can render an explicit loading
                        // placeholder instead of leaving those fields blank.
                        val visibleItems = items.map { item ->
                            if (item.isEncryptedHls) item.copy(metadataLoading = true) else item
                        }
                        _uiState.update { state ->
                            if (state.path != path || state.server?.id != server.id) {
                                state
                            } else {
                                state.copy(items = visibleItems, loading = false)
                            }
                        }
                        resolveEncryptedMetadata(server, visibleItems, requestId)
                    }
                },
                onFailure = { e ->
                    if (requestId == browseRequestId) {
                        _uiState.update {
                            it.copy(
                                loading = false,
                                error = e.message ?: appContext.getString(R.string.message_error_generic)
                            )
                        }
                    }
                }
            )
        }
    }

    /** Four workers share the pending paths. Priority changes never restart active reads. */
    private fun resolveEncryptedMetadata(server: ServerConfig, items: List<WebDavItem>, requestId: Long) {
        if (items.none { it.isEncryptedHls }) return
        metadataJob = viewModelScope.launch {
            encryptedHlsManager.storeRevision.collectLatest { revision ->
                previews.value = emptyMap()
                val pending = items.filter { it.isEncryptedHls }.associateByTo(linkedMapOf()) { it.path }
                val results = mutableMapOf<String, EncryptedHlsMetadata>()
                // Let Compose report the first visible keys before starting background rows.
                delay(32)
                coroutineScope {
                    var publish: Job? = null
                    repeat(METADATA_PARALLEL_READS) {
                        launch {
                            while (isActive && pending.isNotEmpty() && requestId == browseRequestId) {
                                val item = visiblePaths.firstNotNullOfOrNull { pending.remove(it) }
                                    ?: pending.remove(pending.keys.first())!!
                                val metadata = metadataCache.get(server, item, revision)
                                    ?: encryptedHlsManager.resolveWebDavMetadata(server, item.path, item.size,
                                        item.etag, item.modifiedAt)
                                        .getOrNull()?.also { metadataCache.put(server, item, revision, it) }
                                if (!isActive || requestId != browseRequestId) break
                                results[item.path] = metadata ?: EncryptedHlsMetadata(null, null)
                                if (publish?.isActive != true) publish = launch {
                                    delay(48)
                                    if (requestId == browseRequestId) previews.value = results.toMap()
                                }
                                yield()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Enqueues a download of [item] into the user-chosen SAF directory tree.
     * Failures are surfaced via [WebDavUiState.error].
     */
    fun download(item: WebDavItem, destTreeUri: String) {
        val server = _uiState.value.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(error = null) }
            runCatching { transferRepository.downloadToTree(server, item, destTreeUri) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            message = appContext.getString(R.string.webdav_download_queued),
                            messageTone = MessageTone.SUCCESS
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(error = e.message ?: appContext.getString(R.string.message_error_generic))
                    }
                }
        }
    }

    /** Creates a new folder named [name] inside the current directory. */
    fun createDirectory(name: String) {
        val server = _uiState.value.server ?: return
        val clean = name.trim().trimStart('/')
        if (clean.isEmpty()) {
            _uiState.update { it.copy(error = "Folder name is empty") }
            return
        }
        val base = _uiState.value.path
        val target = if (base.isEmpty()) clean else "$base/$clean"
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            webDavRepository.createDirectory(server, target).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            message = appContext.getString(R.string.webdav_folder_created),
                            messageTone = MessageTone.SUCCESS
                        )
                    }
                    browse(server, base, _uiState.value.backStack)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = e.message ?: appContext.getString(R.string.message_error_generic)
                        )
                    }
                }
            )
        }
    }

    /** Uploads the file picked via SAF ([uri]) into the current directory. */
    fun upload(uri: Uri) {
        val server = _uiState.value.server ?: return
        val name = displayNameOf(uri)
        if (name.isBlank()) {
            _uiState.update { it.copy(error = "Invalid file name") }
            return
        }
        val base = _uiState.value.path
        val target = if (base.isEmpty()) name else "$base/$name"
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Failed to read file")
                    if (bytes.isEmpty()) throw IllegalStateException("File is empty")
                    webDavRepository.upload(server, target, bytes)
                }
            }
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            message = appContext.getString(R.string.webdav_upload_complete),
                            messageTone = MessageTone.SUCCESS
                        )
                    }
                    browse(server, base, _uiState.value.backStack)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = e.message ?: appContext.getString(R.string.message_error_generic)
                        )
                    }
                }
            )
        }
    }

    private fun displayNameOf(uri: Uri): String {
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx)
                    }
                }
        }
        return uri.lastPathSegment ?: ""
    }

    /** Parent directory of [path], or null when already at the service root. */
    private fun parentPath(path: String): String? {
        if (path.isEmpty()) return null
        val trimmed = path.trimEnd('/')
        val separator = trimmed.lastIndexOf('/')
        return if (separator < 0) "" else trimmed.substring(0, separator)
    }

    private companion object {
        /** Bounded concurrent metadata reads per directory listing. */
        const val METADATA_PARALLEL_READS = 4
    }
}
