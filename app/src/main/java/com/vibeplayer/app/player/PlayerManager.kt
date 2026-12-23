package com.vibeplayer.app.player

import android.content.Context
import android.net.Uri
import android.hardware.display.DisplayManager
import android.view.Display
import android.util.Log
import androidx.annotation.MainThread
import android.view.SurfaceHolder
import com.vibeplayer.app.data.local.datastore.SettingsDataStore
import com.vibeplayer.app.data.remote.SubtitleConfiguration
import com.vibeplayer.app.domain.subtitle.*
import com.vibeplayer.app.di.OkHttpClientFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.misc.IMediaFormat
import tv.danmaku.ijk.media.player.misc.ITrackInfo

data class SubtitleTrack(val key: String, val label: String, val language: String?, val selected: Boolean, val selectionFlags: Int)
data class AudioTrack(val key: String, val label: String, val language: String?, val selected: Boolean)

data class PlayerState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPrepared: Boolean = false,
    val buffering: Boolean = false,
    /** Hide stale native output while an encrypted seek is preparing its target. */
    val videoOutputBlocked: Boolean = false,
    val title: String? = null,
    val subtitle: String? = null,
    val subtitleText: String? = null,
    val subtitleDelayMs: Long = 0L,
    val bitmapSubtitleFrame: BitmapSubtitleFrame? = null,
    val error: String? = null,
    val playbackSpeed: Float = 1f,
    val speedAdjustment: PlaybackSpeedAdjustment? = null,
    val volume: Float = 1f,
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val selectedSubtitleKey: String? = null,
    val audioTracks: List<AudioTrack> = emptyList(),
    val selectedAudioTrackKey: String? = null,
    val audioDecode: AudioDecodeInfo? = null,
    val mediaInfo: PlaybackMediaInfo = PlaybackMediaInfo(),
    val videoDecodeMode: VideoDecodeMode? = null,
    val surfaceGeneration: Long = 0L,
    val privatePlayback: Boolean = false
)

private data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

private data class PlaybackRequest(
    val url: String,
    val title: String?,
    val subtitle: String?,
    val headers: Map<String, String>,
    val trustSelfSignedCertificate: Boolean,
    val allowInsecureHttp: Boolean,
    val privatePlayback: Boolean,
    val subtitles: List<SubtitleConfiguration>,
    val hlsVariant: HlsVariant?,
    val networkByteCounter: (() -> Long)?,
    val interruptPendingReads: (() -> Unit)?,
    val audioOnly: Boolean = false
)

private data class DecoderRestore(
    val playWhenReady: Boolean,
    val audioKey: String?,
    val subtitleKey: String?,
    val restoreSubtitle: Boolean
)

