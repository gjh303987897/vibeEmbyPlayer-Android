package com.vibeplayer.app.ui.navidrome

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.vibeplayer.app.R
import com.vibeplayer.app.model.NavidromeItem
import com.vibeplayer.app.model.NavidromeLyricsState
import com.vibeplayer.app.model.NavidromePlaybackMode
import com.vibeplayer.app.ui.components.navidromeAccentColor
import com.vibeplayer.app.ui.components.pressScale
import com.vibeplayer.app.ui.components.topEdgeInsets
import com.vibeplayer.app.ui.home.PosterPaletteSampler
import com.vibeplayer.app.ui.home.PosterTones
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class AudioSidePanel { NONE, LYRICS, QUEUE }

/**
 * Full-screen Navidrome audio player mirroring QT's radial cover-tinted audio player,
 * synchronized/word-level lyrics, and frosted play queue panel, adapted for both
 * narrow portrait phones and wide landscape/tablet screens.
 */
@Composable
internal fun NavidromePlayerOverlay(
    state: NavidromeUiState,
    coverTones: PosterTones?,
    onCollapse: () -> Unit,
    onStopAndExit: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSelectQueueTrack: (Int) -> Unit,
    onSetPlaybackMode: (NavidromePlaybackMode) -> Unit,
    onToggleFavorite: (NavidromeItem) -> Unit,
    onLyricsVisibleChanged: (Boolean) -> Unit,
    onRetryLyrics: () -> Unit,
    onSeekToLyric: (Int) -> Unit,
    onRequestCover: (String) -> Unit
) {
    val track = state.currentTrack ?: return
    val themeBg = MaterialTheme.colorScheme.background
    val darkTheme = themeBg.luminance() < 0.5f
    val accent = navidromeAccentColor(darkTheme)
    val themedTones = coverTones?.forTheme(darkTheme)

    val leftTone by animateColorAsState(
        targetValue = themedTones?.left ?: themeBg,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "audioLeftTone"
    )
    val midTone by animateColorAsState(
        targetValue = themedTones?.center ?: themeBg,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "audioMidTone"
    )
    val rightTone by animateColorAsState(
        targetValue = themedTones?.right ?: themeBg,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "audioRightTone"
    )

    var activePanel by remember { mutableStateOf(AudioSidePanel.NONE) }
    LaunchedEffect(activePanel) {
        onLyricsVisibleChanged(activePanel == AudioSidePanel.LYRICS)
    }
    DisposableEffect(Unit) {
        onDispose { onLyricsVisibleChanged(false) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(themeBg)) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        val isWide = screenWidth >= 700.dp

        // Dreamy 4-glow radial cover backdrop mirroring QT `AudioBackdrop`.
        RadialCoverBackdrop(
            base = themeBg,
            leftTone = leftTone,
            midTone = midTone,
            rightTone = rightTone,
            darkTheme = darkTheme,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .topEdgeInsets()
                .navigationBarsPadding()
        ) {
            // Top bar: Back pill + server name on left; Lyrics / Queue / Exit pills on right.
            PlayerOverlayTopBar(
                serverName = state.serverName,
                activePanel = activePanel,
                darkTheme = darkTheme,
                onCollapse = onCollapse,
                onToggleLyrics = {
                    activePanel = if (activePanel == AudioSidePanel.LYRICS) AudioSidePanel.NONE else AudioSidePanel.LYRICS
                },
                onToggleQueue = {
                    activePanel = if (activePanel == AudioSidePanel.QUEUE) AudioSidePanel.NONE else AudioSidePanel.QUEUE
                },
                onStopAndExit = onStopAndExit
            )

            if (isWide) {
                // Tablet / Landscape: 2-column layout matching QT screenshots 2 & 3.
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(if (activePanel == AudioSidePanel.NONE) 1f else 0.92f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        MainCoverAndControls(
                            state = state,
                            track = track,
                            coverSize = (screenHeight * 0.44f).coerceIn(200.dp, 360.dp),
                            darkTheme = darkTheme,
                            accent = accent,
                            onTogglePlayPause = onTogglePlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeek,
                            onVolumeChange = onVolumeChange,
                            onToggleFavorite = { onToggleFavorite(track) },
                            modifier = Modifier.widthIn(max = 420.dp)
                        )
                    }

                    if (activePanel != AudioSidePanel.NONE) {
                        Box(
                            modifier = Modifier
                                .weight(1.08f)
                                .fillMaxHeight()
                        ) {
                            when (activePanel) {
                                AudioSidePanel.LYRICS -> SynchronizedLyricsPanel(
                                    state = state,
                                    darkTheme = darkTheme,
                                    onSeekToLyric = onSeekToLyric,
                                    onRetryLyrics = onRetryLyrics,
                                    modifier = Modifier.fillMaxSize()
                                )
                                AudioSidePanel.QUEUE -> PlayQueuePanel(
                                    state = state,
                                    darkTheme = darkTheme,
                                    accent = accent,
                                    onSelectTrack = onSelectQueueTrack,
                                    onSetMode = onSetPlaybackMode,
                                    onRequestCover = onRequestCover,
                                    modifier = Modifier.fillMaxSize()
                                )
                                AudioSidePanel.NONE -> Unit
                            }
                        }
                    }
                }
            } else {
                // Phone Portrait: dedicated single-column layouts for Cover, Lyrics, and Queue.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (activePanel) {
                        AudioSidePanel.NONE -> {
                            Spacer(Modifier.weight(0.5f))
                            MainCoverAndControls(
                                state = state,
                                track = track,
                                coverSize = minOf(screenWidth - 56.dp, screenHeight * 0.36f).coerceIn(190.dp, 320.dp),
                                darkTheme = darkTheme,
                                accent = accent,
                                onTogglePlayPause = onTogglePlayPause,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                onSeek = onSeek,
                                onVolumeChange = onVolumeChange,
                                onToggleFavorite = { onToggleFavorite(track) }
                            )
                            Spacer(Modifier.weight(0.7f))
                            PhonePlayerBottomBar(
                                playbackMode = state.playbackMode,
                                activePanel = activePanel,
                                darkTheme = darkTheme,
                                onCycleMode = {
                                    val modes = NavidromePlaybackMode.entries
                                    val next = modes[(modes.indexOf(state.playbackMode) + 1) % modes.size]
                                    onSetPlaybackMode(next)
                                },
                                onOpenLyrics = { activePanel = AudioSidePanel.LYRICS },
                                onOpenQueue = { activePanel = AudioSidePanel.QUEUE }
                            )
                        }
                        AudioSidePanel.LYRICS -> {
                            CompactNowPlayingHeader(
                                track = track,
                                coverFile = state.covers[track.coverId],
                                isPlaying = state.isPlaying,
                                onTogglePlayPause = onTogglePlayPause,
                                onBackToCover = { activePanel = AudioSidePanel.NONE }
                            )
                            Spacer(Modifier.height(8.dp))
                            SynchronizedLyricsPanel(
                                state = state,
                                darkTheme = darkTheme,
                                onSeekToLyric = onSeekToLyric,
                                onRetryLyrics = onRetryLyrics,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            CompactSeekRow(
                                positionMs = state.positionMs,
                                durationMs = state.durationMs,
                                darkTheme = darkTheme,
                                onSeek = onSeek
                            )
                        }
                        AudioSidePanel.QUEUE -> {
                            CompactNowPlayingHeader(
                                track = track,
                                coverFile = state.covers[track.coverId],
                                isPlaying = state.isPlaying,
                                onTogglePlayPause = onTogglePlayPause,
                                onBackToCover = { activePanel = AudioSidePanel.NONE }
                            )
                            Spacer(Modifier.height(10.dp))
                            PlayQueuePanel(
                                state = state,
                                darkTheme = darkTheme,
                                accent = accent,
                                onSelectTrack = onSelectQueueTrack,
                                onSetMode = onSetPlaybackMode,
                                onRequestCover = onRequestCover,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Radial 4-glow cover backdrop mirroring QT `AudioBackdrop` (`qml/Main.qml:6382–6420`).
 */
@Composable
internal fun RadialCoverBackdrop(
    base: Color,
    leftTone: Color,
    midTone: Color,
    rightTone: Color,
    darkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawRect(color = base)
        val w = size.width
        val h = size.height
        val maxDim = maxOf(w, h).coerceAtLeast(1f)
        fun glow(fx: Float, fy: Float, rFactor: Float, tone: Color, strength: Float) {
            val center = Offset(w * fx, h * fy)
            val radius = maxDim * rFactor
            drawCircle(
                brush = Brush.radialGradient(
                    0f to tone.copy(alpha = strength),
                    0.48f to tone.copy(alpha = strength * 0.63f),
                    1f to tone.copy(alpha = 0f),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }
        glow(0.03f, 0.06f, 0.78f, leftTone, if (darkTheme) 0.46f else 0.72f)
        glow(0.55f, 0.02f, 0.65f, midTone, if (darkTheme) 0.40f else 0.56f)
        glow(0.98f, 0.62f, 0.76f, rightTone, if (darkTheme) 0.32f else 0.58f)
        glow(0.28f, 1.05f, 0.62f, midTone, if (darkTheme) 0.16f else 0.28f)
    }
}

@Composable
private fun PlayerOverlayTopBar(
    serverName: String,
    activePanel: AudioSidePanel,
    darkTheme: Boolean,
    onCollapse: () -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onStopAndExit: () -> Unit
) {
    val pillBg = if (darkTheme) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.68f)
    val pillActiveBg = if (darkTheme) Color.White else Color(0xFF1A1B20)
    val pillFg = MaterialTheme.colorScheme.onBackground
    val pillActiveFg = if (darkTheme) Color(0xFF141519) else Color.White

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(pillBg)
                .clickable(onClick = onCollapse),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = pillFg,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = serverName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = pillFg.copy(alpha = 0.84f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        val lyricsActive = activePanel == AudioSidePanel.LYRICS
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (lyricsActive) pillActiveBg else pillBg)
                .clickable(onClick = onToggleLyrics),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = stringResource(R.string.music_lyrics),
                tint = if (lyricsActive) pillActiveFg else pillFg,
                modifier = Modifier.size(19.dp)
            )
        }

        val queueActive = activePanel == AudioSidePanel.QUEUE
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (queueActive) pillActiveBg else pillBg)
                .clickable(onClick = onToggleQueue),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                contentDescription = stringResource(R.string.music_queue),
                tint = if (queueActive) pillActiveFg else pillFg,
                modifier = Modifier.size(20.dp)
            )
        }

        Box(
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(pillBg)
                .clickable(onClick = onStopAndExit)
                .padding(horizontal = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.music_exit_player),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = pillFg
            )
        }
    }
}

@Composable
private fun MainCoverAndControls(
    state: NavidromeUiState,
    track: NavidromeItem,
    coverSize: Dp,
    darkTheme: Boolean,
    accent: Color,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coverFile = state.covers[track.coverId]
    val fg = MaterialTheme.colorScheme.onBackground
    val muted = fg.copy(alpha = 0.65f)
    val metadata = listOfNotNull(
        track.artist.takeIf { it.isNotBlank() },
        track.album.takeIf { it.isNotBlank() },
        track.genre.takeIf { it.isNotBlank() },
        track.year.takeIf { it > 0 }?.toString()
    ).joinToString(" · ")

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Large shadowed rounded album cover matching QT screenshots 2 & 3.
        Box(
            modifier = Modifier
                .size(coverSize)
                .shadow(
                    elevation = 20.dp,
                    shape = RoundedCornerShape(18.dp),
                    ambientColor = Color.Black.copy(alpha = 0.30f),
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (coverFile != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(coverFile)
                        .crossfade(true)
                        .build(),
                    contentDescription = track.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = muted,
                    modifier = Modifier.size(coverSize * 0.28f)
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = track.name,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (track.starred) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = stringResource(if (track.starred) R.string.music_unstar else R.string.music_star),
                    tint = if (track.starred) accent else muted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (metadata.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = metadata,
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(14.dp))

        CompactSeekRow(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            darkTheme = darkTheme,
            onSeek = onSeek
        )

        Spacer(Modifier.height(6.dp))

        // Transport row: Previous | Big Solid Circle Play/Pause | Next
        val primaryCircleBg = if (darkTheme) Color.White else Color(0xFF191B20)
        val primaryCircleFg = if (darkTheme) Color(0xFF141519) else Color.White
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            IconButton(
                onClick = onPrevious,
                enabled = state.queue.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.SkipPrevious,
                    contentDescription = null,
                    tint = fg.copy(alpha = 0.85f),
                    modifier = Modifier.size(32.dp)
                )
            }

            val playInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(primaryCircleBg)
                    .pressScale(playInteraction)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = LocalIndication.current,
                        onClick = onTogglePlayPause
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (state.buffering && !state.isPlaying) {
                    CircularProgressIndicator(
                        color = primaryCircleFg,
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(26.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = stringResource(if (state.isPlaying) R.string.pause else R.string.play),
                        tint = primaryCircleFg,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            IconButton(
                onClick = onNext,
                enabled = state.queue.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.SkipNext,
                    contentDescription = null,
                    tint = fg.copy(alpha = 0.85f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Volume row matching screenshots 2 & 3.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeDown,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.size(18.dp)
            )
            Slider(
                value = state.volume.coerceIn(0f, 1f),
                onValueChange = onVolumeChange,
                colors = SliderDefaults.colors(
                    thumbColor = fg,
                    activeTrackColor = fg.copy(alpha = 0.82f),
                    inactiveTrackColor = fg.copy(alpha = 0.18f)
                ),
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun CompactSeekRow(
    positionMs: Long,
    durationMs: Long,
    darkTheme: Boolean,
    onSeek: (Long) -> Unit
) {
    val fg = MaterialTheme.colorScheme.onBackground
    val muted = fg.copy(alpha = 0.62f)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction else {
        if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            enabled = durationMs > 0L,
            onValueChange = {
                dragging = true
                dragFraction = it
            },
            onValueChangeFinished = {
                if (durationMs > 0L) onSeek((dragFraction * durationMs).toLong())
                dragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = fg,
                activeTrackColor = fg.copy(alpha = if (darkTheme) 0.90f else 0.82f),
                inactiveTrackColor = fg.copy(alpha = 0.18f)
            ),
            modifier = Modifier.fillMaxWidth().height(28.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val shownPos = if (dragging && durationMs > 0L) (dragFraction * durationMs).toLong() else positionMs
            Text(text = formatMusicTime(shownPos), style = MaterialTheme.typography.labelSmall, color = muted)
            Text(text = formatMusicTime(durationMs), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

@Composable
private fun CompactNowPlayingHeader(
    track: NavidromeItem,
    coverFile: File?,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onBackToCover: () -> Unit
) {
    val fg = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(fg.copy(alpha = 0.08f))
            .clickable(onClick = onBackToCover)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (coverFile != null) {
                AsyncImage(
                    model = coverFile,
                    contentDescription = track.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = fg.copy(alpha = 0.6f))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (track.artist.isNotBlank()) {
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = fg.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onTogglePlayPause) {
            Icon(
                imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                tint = fg
            )
        }
    }
}

@Composable
private fun PhonePlayerBottomBar(
    playbackMode: NavidromePlaybackMode,
    activePanel: AudioSidePanel,
    darkTheme: Boolean,
    onCycleMode: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val fg = MaterialTheme.colorScheme.onBackground
    val pillBg = if (darkTheme) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.56f)
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(pillBg)
                .clickable(onClick = onOpenLyrics)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Text(stringResource(R.string.music_lyrics), style = MaterialTheme.typography.labelMedium, color = fg)
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(pillBg)
                .clickable(onClick = onCycleMode)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(playbackModeIcon(playbackMode), contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Text(stringResource(playbackModeLabelRes(playbackMode)), style = MaterialTheme.typography.labelMedium, color = fg)
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(pillBg)
                .clickable(onClick = onOpenQueue)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Text(stringResource(R.string.music_queue), style = MaterialTheme.typography.labelMedium, color = fg)
        }
    }
}

/**
 * Frosted play queue card mirroring Screenshot 2.
 */
@Composable
private fun PlayQueuePanel(
    state: NavidromeUiState,
    darkTheme: Boolean,
    accent: Color,
    onSelectTrack: (Int) -> Unit,
    onSetMode: (NavidromePlaybackMode) -> Unit,
    onRequestCover: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cardBg = if (darkTheme) Color(0xCC181B22) else Color.White.copy(alpha = 0.72f)
    val fg = MaterialTheme.colorScheme.onBackground
    val muted = fg.copy(alpha = 0.62f)
    val listState = rememberLazyListState()

    LaunchedEffect(state.queueIndex) {
        if (state.queueIndex in state.queue.indices) {
            listState.animateScrollToItem((state.queueIndex - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(cardBg)
            .border(1.dp, fg.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.music_queue),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = fg,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = pluralStringResource(R.plurals.music_track_count, state.queue.size, state.queue.size),
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(state.queue, key = { idx, item -> "$idx-${item.id}" }) { index, item ->
                val isCurrent = index == state.queueIndex
                LaunchedEffect(item.coverId) {
                    if (item.coverId.isNotBlank() && !state.covers.containsKey(item.coverId)) {
                        onRequestCover(item.coverId)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isCurrent) fg.copy(alpha = if (darkTheme) 0.14f else 0.09f) else Color.Transparent)
                        .clickable { onSelectTrack(index) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        val file = state.covers[item.coverId]
                        if (file != null) {
                            AsyncImage(
                                model = file,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
                        }
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isCurrent) accent else fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.artist.isNotBlank()) {
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (item.durationSec > 0) {
                        Text(
                            text = formatMusicTime(item.durationSec * 1000L),
                            style = MaterialTheme.typography.labelSmall,
                            color = muted
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = fg.copy(alpha = 0.08f))

        // Bottom playback mode footer matching Screenshot 2.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(playbackModeLabelRes(state.playbackMode)),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = muted,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    NavidromePlaybackMode.SEQUENTIAL,
                    NavidromePlaybackMode.SHUFFLE,
                    NavidromePlaybackMode.REPEAT_ALL,
                    NavidromePlaybackMode.REPEAT_ONE
                ).forEach { mode ->
                    val selected = state.playbackMode == mode
                    val activeBg = if (darkTheme) Color.White else Color(0xFF1A1B20)
                    val activeFg = if (darkTheme) Color(0xFF141519) else Color.White
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) activeBg else fg.copy(alpha = 0.07f))
                            .clickable { onSetMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = playbackModeIcon(mode),
                            contentDescription = stringResource(playbackModeLabelRes(mode)),
                            tint = if (selected) activeFg else fg.copy(alpha = 0.78f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Synchronized & word-level karaoke lyrics view mirroring Screenshot 3 and QT `AudioLyrics`.
 * - Active line highlights boldly; timed cues animate word-by-word progress.
 * - Tap any timed line to seek (preserves pause state, holds line within 300ms packet window).
 * - Manual scroll pauses auto-follow for 4.5s and shows "回到当前歌词".
 */
@Composable
private fun SynchronizedLyricsPanel(
    state: NavidromeUiState,
    darkTheme: Boolean,
    onSeekToLyric: (Int) -> Unit,
    onRetryLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg = MaterialTheme.colorScheme.onBackground
    val lyrics = state.lyrics
    val timed = state.lyricsState == NavidromeLyricsState.TIMED
    val listState = rememberLazyListState()
    var browsing by remember { mutableStateOf(false) }
    var soughtLine by remember(state.currentTrack?.id) { mutableIntStateOf(-1) }
    var soughtTimeMs by remember(state.currentTrack?.id) { mutableLongStateOf(-1L) }

    val holdSought = soughtLine >= 0 && soughtTimeMs >= 0L &&
        state.positionMs in (soughtTimeMs - 300L) until soughtTimeMs
    val activeLine = when {
        !timed -> -1
        holdSought -> soughtLine
        else -> lyrics.lineAt(state.positionMs)
    }

    LaunchedEffect(state.positionMs, soughtLine, soughtTimeMs) {
        if (soughtLine >= 0 && (state.positionMs >= soughtTimeMs + 50L || state.positionMs < soughtTimeMs - 300L)) {
            soughtLine = -1
            soughtTimeMs = -1L
        }
    }

    // Track manual scrolling and resume following after 4.5 seconds of idle.
    LaunchedEffect(listState.isScrollInProgress, timed) {
        if (!timed) {
            browsing = false
            return@LaunchedEffect
        }
        if (listState.isScrollInProgress) {
            browsing = true
        } else if (browsing) {
            delay(4_500L)
            browsing = false
        }
    }

    // Smoothly scroll the active lyric into the upper-third focal band.
    LaunchedEffect(activeLine, browsing, timed) {
        if (timed && !browsing && activeLine >= 0) {
            val targetIndex = (activeLine - 2).coerceAtLeast(0)
            listState.animateScrollToItem(targetIndex)
        }
    }

    Box(modifier = modifier) {
        if (state.lyricsState == NavidromeLyricsState.TIMED || state.lyricsState == NavidromeLyricsState.PLAIN) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 64.dp, bottom = 120.dp, start = 8.dp, end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.14f to Color.Black,
                                0.86f to Color.Black,
                                1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                itemsIndexed(lyrics.lines) { index, lineText ->
                    val isActive = timed && index == activeLine
                    val interactive = timed && lineText.isNotEmpty()
                    val targetAlpha = when {
                        isActive -> 1f
                        !timed || browsing -> 0.80f
                        index < activeLine -> 0.36f
                        else -> 0.54f
                    }
                    val alpha by animateFloatAsState(targetAlpha, tween(240), label = "lyricAlpha")
                    val scale by animateFloatAsState(
                        targetValue = if (isActive || !timed) 1f else 0.95f,
                        animationSpec = tween(300, easing = FastOutSlowInEasing),
                        label = "lyricScale"
                    )
                    val sungLen = if (isActive) lyrics.sungLength(index, state.positionMs) else -1
                    val displayed = lineText.ifEmpty { if (timed) "•••" else " " }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .then(
                                if (interactive) {
                                    Modifier.clickable {
                                        browsing = false
                                        soughtLine = index
                                        soughtTimeMs = lyrics.timeMsAt(index)
                                        onSeekToLyric(index)
                                    }
                                } else Modifier
                            )
                            .padding(horizontal = 12.dp, vertical = if (timed) 11.dp else 7.dp)
                    ) {
                        if (sungLen >= 0) {
                            val clamped = sungLen.coerceIn(0, displayed.length)
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = fg)) {
                                        append(displayed.substring(0, clamped))
                                    }
                                    withStyle(SpanStyle(color = fg.copy(alpha = 0.45f))) {
                                        append(displayed.substring(clamped))
                                    }
                                },
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 34.sp
                                ),
                                modifier = Modifier.graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                }
                            )
                        } else {
                            Text(
                                text = displayed,
                                color = fg.copy(alpha = alpha),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 34.sp
                                ),
                                modifier = Modifier.graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = browsing && timed,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
            ) {
                Button(
                    onClick = { browsing = false },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (darkTheme) Color.White else Color(0xFF1A1B20),
                        contentColor = if (darkTheme) Color(0xFF141519) else Color.White
                    )
                ) {
                    Text(stringResource(R.string.music_follow_lyrics), style = MaterialTheme.typography.labelLarge)
                }
            }
        } else {
            // Loading / Empty / Error state centered cleanly.
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.lyricsState == NavidromeLyricsState.LOADING) {
                    CircularProgressIndicator(color = fg.copy(alpha = 0.7f), modifier = Modifier.size(32.dp))
                } else {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = null,
                        tint = fg.copy(alpha = 0.52f),
                        modifier = Modifier.size(40.dp)
                    )
                }
                Text(
                    text = stringResource(
                        when (state.lyricsState) {
                            NavidromeLyricsState.EMPTY -> R.string.music_lyrics_empty
                            NavidromeLyricsState.ERROR -> R.string.music_lyrics_error
                            else -> R.string.music_lyrics_loading
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = fg.copy(alpha = 0.85f)
                )
                if (state.lyricsState == NavidromeLyricsState.ERROR) {
                    Button(onClick = onRetryLyrics, shape = CircleShape) {
                        Text(stringResource(R.string.message_retry))
                    }
                }
            }
        }
    }
}

/** Samples a cached local cover art file on [Dispatchers.Default] for the radial backdrop & mini player. */
@Composable
internal fun rememberCoverPalette(coverFile: File?): PosterTones? {
    val key = coverFile?.absolutePath.orEmpty()
    var tones by remember(key) {
        mutableStateOf(PosterPaletteSampler.cached(key))
    }
    LaunchedEffect(key) {
        if (key.isBlank()) {
            tones = null
            return@LaunchedEffect
        }
        PosterPaletteSampler.cached(key)?.let {
            tones = it
            return@LaunchedEffect
        }
        val sampled = withContext(Dispatchers.Default) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bmp = BitmapFactory.decodeFile(key, opts) ?: return@runCatching null
                try {
                    PosterPaletteSampler.sampleBitmap(bmp)
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
        }
        if (sampled != null) {
            PosterPaletteSampler.putCached(key, sampled)
            tones = sampled
        }
    }
    return tones
}

internal fun playbackModeIcon(mode: NavidromePlaybackMode) = when (mode) {
    NavidromePlaybackMode.SEQUENTIAL -> Icons.AutoMirrored.Outlined.ArrowForward
    NavidromePlaybackMode.SHUFFLE -> Icons.Outlined.Shuffle
    NavidromePlaybackMode.REPEAT_ALL -> Icons.Outlined.Repeat
    NavidromePlaybackMode.REPEAT_ONE -> Icons.Outlined.RepeatOne
}

internal fun playbackModeLabelRes(mode: NavidromePlaybackMode): Int = when (mode) {
    NavidromePlaybackMode.SEQUENTIAL -> R.string.music_mode_sequential
    NavidromePlaybackMode.SHUFFLE -> R.string.music_mode_shuffle
    NavidromePlaybackMode.REPEAT_ALL -> R.string.music_mode_repeat_all
    NavidromePlaybackMode.REPEAT_ONE -> R.string.music_mode_repeat_one
}

internal fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