@Singleton
class PlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clientFactory: OkHttpClientFactory,
    private val settingsDataStore: SettingsDataStore,
    val queue: PlaybackQueue
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val volumeController = PlaybackVolumeController(context)
    private val _state = MutableStateFlow(PlayerState(volume = volumeController.volume))
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _videoZoom = MutableStateFlow(1f)
    val videoZoom: StateFlow<Float> = _videoZoom.asStateFlow()
    private val sleepTimer = SleepTimer {
        pause()
        _state.update { it.copy(buffering = false) }
    }
    val sleepTimerState = sleepTimer.state
    private var sleepTimerJob: Job? = null
    private val _preferences = MutableStateFlow(PlayerPreferences())
    val preferences: StateFlow<PlayerPreferences> = _preferences.asStateFlow()
    private val _diagnostics = MutableStateFlow(PlaybackDiagnostics())
    val diagnostics: StateFlow<PlaybackDiagnostics> = _diagnostics.asStateFlow()
    private var diagnosticsJob: Job? = null
    private val preferencesReady = CompletableDeferred<Unit>()
    private var preparationJob: Job? = null
    private var currentRequest: PlaybackRequest? = null
    private var completionDelivered = false
    private var decoderRestore: DecoderRestore? = null
    private var playWhenPrepared = true
    val playWhenReady: Boolean get() = playWhenPrepared
    private var surfaceGeneration = 0L
    private var surfaceReady: CompletableDeferred<Unit>? = null
    val player = IjkMediaPlayer()
    private var requestedSpeed = 1f
    private val speedGovernor = PlaybackSpeedGovernor()
    private var displayRefreshRate = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
        ?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate?.takeIf { it.isFinite() && it in 1f..1000f } ?: 60f

    fun setDisplayRefreshRate(hz: Float) {
        if (!hz.isFinite() || hz !in 1f..1000f) return
        displayRefreshRate = hz
        runCatching { NativePlaybackTiming.setDisplayRefreshRate(player, hz) }
            .onFailure { Log.w("PlayerManager", "Unable to update display refresh rate (${it.javaClass.simpleName})") }
    }

    fun dismissSpeedAdjustment() { _state.update { it.copy(speedAdjustment = null) } }
    private var boundHolder: SurfaceHolder? = null
    // Native reset does not release a CPU renderer's BufferQueue connection.
    // Retain its owner across beginLoading(), including repeated resets.
    private var softwareOutputHolder: SurfaceHolder? = null
    private var videoSurfaceLost = false
    private var restoringPausedSurface = false
    private var pausedSurfaceFramePosition: Long? = null
    private var pausedSeekPosition: Long? = null
    private var encryptedSeekTarget: Long? = null
    private var encryptedSeekInFlight: Long? = null
    private var encryptedSeekRenderGate: SeekRenderGate? = null
    private var encryptedSeekRefreshPending = false
    private var nativeFrameRendered = false
    private var pausedSurfaceFrameJob: Job? = null

    fun setVideoSurface(holder: SurfaceHolder, attached: Boolean) {
        if (!attached && softwareOutputHolder === holder) softwareOutputHolder = null
        if (attached) {
            val restoreOutput = videoSurfaceLost && _state.value.isPrepared
            videoSurfaceLost = false
            // surfaceCreated supplies a fresh native Surface, even when Android
            // reuses the Java holder after a stop/resume lifecycle transition.
            softwareOutputHolder = null
            boundHolder = holder
            if (!restoreOutput) {
                player.setDisplay(holder)
                if (_state.value.isPrepared) rememberSoftwareOutput()
            }
            val ready = surfaceReady
            surfaceReady = null
            ready?.complete(Unit)
            // Some MediaCodec implementations cannot reconnect a stopped Surface,
            // even after a seek. Reprepare against the current Surface, preserving
            // the playback session and tracks, rather than reusing that codec.
            if (restoreOutput) restartForDecoderChange(recreateSurface = false, restoreSurface = true)
        } else if (boundHolder === holder) {
            finishPausedSurfaceFrame()
            videoSurfaceLost = _state.value.isPrepared && player.videoWidth > 0
            boundHolder = null
            player.setDisplay(null)
        }
    }

    private fun refreshPausedSurfaceFrame() {
        val holder = boundHolder ?: return
        val position = _state.value.positionMs
        pausedSurfaceFramePosition = position
        nativeFrameRendered = false
        try {
            // IJK does not redraw a paused Surface. Seek/preroll silently until the
            // new Surface has a buffer; queued seek events may belong to an old one.
            player.setVolume(0f, 0f)
            if (player.duration > 0) player.seekTo(position)
            player.start()
            pausedSurfaceFrameJob = scope.launch {
                val rendered = withTimeoutOrNull(3_000) {
                    // IJK can report its first output for a codec initialization
                    // overlay. Its FPS sampler becomes positive only after at least
                    // two outputs; require that as well as the seek frame and buffer.
                    while (!nativeFrameRendered || !player.videoOutputFramesPerSecond.let { it.isFinite() && it > 0f } ||
                        !hasSurfaceFrame(holder.surface)) delay(32)
                } != null
                if (!rendered) Log.w("PlayerManager", "Paused surface refresh timed out")
                finishPausedSurfaceFrame()
            }
        } catch (error: Exception) {
            Log.w("PlayerManager", "Unable to refresh paused surface (${error.javaClass.simpleName})")
            finishPausedSurfaceFrame()
        }
    }

    private fun finishPausedSurfaceFrame() {
        val position = pausedSurfaceFramePosition ?: return
        cancelPausedSurfaceFrame(pause = true)
        // Bound position drift even if a decoder cannot produce a frame before timeout.
        if (kotlin.math.abs(runCatching { player.currentPosition }.getOrDefault(position) - position) > 250) {
            runCatching { player.seekTo(position) }
        }
        updateDerived(isPlaying = false)
        _state.update { it.copy(buffering = false) }
        updateSubtitleText(_state.value.positionMs)
    }

    private fun cancelPausedSurfaceFrame(pause: Boolean = false) {
        pausedSurfaceFrameJob?.cancel()
        pausedSurfaceFrameJob = null
        if (pausedSurfaceFramePosition == null) return
        pausedSurfaceFramePosition = null
        if (pause) runCatching { player.pause() }
        // pause() is asynchronous in IJK. Keep the output muted until normal play()
        // so a queued pause cannot briefly expose the internal preroll's audio.
    }

    private fun resetPlayer() {
        encryptedSeekTarget = null
        encryptedSeekInFlight = null
        encryptedSeekRenderGate = null
        nativeFrameRendered = false
        audioFocus.abandon()
        acceptNativeSubtitles = false
        subtitleSeekPending = false
        subtitleSelectionInitialized = false
        clearVisibleSubtitles()
        player.reset()
        setDisplayRefreshRate(displayRefreshRate)
        // reset() creates a new native player whose revision starts again at zero.
        bitmapSubtitleRevision = -1L
        player.setDisplay(boundHolder)
    }

    private fun rememberSoftwareOutput() {
        if (player.videoDecoder == IjkMediaPlayer.FFP_PROPV_DECODER_AVCODEC) {
            softwareOutputHolder = boundHolder
        }
    }

    private var positionTicker: Job? = null
    private var subtitleJob: Job? = null
    private var httpProxy: PlaybackHttpProxy? = null
    private var subtitleCues: List<SubtitleCue> = emptyList()
    private var manualSubtitleTimeline: TextSubtitleTimeline? = null
    private val manualSubtitles = linkedMapOf<String, TextSubtitleDocument>()
    var subtitleSessionId: Long = 0L
        private set

    fun ensureSubtitleSession(session: Long) {
        if (session != subtitleSessionId) throw SubtitleImportException(SubtitleImportError.SESSION_CHANGED)
        if (currentRequest == null || (!_state.value.isPrepared && !restoringPausedSurface))
            throw SubtitleImportException(SubtitleImportError.NO_PLAYBACK)
    }

    fun addManualSubtitle(session: Long, document: TextSubtitleDocument) {
        ensureSubtitleSession(session)
        val key = "manual:${java.util.UUID.randomUUID()}"
        // Bound the in-memory session even when users repeatedly import large files.
        if (manualSubtitles.size >= 4) manualSubtitles.remove(manualSubtitles.keys.first())
        manualSubtitles[key] = document
        updateTracks()
        selectSubtitle(_state.value.subtitleTracks.first { it.key == key }, persist = false)
        if (restoringPausedSurface) decoderRestore = decoderRestore?.copy(subtitleKey = key, restoreSubtitle = true)
        Log.i("PlayerManager", "Local subtitle loaded (format=${document.format}, cues=${document.cues.size})")
    }

    private fun clearManualSubtitles() {
        subtitleSessionId++
        subtitleDelayRefreshJob?.cancel()
        subtitleDelayRefreshJob = null
        subtitleDelayMs = 0L
        manualSubtitles.clear()
        manualSubtitleTimeline = null
        _state.update { it.copy(
            subtitleDelayMs = 0L,
            subtitleTracks = it.subtitleTracks.filterNot { track -> track.key.startsWith("manual:") },
            selectedSubtitleKey = it.selectedSubtitleKey?.takeUnless { key -> key.startsWith("manual:") }
        ) }
    }
    private var currentHeaders: Map<String, String> = emptyMap()
    private var currentTrustSelfSigned = false
    private var currentAllowInsecureHttp = false
    private var preferredTextLanguage = ""
    private var preferredTextLanguageLoaded = false
    private var lastSpeed = 1f
    private var speedBeforeTemporary = 1f
    private var temporarySpeedActive = false
    private var lastNativeDownloadedBytes = 0L
    private val downloadedBytes = AtomicLong(0L)
    private var bitmapSubtitleRevision = -1L
    private var acceptNativeSubtitles = false
    private var subtitleSeekPending = false
    private var subtitleSelectionInitialized = false
    private var subtitleDelayMs = 0L
    private var subtitleDelayRefreshJob: Job? = null
    private val audioFocus = PlaybackAudioFocus(
        context,
        onPauseForLoss = { pauseForFocusLoss() },
        onResumeAfterGain = { play() },
        onDuckingChanged = { multiplier ->
            val output = if (pausedSurfaceFramePosition == null && encryptedSeekRenderGate == null) multiplier else 0f
            runCatching { player.setVolume(output, output) }
        }
    )

    init {
        scope.launch {
            settingsDataStore.playerPreferences.catch { error ->
                if (error is java.io.IOException) emit(PlayerPreferences()) else throw error
            }.collect { preferences ->
                val previous = _preferences.value
                val loaded = preferencesReady.isCompleted
                _preferences.value = preferences
                preferencesReady.complete(Unit)
                if (previous.metrics.frameRate != preferences.metrics.frameRate ||
                    previous.metrics.networkSpeed != preferences.metrics.networkSpeed ||
                    previous.metrics.cachedDuration != preferences.metrics.cachedDuration) {
                    stopDiagnostics()
                    updateDiagnosticsMonitoring()
                }
                if (loaded && previous.videoDecodeMode != preferences.videoDecodeMode) restartForDecoderChange()
            }
        }
        scope.launch {
            settingsDataStore.preferredTextLanguage.collect {
                preferredTextLanguage = it
                preferredTextLanguageLoaded = true
                if (_state.value.isPrepared && !subtitleSelectionInitialized) selectInitialSubtitle()
            }
        }
        installListeners()
    }

    fun drainDownloadedBytes(): Long = downloadedBytes.getAndSet(0L).coerceAtLeast(0L)

    @MainThread
    private fun installListeners() {
        player.setOnVideoSizeChangedListener { _, _, _, _, _ ->
            if (_state.value.isPrepared) updateTracks()
        }
        player.setOnPreparedListener {
            val restore = decoderRestore
            decoderRestore = null
            val redrawPausedFrame = restoringPausedSurface && !(restore?.playWhenReady ?: playWhenPrepared)
            restoringPausedSurface = false
            Log.i("PlayerManager", "Video prepared (decoder=${player.videoDecoder}, restoring=${restore != null})")
            rememberSoftwareOutput()
            acceptNativeSubtitles = true
            _state.update { it.copy(isPrepared = true, buffering = false, error = null) }
            NativeBitmapSubtitles.setDelay(player, subtitleDelayMs)
            updateTracks()
            if (lastSpeed != 1f) player.setSpeed(lastSpeed)
            val start = _state.value.positionMs
            if (start > 0L && !redrawPausedFrame) seekTo(start)
            restore?.audioKey?.let { key -> _state.value.audioTracks.firstOrNull { it.key == key }?.let(::selectAudioTrack) }
            if (restore?.restoreSubtitle == true) {
                selectSubtitle(_state.value.subtitleTracks.firstOrNull { it.key == restore.subtitleKey }, persist = false)
            } else if (preferredTextLanguageLoaded) selectInitialSubtitle()
            when {
                redrawPausedFrame -> refreshPausedSurfaceFrame()
                restore?.playWhenReady ?: playWhenPrepared -> play()
                else -> updateDerived(isPlaying = false)
            }
        }
        player.setOnCompletionListener {
            if (currentRequest == null || !_state.value.isPrepared || completionDelivered) return@setOnCompletionListener
            completionDelivered = true
            encryptedSeekInFlight = null
            encryptedSeekTarget = null
            encryptedSeekRenderGate = null
            Log.i("PlayerManager", "Native EOF (position=${_state.value.positionMs}, duration=${_state.value.durationMs}, queue=${queue.state.value.index}, autoplay=${_preferences.value.autoPlayNext})")
            audioFocus.abandon()
            stopPositionTicker()
            acceptNativeSubtitles = false
            clearVisibleSubtitles()
            updateDerived(isPlaying = false)
            _state.update { it.copy(buffering = false, isPrepared = true, subtitleText = null) }
            sleepTimer.tick(android.os.SystemClock.elapsedRealtime())
            val advance = playWhenPrepared && _preferences.value.autoPlayNext &&
                queue.state.value.autoAdvanceAllowed && queue.state.value.hasNext
            sleepTimer.onVideoCompleted(continuingQueue = advance)
            if (sleepTimerState.value.mode != SleepTimerMode.COUNTDOWN) sleepTimerJob?.cancel()
            queue.completed(autoAdvance = advance && !sleepTimerState.value.expired)
        }
        player.setOnBufferingUpdateListener { _, percent ->
            _state.update { it.copy(buffering = !sleepTimerState.value.expired && (encryptedSeekInFlight != null ||
                shouldBlockSeekVideo() ||
                (percent < 100 && !it.isPlaying && (playWhenPrepared || subtitleSeekPending)))) }
        }
        player.setOnInfoListener { _, what, _ ->
            if (encryptedSeekInFlight == null) {
                when (what) {
                    IMediaPlayer.MEDIA_INFO_AUDIO_SEEK_RENDERING_START -> encryptedSeekRenderGate?.audioRendered()
                    IMediaPlayer.MEDIA_INFO_VIDEO_SEEK_RENDERING_START -> encryptedSeekRenderGate?.videoRendered()
                }
                if (what == IMediaPlayer.MEDIA_INFO_AUDIO_SEEK_RENDERING_START ||
                    what == IMediaPlayer.MEDIA_INFO_VIDEO_SEEK_RENDERING_START) {
                    finishEncryptedSeekIfReady()
                    if (encryptedSeekRenderGate != null) {
                        val blocked = shouldBlockSeekVideo()
                        _state.update { it.copy(videoOutputBlocked = blocked,
                            buffering = if (!playWhenPrepared) blocked else it.buffering) }
                    }
                }
            }
            if (pausedSurfaceFramePosition != null &&
                (what == IMediaPlayer.MEDIA_INFO_VIDEO_SEEK_RENDERING_START ||
                    (what == IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && player.duration <= 0))) {
                nativeFrameRendered = true
            }
            when (what) {
                IMediaPlayer.MEDIA_INFO_BUFFERING_START -> _state.update {
                    it.copy(buffering = !sleepTimerState.value.expired &&
                        (playWhenPrepared || subtitleSeekPending || shouldBlockSeekVideo()))
                }
                IMediaPlayer.MEDIA_INFO_BUFFERING_END,
                IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START,
                IMediaPlayer.MEDIA_INFO_AUDIO_RENDERING_START -> _state.update {
                    it.copy(buffering = !sleepTimerState.value.expired && (encryptedSeekInFlight != null ||
                        shouldBlockSeekVideo()))
                }
            }
            if (what == IMediaPlayer.MEDIA_INFO_AUDIO_RENDERING_START || what == IMediaPlayer.MEDIA_INFO_METADATA_UPDATE) {
                updateTracks()
                if (preferredTextLanguageLoaded && !subtitleSelectionInitialized) selectInitialSubtitle()
            }
            false
        }
        player.setOnErrorListener { _, what, extra ->
            val errorCode = httpProxy?.failure?.let { "PLAYBACK_HTTP_${it.name}" }
                ?: "IJK_ERROR_${what}_${extra}"
            Log.e("PlayerManager", "Playback failed (what=$what, extra=$extra, code=$errorCode)")
            // IPTV can recover onto another route for the same channel. Keep its
            // timer so a background retry cannot silently discard the user's deadline.
            stop(preserveSleepTimer = true)
            _state.update {
                it.copy(
                    error = errorCode,
                    buffering = false,
                    isPrepared = false,
                    isPlaying = false
                )
            }
            true
        }
        player.setOnSeekCompleteListener {
            if (encryptedSeekInFlight != null) {
                val target = encryptedSeekTarget
                if (target != null && (target != encryptedSeekInFlight || encryptedSeekRefreshPending)) {
                    seekEncryptedStream(target)
                    return@setOnSeekCompleteListener
                }
                encryptedSeekInFlight = null
                encryptedSeekRenderGate?.demuxCompleted()
                Log.d("PlayerManager", "Encrypted seek demux complete (targetMs=$target)")
                if (playWhenPrepared) play() else {
                    pausedSeekPosition = target
                    _state.update { it.copy(buffering = shouldBlockSeekVideo()) }
                }
                finishEncryptedSeekIfReady()
            }
            subtitleSeekPending = false
            updateDerived()
            if (acceptNativeSubtitles && _state.value.selectedSubtitleKey.orEmpty().startsWith("timedtext:")) {
                readBitmapSubtitle()
            }
        }
        player.setOnTimedTextListener { _, text ->
            if (acceptNativeSubtitles && !subtitleSeekPending &&
                _state.value.selectedSubtitleKey.orEmpty().startsWith("timedtext:")) {
                readBitmapSubtitle()
                if (!acceptNativeSubtitles) return@setOnTimedTextListener
                _state.update {
                    it.copy(subtitleText = if (it.bitmapSubtitleFrame == null) text?.text?.takeIf(String::isNotEmpty) else null)
                }
            }
        }
    }

    private fun clearVisibleSubtitles() {
        _state.update { it.copy(subtitleText = null, bitmapSubtitleFrame = null) }
    }

    private fun readBitmapSubtitle() {
        val frame = readNativeBitmapSubtitle(bitmapSubtitleRevision) ?: return
        bitmapSubtitleRevision = frame.revision
        val visible = frame.takeIf { it.regions.isNotEmpty() }
        _state.update {
            it.copy(bitmapSubtitleFrame = visible, subtitleText = if (visible != null) null else it.subtitleText)
        }
    }

    private fun discardBitmapSubtitleSnapshot() {
        // Record the synchronous native clear so queued old timed-text events cannot redisplay it.
        readNativeBitmapSubtitle(-1L)?.let {
            // A new cue may already have arrived; leave it unread for its event/seek completion.
            if (it.regions.isEmpty()) bitmapSubtitleRevision = it.revision
        }
    }

    private fun readNativeBitmapSubtitle(revision: Long): BitmapSubtitleFrame? = try {
        NativeBitmapSubtitles.read(player, revision)
    } catch (error: Exception) {
        failBitmapSubtitle(error)
        null
    } catch (error: OutOfMemoryError) {
        failBitmapSubtitle(error)
        null
    }

    private fun failBitmapSubtitle(error: Throwable) {
        acceptNativeSubtitles = false
        Log.e("PlayerManager", "Bitmap subtitle snapshot failed (${error.javaClass.simpleName})")
        _state.update { it.copy(subtitleText = null, bitmapSubtitleFrame = null, error = "IJK_SUBTITLE_ERROR") }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun failLoading(message: String) = _state.update { it.copy(error = message, buffering = false) }

    fun beginLoading(title: String? = null, subtitle: String? = null, continuingQueue: Boolean = false) {
        if (!continuingQueue) {
            cancelSleepTimer()
            queue.clear()
        }
        completionDelivered = false
        _videoZoom.value = 1f
        cancelPausedSurfaceFrame()
        pausedSeekPosition = null
        videoSurfaceLost = false
        restoringPausedSurface = false
        stopDiagnostics()
        clearManualSubtitles()
        preparationJob?.cancel()
        surfaceReady?.cancel()
        surfaceReady = null
        currentRequest = null
        decoderRestore = null
        stopPositionTicker()
        subtitleJob?.cancel()
        subtitleCues = emptyList()
        runCatching { resetPlayer() }
        httpProxy?.close()
        httpProxy = null
        _state.value = PlayerState(
            title = title,
            subtitle = subtitle,
            buffering = true,
            playbackSpeed = lastSpeed,
            volume = volumeController.volume,
            surfaceGeneration = surfaceGeneration
        )
    }

    fun play(
        url: String,
        title: String?,
        subtitle: String?,
        startPositionMs: Long = 0L,
        headers: Map<String, String> = emptyMap(),
        trustSelfSignedCertificate: Boolean = false,
        privatePlayback: Boolean = false,
        subtitleConfigurations: List<SubtitleConfiguration> = emptyList(),
        hlsVariant: HlsVariant? = null,
        playWhenReady: Boolean = true,
        recreateSurface: Boolean = false,
        preserveManualSubtitles: Boolean = false,
        networkByteCounter: (() -> Long)? = null,
        interruptPendingReads: (() -> Unit)? = null,
        preserveSessionControls: Boolean = preserveManualSubtitles,
        allowInsecureHttp: Boolean = false,
        audioOnly: Boolean = false
    ) {
        speedGovernor.reset(android.os.SystemClock.elapsedRealtime())
        if (!preserveSessionControls) lastSpeed = requestedSpeed
        completionDelivered = false
        cancelPausedSurfaceFrame()
        pausedSeekPosition = null
        videoSurfaceLost = false
        restoringPausedSurface = false
        stopDiagnostics()
        if (!preserveManualSubtitles) {
            clearManualSubtitles()
        }
        if (!preserveSessionControls) {
            cancelSleepTimer()
            _videoZoom.value = 1f
        }
        manualSubtitleTimeline = null
        preparationJob?.cancel()
        val replaceSoftwareOutput = _preferences.value.videoDecodeMode == VideoDecodeMode.HARDWARE &&
            boundHolder != null && softwareOutputHolder === boundHolder
        if ((recreateSurface || replaceSoftwareOutput) && boundHolder != null) {
            if (replaceSoftwareOutput) Log.i("PlayerManager", "Replacing software output Surface before hardware preparation")
            surfaceReady = CompletableDeferred()
            surfaceGeneration++
            boundHolder = null
            player.setDisplay(null)
        }
        decoderRestore = null
        playWhenPrepared = playWhenReady && !(preserveSessionControls && sleepTimerState.value.expired)
        currentRequest = PlaybackRequest(url, title, subtitle, headers.toMap(), trustSelfSignedCertificate,
            allowInsecureHttp, privatePlayback, subtitleConfigurations, hlsVariant, networkByteCounter, interruptPendingReads, audioOnly)
        stopPositionTicker()
        subtitleJob?.cancel()
        subtitleCues = emptyList()
        externalSubtitleCandidates = subtitleConfigurations
        currentHeaders = headers.toMap()
        currentTrustSelfSigned = trustSelfSignedCertificate
        currentAllowInsecureHttp = allowInsecureHttp
        lastNativeDownloadedBytes = 0L
        downloadedBytes.set(0L)
        runCatching { resetPlayer() }
        httpProxy?.close()
        httpProxy = null
        _state.value = PlayerState(
            title = title,
            subtitle = subtitle,
            positionMs = startPositionMs.coerceAtLeast(0L),
            buffering = true,
            playbackSpeed = lastSpeed,
            volume = volumeController.volume,
            surfaceGeneration = surfaceGeneration,
            privatePlayback = privatePlayback,
            subtitleDelayMs = subtitleDelayMs
        )
        updateDiagnosticsMonitoring()
        preparationJob = scope.launch {
            preferencesReady.await()
            if (!audioOnly) {
                // CPU rendering connects the old BufferQueue until its Surface is destroyed.
                // Wait for the view to supply a fresh Surface before MediaCodec can configure it.
                // A new source may supersede a pending replacement, or arrive before
                // the initial view. Never prepare a video against IJK's dummy output.
                if (boundHolder == null && surfaceReady == null) surfaceReady = CompletableDeferred()
                surfaceReady?.await()
            } else {
                player.setDisplay(null)
            }
            try {
                val remoteUrl = url.toHttpUrlOrNull()
                val sourceUrl = if (remoteUrl != null && (remoteUrl.host != "127.0.0.1" || hlsVariant != null)) {
                    PlaybackHttpProxy(clientFactory.client(trustSelfSignedCertificate, allowInsecureHttp), remoteUrl, headers, hlsVariant)
                        .also { httpProxy = it }.playbackUrl
                } else url
                if (remoteUrl != null) {
                    // IJK's global DNS cache stores sockaddr including the port, keyed only by host.
                    // Each new loopback proxy has a new port; discard the preceding session's entry.
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1L)
                }
                if (audioOnly) {
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "vn", 1L)
                } else {
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "vn", 0L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos",
                        if (_preferences.value.videoDecodeMode == VideoDecodeMode.HARDWARE) 1L else 0L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "subtitle", 1L)
                }
                Log.i("PlayerManager", "Preparing ${if (audioOnly) "audio" else "video"} (mode=${_preferences.value.videoDecodeMode}, startMs=$startPositionMs)")
                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1L)
                // Keep high-frame-rate sources intact; discard only frames that miss their deadline.
                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-fps", -1L)
                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 1L)
                player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0L)
                player.setScreenOnWhilePlaying(!audioOnly)
                player.setVolume(audioFocus.volumeMultiplier, audioFocus.volumeMultiplier)
                _state.update { it.copy(buffering = true) }
                player.setDataSource(context, Uri.parse(sourceUrl), emptyMap())
                context.startForegroundService(android.content.Intent(context, com.vibeplayer.app.service.PlaybackService::class.java))
                player.prepareAsync()
            } catch (error: Exception) {
                Log.e("PlayerManager", "Unable to prepare playback (${error.javaClass.simpleName})")
                audioFocus.abandon()
                _state.update { it.copy(error = "IJK_SOURCE_ERROR", buffering = false) }
            }
        }
    }

    private fun restartForDecoderChange(recreateSurface: Boolean = true, restoreSurface: Boolean = false) {
        val request = currentRequest ?: return
        if (_state.value.isPrepared) updateDerived()
        val state = _state.value
        if (!state.isPrepared && !state.buffering) return
        val restore = decoderRestore ?: DecoderRestore(playWhenPrepared, state.selectedAudioTrackKey,
            state.selectedSubtitleKey, state.isPrepared)
        val resumeMs = if (!state.isPrepared || state.durationMs > 0L) state.positionMs else 0L
        Log.i("PlayerManager", "Video output reload (surface=$restoreSurface, mode=${_preferences.value.videoDecodeMode}, positionMs=$resumeMs, playWhenReady=${restore.playWhenReady})")
        val carriedBytes = downloadedBytes.get()
        if (recreateSurface && boundHolder != null) {
            surfaceReady = CompletableDeferred()
            surfaceGeneration++
            boundHolder = null
            player.setDisplay(null)
        }
        play(request.url, request.title, request.subtitle, resumeMs, request.headers,
            request.trustSelfSignedCertificate, request.privatePlayback, request.subtitles,
            request.hlsVariant, restore.playWhenReady, preserveManualSubtitles = true,
            networkByteCounter = request.networkByteCounter, interruptPendingReads = request.interruptPendingReads,
            allowInsecureHttp = request.allowInsecureHttp, audioOnly = request.audioOnly)
        downloadedBytes.addAndGet(carriedBytes)
        decoderRestore = restore
        restoringPausedSurface = restoreSurface && !restore.playWhenReady
    }

    private var externalSubtitleCandidates: List<SubtitleConfiguration> = emptyList()

    fun togglePlayPause() {
        if (_state.value.isPlaying || (encryptedSeekTarget != null && playWhenPrepared)) pause() else play()
    }

    fun play() {
        sleepTimer.acknowledgeExpiration()
        if (completionDelivered) {
            if (queue.replay()) return
            completionDelivered = false
            seekTo(0)
        }
        cancelPausedSurfaceFrame(pause = true)
        pausedSeekPosition = null
        playWhenPrepared = true
        if (encryptedSeekInFlight != null) return
        if (!_state.value.isPrepared) {
            decoderRestore = decoderRestore?.copy(playWhenReady = true)
            return
        }
        if (_state.value.isPlaying) return
        if (!audioFocus.request()) return
        try {
            acceptNativeSubtitles = true
            val output = if (encryptedSeekRenderGate == null) audioFocus.volumeMultiplier else 0f
            player.setVolume(output, output)
            if (encryptedSeekRenderGate != null) _state.update { it.copy(buffering = true) }
            player.start()
            startPositionTicker()
            updateDerived()
        } catch (error: Exception) {
            audioFocus.abandon()
            _state.update { it.copy(error = "IJK_START_ERROR", isPlaying = false) }
        }
    }

    fun pause() {
        audioFocus.abandon()
        pauseForFocusLoss()
    }

    private fun pauseForFocusLoss() {
        cancelPausedSurfaceFrame(pause = true)
        playWhenPrepared = false
        if (encryptedSeekRenderGate != null && encryptedSeekInFlight == null) {
            pausedSeekPosition = encryptedSeekTarget
            _state.update { it.copy(buffering = shouldBlockSeekVideo()) }
        }
        decoderRestore = decoderRestore?.copy(playWhenReady = false)
        if (!_state.value.isPrepared) {
            // During a decoder reload the native player has no restored position yet.
            _state.update { it.copy(isPlaying = false) }
            return
        }
        runCatching { player.pause() }
        stopPositionTicker()
        updateDerived(isPlaying = false)
    }

    fun stop() {
        queue.clear()
        stop(preserveSleepTimer = false)
    }

    private fun stop(preserveSleepTimer: Boolean) {
        if (!preserveSleepTimer) cancelSleepTimer()
        encryptedSeekTarget = null
        encryptedSeekInFlight = null
        encryptedSeekRenderGate = null
        cancelPausedSurfaceFrame()
        pausedSeekPosition = null
        videoSurfaceLost = false
        restoringPausedSurface = false
        stopDiagnostics()
        clearManualSubtitles()
        preparationJob?.cancel()
        surfaceReady?.cancel()
        surfaceReady = null
        currentRequest = null
        decoderRestore = null
        audioFocus.abandon()
        acceptNativeSubtitles = false
        subtitleSeekPending = false
        subtitleJob?.cancel()
        subtitleCues = emptyList()
        stopPositionTicker()
        clearVisibleSubtitles()
        runCatching { player.stop() }
        _state.update { it.copy(isPrepared = false, buffering = false, videoOutputBlocked = false,
            mediaInfo = PlaybackMediaInfo()) }
    }

    fun seekTo(positionMs: Long) {
        speedGovernor.reset(android.os.SystemClock.elapsedRealtime())
        completionDelivered = false
        clearVisibleSubtitles()
        if (!_state.value.isPrepared) return
        subtitleSeekPending = true
        try {
            val position = positionMs.coerceAtLeast(0L)
            // A paused IJK seek can report the old clock again after SEEK_COMPLETE.
            // Keep the requested position until playback or a reprepare consumes it.
            pausedSeekPosition = position.takeUnless { playWhenPrepared }
            if (pausedSurfaceFramePosition != null) pausedSurfaceFramePosition = position
            if (currentRequest?.interruptPendingReads != null && pausedSurfaceFramePosition == null) {
                encryptedSeekTarget = position
                // Old queues cannot be flushed until the demuxer's remote read returns.
                // Keep an active pipeline running muted. Forcing a native pause here
                // makes IJK seek through its single-frame step path, which can leave
                // AudioTrack paused after the new video frame has already rendered.
                // A user-paused pipeline remains paused without an extra pause command.
                player.setVolume(0f, 0f)
                _state.update { it.copy(positionMs = position, buffering = true, isPlaying = false,
                    videoOutputBlocked = true) }
                if (encryptedSeekInFlight == null) seekEncryptedStream(position)
                else currentRequest?.interruptPendingReads?.invoke()
                return
            }
            player.seekTo(position)
            discardBitmapSubtitleSnapshot()
        } catch (error: Exception) {
            encryptedSeekInFlight = null
            encryptedSeekTarget = null
            encryptedSeekRenderGate = null
            pausedSeekPosition = null
            subtitleSeekPending = false
            _state.update { it.copy(buffering = false, videoOutputBlocked = false) }
            Log.w("PlayerManager", "Unable to seek (${error.javaClass.simpleName})")
            runCatching { player.setVolume(audioFocus.volumeMultiplier, audioFocus.volumeMultiplier) }
            if (playWhenPrepared) play()
        }
        updateDerived()
        updateSubtitleText(positionMs)
    }

    private fun seekEncryptedStream(position: Long) {
        encryptedSeekInFlight = position
        encryptedSeekRefreshPending = false
        val tracks = player.trackInfo.orEmpty()
        encryptedSeekRenderGate = SeekRenderGate(
            needsAudio = player.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) >= 0,
            needsVideo = tracks.any { it.trackType == ITrackInfo.MEDIA_TRACK_TYPE_VIDEO })
        subtitleSeekPending = true
        player.seekTo(position)
        discardBitmapSubtitleSnapshot()
        // Queue the seek BEFORE closing the old loopback response, unblocking av_read_frame.
        currentRequest?.interruptPendingReads?.invoke()
    }

    private fun finishEncryptedSeekIfReady() {
        if (encryptedSeekRenderGate?.ready != true) return
        encryptedSeekRenderGate = null
        encryptedSeekTarget = null
        val output = if (playWhenPrepared && pausedSurfaceFramePosition == null) audioFocus.volumeMultiplier else 0f
        player.setVolume(output, output)
        _state.update { it.copy(buffering = false, videoOutputBlocked = false) }
        updateDerived()
        updateSubtitleText(_state.value.positionMs)
        Log.d("PlayerManager", "Encrypted seek output ready (positionMs=${_state.value.positionMs})")
    }

    private fun shouldBlockSeekVideo(): Boolean = encryptedSeekRenderGate?.let {
        // A paused seek may show its new still frame without waiting for audio,
        // which cannot render until the user resumes playback.
        playWhenPrepared || !it.videoReady
    } ?: false

    fun beginTemporarySpeed(speed: Float) {
        if (temporarySpeedActive) return
        val previous = lastSpeed
        if (applySpeed(speed.coerceAtLeast(.25f))) {
            speedBeforeTemporary = previous
            temporarySpeedActive = true
        }
    }

    fun endTemporarySpeed() {
        if (!temporarySpeedActive) return
        if (applySpeed(speedBeforeTemporary)) temporarySpeedActive = false
    }

    fun setPlaybackSpeed(speed: Float) {
        if (applySpeed(speed.coerceAtLeast(.25f))) {
            temporarySpeedActive = false
            requestedSpeed = lastSpeed
            dismissSpeedAdjustment()
        }
    }

    private fun applySpeed(speed: Float, resyncLowRate: Boolean = true): Boolean {
        if (!speed.isFinite()) return false
        val normalized = speed.coerceIn(.1f, 4f)
        val previous = lastSpeed
        return runCatching { player.setSpeed(normalized) }
            .onSuccess {
                lastSpeed = normalized
                speedGovernor.reset(android.os.SystemClock.elapsedRealtime())
                _state.update { it.copy(playbackSpeed = normalized) }
                if (resyncLowRate && lowRateNeedsResync(previous, normalized) && _state.value.isPrepared &&
                    _state.value.durationMs > 0) {
                    seekTo(runCatching { player.currentPosition }.getOrDefault(_state.value.positionMs))
                }
            }
            .onFailure { Log.w("PlayerManager", "Unable to change playback speed (${it.javaClass.simpleName})") }
            .isSuccess
    }

    fun currentVolume(): Float {
        val actual = runCatching { volumeController.volume }.getOrDefault(_state.value.volume)
        if (_state.value.volume != actual) {
            _state.update { it.copy(volume = actual) }
        }
        return actual
    }

    fun setVolume(volume: Float) {
        runCatching { volumeController.setVolume(volume) }
            .onSuccess { actual -> _state.update { it.copy(volume = actual) } }
            .onFailure { Log.w("PlayerManager", "Unable to change media volume (${it.javaClass.simpleName})") }
    }

    fun setVideoZoom(scale: Float) { _videoZoom.value = normalizeVideoZoom(scale) }

    fun setSleepTimer(minutes: Int) {
        if (!_state.value.isPrepared) return
        sleepTimer.start(minutes, android.os.SystemClock.elapsedRealtime())
        sleepTimerJob?.cancel()
        sleepTimerJob = scope.launch {
            while (sleepTimerState.value.mode == SleepTimerMode.COUNTDOWN) {
                sleepTimer.tick(android.os.SystemClock.elapsedRealtime())
                if (sleepTimerState.value.mode != SleepTimerMode.COUNTDOWN) {
                    break
                }
                delay(sleepTimerState.value.remainingMs.coerceIn(1L, 1_000L))
            }
        }
    }

    fun setSleepAfterVideo() {
        if (!_state.value.isPrepared || _state.value.durationMs <= 0) {
            return
        }
        sleepTimerJob?.cancel()
        sleepTimer.afterVideo()
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimer.cancel()
    }

    fun selectAudioTrack(track: AudioTrack) {
        // IJK reopens even an already-selected stream, racing its existing decoder thread.
        if (_state.value.selectedAudioTrackKey == track.key) return
        val index = track.key.removePrefix("audio:").toIntOrNull() ?: return
        runCatching { player.selectTrack(index) }.onSuccess {
            // A replacement audio stream has a different queue serial. Re-arm
            // the pending seek rather than waiting for the old stream's output.
            if (encryptedSeekRenderGate != null) {
                encryptedSeekRefreshPending = true
                if (encryptedSeekInFlight == null) encryptedSeekTarget?.let(::seekTo)
            }
        }
        updateTracks()
    }

    /** Positive means later; the offset belongs to this video, including decoder/Surface reloads. */
    fun setSubtitleDelay(delayMs: Long) {
        val delay = delayMs.coerceIn(-MAX_SUBTITLE_DELAY_MS, MAX_SUBTITLE_DELAY_MS)
        if (delay == subtitleDelayMs) return
        subtitleDelayMs = delay
        _state.update { it.copy(subtitleDelayMs = delay) }
        if (_state.value.isPrepared) {
            NativeBitmapSubtitles.setDelay(player, delay)
            clearVisibleSubtitles()
            updateSubtitleText(_state.value.positionMs)
            refreshNativeSubtitleTiming()
        }
    }

    private fun refreshNativeSubtitleTiming() {
        subtitleDelayRefreshJob?.cancel()
        val selected = _state.value.selectedSubtitleKey ?: return
        // Live sources cannot refill already consumed cues by seeking. Their queued cues
        // are re-evaluated by the native scheduler when its subtitle clock changes.
        if (!selected.startsWith("timedtext:") || _state.value.durationMs <= 0L) return
        val session = subtitleSessionId
        subtitleDelayRefreshJob = scope.launch {
            // Coalesce repeated 100ms adjustments; seeking refills cues already consumed
            // under the previous clock without changing the audio/video target or pause intent.
            delay(150)
            if (session == subtitleSessionId && _state.value.selectedSubtitleKey == selected && _state.value.isPrepared) {
                seekTo(_state.value.positionMs)
            }
        }
    }

    fun selectSubtitle(track: SubtitleTrack?, persist: Boolean = true) {
        val key = track?.key
        if (!persist && subtitleSelectionInitialized && key == _state.value.selectedSubtitleKey) return
        subtitleJob?.cancel()
        subtitleCues = emptyList()
        manualSubtitleTimeline = null
        clearVisibleSubtitles()
        subtitleSelectionInitialized = true
        currentSubtitleTrackIndex()?.let { runCatching { player.deselectTrack(it) } }
        _state.update {
            it.copy(
                selectedSubtitleKey = key,
                subtitleTracks = it.subtitleTracks.map { candidate -> candidate.copy(selected = candidate.key == key) }
            )
        }
        when {
            key?.startsWith("manual:") == true -> {
                manualSubtitles[key]?.let { manualSubtitleTimeline = TextSubtitleTimeline(it.cues) }
                updateSubtitleText(_state.value.positionMs)
            }
            key?.startsWith("timedtext:") == true -> {
                val index = key.removePrefix("timedtext:").toIntOrNull()
                if (index != null) runCatching { player.selectTrack(index) }
            }
            key?.startsWith("external:") == true -> {
                val index = key.removePrefix("external:").toIntOrNull()
                val configuration = index?.let { externalSubtitleCandidates.getOrNull(it) }
                if (configuration != null) loadExternalSubtitle(configuration, key)
            }
        }
        if (_state.value.isPrepared) {
            acceptNativeSubtitles = true
            discardBitmapSubtitleSnapshot()
            if (subtitleDelayMs != 0L) refreshNativeSubtitleTiming()
        }
        if (persist) scope.launch(Dispatchers.IO) {
            when {
                track == null -> settingsDataStore.setPreferredTextLanguage("off")
                !track.language.isNullOrBlank() -> settingsDataStore.setPreferredTextLanguage(track.language)
            }
        }
    }

    private fun selectInitialSubtitle() {
        val tracks = _state.value.subtitleTracks
        if (tracks.isEmpty()) return
        if (preferredTextLanguage.equals("off", true)) {
            selectSubtitle(null, persist = false)
            return
        }
        val preferred = preferredTextLanguage.trim().lowercase(Locale.US)
        val selected = tracks.firstOrNull { preferred.isNotEmpty() && it.language?.lowercase(Locale.US)?.let { lang -> lang == preferred || lang.startsWith("$preferred-") } == true }
            ?: tracks.firstOrNull { it.selectionFlags and SubtitleConfiguration.SELECTION_FLAG_FORCED != 0 }
            ?: tracks.firstOrNull { it.selectionFlags and SubtitleConfiguration.SELECTION_FLAG_DEFAULT != 0 }
            ?: tracks.firstOrNull { it.selected }
        selectSubtitle(selected, persist = false)
    }

    private fun updateTracks() {
        val infos = runCatching { player.trackInfo?.toList() ?: emptyList() }.getOrDefault(emptyList())
        val selectedVideo = runCatching { player.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_VIDEO) }.getOrDefault(-1)
        val selectedAudio = runCatching { player.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) }.getOrDefault(-1)
        val selectedText = runCatching { player.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) }.getOrDefault(-1)
        val externalKey = _state.value.selectedSubtitleKey?.takeIf { it.startsWith("external:") }
        val selectedSubtitleKey = if (subtitleSelectionInitialized) _state.value.selectedSubtitleKey
            else externalKey ?: selectedText.takeIf { it >= 0 }?.let { "timedtext:$it" }
        val audio = infos.mapIndexedNotNull { index, info ->
            if (info.trackType != ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) return@mapIndexedNotNull null
            AudioTrack("audio:$index", formatLabel(info.format, info.language), info.language, index == selectedAudio)
        }
        val timedText = infos.mapIndexedNotNull { index, info ->
            if (info.trackType != ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) return@mapIndexedNotNull null
            val disposition = info.format?.getString("disposition")?.toIntOrNull() ?: 0
            val flags = (if (disposition and 0x40 != 0) SubtitleConfiguration.SELECTION_FLAG_FORCED else 0) or
                (if (disposition and 1 != 0) SubtitleConfiguration.SELECTION_FLAG_DEFAULT else 0)
            val label = info.format?.getString("title")?.takeIf { it.isNotBlank() }
                ?: info.language?.takeIf { it.isNotBlank() } ?: "Subtitle ${index + 1}"
            SubtitleTrack("timedtext:$index", label, info.language, selectedSubtitleKey == "timedtext:$index", flags)
        }
        val external = externalSubtitleCandidates.mapIndexed { index, config ->
            SubtitleTrack("external:$index", config.label ?: config.language ?: "Subtitle ${index + 1}", config.language, selectedSubtitleKey == "external:$index", config.selectionFlags)
        }
        val manual = manualSubtitles.map { (key, document) ->
            SubtitleTrack(key, document.label, null, selectedSubtitleKey == key, 0)
        }
        val allSubtitles = timedText + external + manual
        val audioInfo = (audio.firstOrNull { it.selected } ?: audio.firstOrNull())?.let { track ->
            val info = infos.getOrNull(track.key.removePrefix("audio:").toIntOrNull() ?: -1)
            val codec = info?.format?.getString("codec_name") ?: return@let null
            val decoder = runCatching { player.mediaInfo?.mAudioDecoder }.getOrNull()
            decideAudioDecode(codec, hardwareDecoder = decoder == "MediaCodec", decoderAvailable = !decoder.isNullOrBlank())
        }
        val mediaInfo = if (_state.value.isPrepared) runCatching {
            readPlaybackMediaInfo(infos, selectedVideo, selectedAudio)
        }.getOrDefault(PlaybackMediaInfo()) else PlaybackMediaInfo()
        _state.update {
            it.copy(
                audioTracks = audio,
                selectedAudioTrackKey = audio.firstOrNull { track -> track.selected }?.key,
                subtitleTracks = allSubtitles,
                selectedSubtitleKey = allSubtitles.firstOrNull { track -> track.selected }?.key,
                audioDecode = audioInfo,
                mediaInfo = mediaInfo
            )
        }
    }

    private fun formatLabel(format: IMediaFormat?, language: String?): String {
        return format?.getString("title")?.takeIf { it.isNotBlank() }
            ?: language?.takeIf { it.isNotBlank() }
            ?: format?.getString("ijk-codec-name-ui")?.takeIf { it.isNotBlank() }
            ?: "Audio"
    }

    private fun currentSubtitleTrackIndex(): Int? = _state.value.selectedSubtitleKey
        ?.removePrefix("timedtext:")?.takeIf { it != _state.value.selectedSubtitleKey }?.toIntOrNull()

    private fun loadExternalSubtitle(configuration: SubtitleConfiguration, key: String) {
        val origin = currentRequest?.url?.toHttpUrlOrNull()
        val target = configuration.uri.toHttpUrlOrNull()
        val sameServer = origin != null && target != null && com.vibeplayer.app.data.remote.sameOrigin(origin, target)
        val subtitleHeaders = if (sameServer) currentHeaders else emptyMap()
        val trustSelfSigned = sameServer && currentTrustSelfSigned
        val allowInsecure = sameServer && currentAllowInsecureHttp
        subtitleJob = scope.launch(Dispatchers.IO) {
            val cues = runCatching {
                val request = Request.Builder().url(configuration.uri).apply {
                    subtitleHeaders.forEach { (name, value) -> header(name, value) }
                }.build()
                clientFactory.client(trustSelfSigned, allowInsecure).newCall(request).execute().use { response ->
                    require(response.isSuccessful) { "subtitle HTTP ${response.code}" }
                    parseSubtitle(requireNotNull(response.body).bytes(), configuration.mimeType)
                }
            }.getOrElse {
                withContext(Dispatchers.Main.immediate) {
                    if (_state.value.selectedSubtitleKey == key) _state.update { it.copy(error = "IJK_SUBTITLE_ERROR") }
                }
                return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                if (_state.value.selectedSubtitleKey == key) {
                    subtitleCues = cues
                    updateSubtitleText(player.currentPosition)
                }
            }
        }
    }

    private fun updateSubtitleText(positionMs: Long) {
        val position = subtitlePositionMs(positionMs, subtitleDelayMs)
        if (_state.value.selectedSubtitleKey.orEmpty().startsWith("manual:")) {
            _state.update { it.copy(subtitleText = manualSubtitleTimeline?.textAt(position)) }
            return
        }
        if (!_state.value.selectedSubtitleKey.orEmpty().startsWith("external:")) return
        val cue = subtitleCues.firstOrNull { position >= it.startMs && position < it.endMs }
        _state.update { it.copy(subtitleText = cue?.text) }
    }

    private fun startPositionTicker() {
        if (positionTicker != null) return
        positionTicker = scope.launch {
            while (true) {
                updateDerived()
                adaptSpeedToDecoder()
                updateSubtitleText(_state.value.positionMs)
                delay(if (currentRequest?.audioOnly == true) 150L else 500L)
            }
        }
    }

    private fun stopDiagnostics() {
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        _diagnostics.value = PlaybackDiagnostics()
    }

    private fun adaptSpeedToDecoder() {
        val state = _state.value
        val now = android.os.SystemClock.elapsedRealtime()
        val decodeFps = runCatching { NativePlaybackTiming.readFloat(player, 10001) }.getOrDefault(Float.NaN)
        val difference = runCatching { NativePlaybackTiming.readFloat(player, 10005) }.getOrDefault(Float.NaN)
        val outputFps = runCatching { player.videoOutputFramesPerSecond }.getOrNull()
        val next = speedGovernor.sample(now, lastSpeed, state.mediaInfo.video?.frameRate, decodeFps, difference,
            state.isPrepared && state.isPlaying && !state.buffering && !state.videoOutputBlocked &&
                pausedSeekPosition == null && pausedSurfaceFramePosition == null,
            outputFps = outputFps, displayHz = displayRefreshRate) ?: return
        val selected = if (temporarySpeedActive) lastSpeed else requestedSpeed
        val position = state.positionMs
        if (applySpeed(next, resyncLowRate = false)) {
            _state.update { it.copy(speedAdjustment = PlaybackSpeedAdjustment(selected, next)) }
            // A new sustainable speed cannot erase an already accumulated offset.
            // Reuse the normal seek pipeline to align both outputs once.
            if (state.durationMs > 0 && position < state.durationMs - 1_000) seekTo(position)
            Log.i("PlayerManager", "Playback speed reduced for decoder pressure ($selected -> $next)")
        }
    }

    private fun updateDiagnosticsMonitoring() {
        if (!_preferences.value.showDiagnostics || currentRequest == null) {
            stopDiagnostics()
            return
        }
        if (diagnosticsJob?.isActive == true) return
        diagnosticsJob = scope.launch {
            val sampler = PlaybackDiagnosticSampler()
            while (currentRequest != null) {
                val metrics = _preferences.value.metrics
                val prepared = _state.value.isPrepared
                val fps = if (metrics.frameRate && prepared && player.videoWidth > 0) {
                    if (_state.value.isPlaying && !_state.value.buffering)
                        runCatching { player.videoOutputFramesPerSecond.coerceAtMost(displayRefreshRate) }.getOrNull() else 0f
                } else null
                val bytes = if (metrics.networkSpeed)
                    currentRequest?.networkByteCounter?.invoke() ?: httpProxy?.receivedBytes else null
                val cachedMs = if (metrics.cachedDuration && prepared) {
                    val videoMs = runCatching { player.videoCachedDuration }.getOrDefault(0L)
                    val audioMs = runCatching { player.audioCachedDuration }.getOrDefault(0L)
                    resolveCachedDurationMs(videoMs, audioMs)
                } else null
                _diagnostics.value = sampler.sample(
                    android.os.SystemClock.elapsedRealtime(),
                    bytes,
                    fps,
                    cachedMs
                )
                delay(1_000)
            }
        }
    }

    private fun stopPositionTicker() {
        updateDerived(isPlaying = false)
        positionTicker?.cancel()
        positionTicker = null
    }

    private fun updateDerived(isPlaying: Boolean = runCatching { player.isPlaying }.getOrDefault(false)) {
        val seekTarget = encryptedSeekTarget
        if (seekTarget != null && encryptedSeekInFlight == null && encryptedSeekRenderGate == null &&
            kotlin.math.abs(runCatching { player.currentPosition }.getOrDefault(-1) - seekTarget) < 1_000) {
            encryptedSeekTarget = null
        }
        val refreshingPosition = pausedSurfaceFramePosition
        val duration = runCatching { player.duration }.getOrDefault(_state.value.durationMs).coerceAtLeast(0L)
        // IJK's final clock can stop at the last packet, before the container's
        // reported duration. Actual EOF must leave the completed seekbar at 100%.
        val position = if (completionDelivered && duration > 0) duration
            else encryptedSeekTarget ?: refreshingPosition
            ?: pausedSeekPosition
            ?: runCatching { player.currentPosition }.getOrDefault(_state.value.positionMs).coerceAtLeast(0L)
        val totalBytes = runCatching { player.getTrafficStatisticByteCount() }.getOrDefault(0L).coerceAtLeast(0L)
        if (totalBytes >= lastNativeDownloadedBytes) {
            downloadedBytes.addAndGet(totalBytes - lastNativeDownloadedBytes)
        }
        lastNativeDownloadedBytes = totalBytes
        val decoder = if (_state.value.isPrepared) when (player.videoDecoder) {
            IjkMediaPlayer.FFP_PROPV_DECODER_MEDIACODEC -> VideoDecodeMode.HARDWARE
            IjkMediaPlayer.FFP_PROPV_DECODER_AVCODEC -> VideoDecodeMode.SOFTWARE
            else -> null
        } else null
        _state.update { it.copy(isPlaying = isPlaying && playWhenPrepared && refreshingPosition == null &&
            encryptedSeekRenderGate == null, positionMs = position, durationMs = duration,
            volume = volumeController.volume, videoDecodeMode = decoder,
            videoOutputBlocked = shouldBlockSeekVideo()) }
    }


    private fun parseSubtitle(bytes: ByteArray, mimeType: String): List<SubtitleCue> {
        if (bytes.isEmpty()) return emptyList()
        val text = bytes.toString(Charset.forName("UTF-8")).removePrefix("\uFEFF")
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split("\n\n")
        return blocks.mapNotNull { block ->
            val lines = block.lines().filter { it.isNotBlank() }
            val timingIndex = lines.indexOfFirst { it.contains(" --> ") }
            if (timingIndex < 0) return@mapNotNull null
            val times = lines[timingIndex].split(" --> ")
            if (times.size != 2) return@mapNotNull null
            val start = parseSubtitleTime(times[0]) ?: return@mapNotNull null
            val end = parseSubtitleTime(times[1].substringBefore(' ')) ?: return@mapNotNull null
            val cueText = lines.drop(timingIndex + 1).joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
            SubtitleCue(start, end, cueText)
        }
    }

    private fun parseSubtitleTime(value: String): Long? {
        val normalized = value.trim().replace(',', '.')
        val parts = normalized.split(':')
        if (parts.size !in 2..3) return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L
        return ((hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong())
    }

    fun release() {
        queue.clear()
        cancelSleepTimer()
        softwareOutputHolder = null
        encryptedSeekTarget = null
        encryptedSeekInFlight = null
        encryptedSeekRenderGate = null
        cancelPausedSurfaceFrame()
        pausedSeekPosition = null
        videoSurfaceLost = false
        restoringPausedSurface = false
        stopDiagnostics()
        clearManualSubtitles()
        currentRequest = null
        surfaceReady?.cancel()
        surfaceReady = null
        audioFocus.abandon()
        acceptNativeSubtitles = false
        clearVisibleSubtitles()
        stopPositionTicker()
        subtitleJob?.cancel()
        runCatching { player.release() }
        httpProxy?.close()
        httpProxy = null
        scope.cancel()
    }
}
