package com.vibeplayer.app.ui.navidrome

import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
    var lastSidePanel by remember { mutableStateOf(AudioSidePanel.LYRICS) }
    LaunchedEffect(activePanel) {
        if (activePanel != AudioSidePanel.NONE) lastSidePanel = activePanel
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
                // Tablet / Landscape: 2-column layout with smooth side-panel reveal & cross-slide.
                val panelOpen = activePanel != AudioSidePanel.NONE
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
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

                    AnimatedVisibility(
                        visible = panelOpen,
                        enter = expandHorizontally(
                            expandFrom = Alignment.End,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) + slideInHorizontally(
                            initialOffsetX = { it / 4 },
                            animationSpec = tween(320, easing = FastOutSlowInEasing)
                        ) + fadeIn(tween(260)),
                        exit = shrinkHorizontally(
                            shrinkTowards = Alignment.End,
                            animationSpec = tween(260, easing = FastOutSlowInEasing)
                        ) + slideOutHorizontally(
                            targetOffsetX = { it / 4 },
                            animationSpec = tween(240, easing = FastOutSlowInEasing)
                        ) + fadeOut(tween(180))
                    ) {
                        val sideWidth = ((screenWidth - 84.dp) * 0.52f).coerceIn(320.dp, 540.dp)
                        Box(
                            modifier = Modifier
                                .padding(start = 28.dp)
                                .width(sideWidth)
                                .fillMaxHeight()
                        ) {
                            AnimatedContent(
                                targetState = lastSidePanel,
                                transitionSpec = {
                                    val dir = if (targetState == AudioSidePanel.QUEUE) 1 else -1
                                    (slideInHorizontally(
                                        initialOffsetX = { dir * (it / 5) },
                                        animationSpec = tween(300, easing = FastOutSlowInEasing)
                                    ) + fadeIn(tween(260)) + scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = tween(280, easing = FastOutSlowInEasing)
                                    )) togetherWith (slideOutHorizontally(
                                        targetOffsetX = { -dir * (it / 6) },
                                        animationSpec = tween(220, easing = FastOutSlowInEasing)
                                    ) + fadeOut(tween(180)) + scaleOut(
                                        targetScale = 0.97f,
                                        animationSpec = tween(200)
                                    ))
                                },
                                label = "wideSidePanelSwitch"
                            ) { panel ->
                                when (panel) {
                                    AudioSidePanel.LYRICS -> SynchronizedLyricsPanel(
                                        state = state,
                                        darkTheme = darkTheme,
                                        isWide = true,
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
                }
            } else {
                // Phone Portrait: animated transitions between Cover, Lyrics, and Queue.
                AnimatedContent(
                    targetState = activePanel,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    transitionSpec = {
                        val enterSpring = spring<androidx.compose.ui.unit.IntOffset>(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                        when {
                            // Opening Lyrics or Queue from Cover: glide upward + fade + slight scale-in
                            initialState == AudioSidePanel.NONE -> {
                                (slideInVertically(initialOffsetY = { it / 6 }, animationSpec = enterSpring) +
                                    fadeIn(tween(260)) +
                                    scaleIn(initialScale = 0.96f, animationSpec = tween(280, easing = FastOutSlowInEasing))) togetherWith
                                    (slideOutVertically(targetOffsetY = { -it / 12 }, animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                                        fadeOut(tween(180)) +
                                        scaleOut(targetScale = 0.94f, animationSpec = tween(220)))
                            }
                            // Returning from Lyrics or Queue back to Cover: glide back down + cover blooms in
                            targetState == AudioSidePanel.NONE -> {
                                (slideInVertically(initialOffsetY = { -it / 12 }, animationSpec = enterSpring) +
                                    fadeIn(tween(260)) +
                                    scaleIn(initialScale = 0.94f, animationSpec = tween(280, easing = FastOutSlowInEasing))) togetherWith
                                    (slideOutVertically(targetOffsetY = { it / 6 }, animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                                        fadeOut(tween(180)) +
                                        scaleOut(targetScale = 0.96f, animationSpec = tween(220)))
                            }
                            // Switching directly between Lyrics <-> Queue: smooth horizontal slide
                            else -> {
                                val dir = if (targetState == AudioSidePanel.QUEUE) 1 else -1
                                (slideInHorizontally(initialOffsetX = { dir * (it / 4) }, animationSpec = enterSpring) +
                                    fadeIn(tween(240))) togetherWith
                                    (slideOutHorizontally(targetOffsetX = { -dir * (it / 5) }, animationSpec = tween(200, easing = FastOutSlowInEasing)) +
                                        fadeOut(tween(160)))
                            }
                        }
                    },
                    label = "phonePlayerPanelSwitch"
                ) { panel ->
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        when (panel) {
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
                                    isWide = false,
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
        val lyricsBg by animateColorAsState(
            targetValue = if (lyricsActive) pillActiveBg else pillBg,
            animationSpec = tween(220),
            label = "lyricsPillBg"
        )
        val lyricsFg by animateColorAsState(
            targetValue = if (lyricsActive) pillActiveFg else pillFg,
            animationSpec = tween(220),
            label = "lyricsPillFg"
        )
        val lyricsInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(38.dp)
                .pressScale(lyricsInteraction)
                .clip(RoundedCornerShape(11.dp))
                .background(lyricsBg)
                .clickable(
                    interactionSource = lyricsInteraction,
                    indication = LocalIndication.current,
                    onClick = onToggleLyrics
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = stringResource(R.string.music_lyrics),
                tint = lyricsFg,
                modifier = Modifier.size(19.dp)
            )
        }

        val queueActive = activePanel == AudioSidePanel.QUEUE
        val queueBg by animateColorAsState(
            targetValue = if (queueActive) pillActiveBg else pillBg,
            animationSpec = tween(220),
            label = "queuePillBg"
        )
        val queueFg by animateColorAsState(
            targetValue = if (queueActive) pillActiveFg else pillFg,
            animationSpec = tween(220),
            label = "queuePillFg"
        )
        val queueInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(38.dp)
                .pressScale(queueInteraction)
                .clip(RoundedCornerShape(11.dp))
                .background(queueBg)
                .clickable(
                    interactionSource = queueInteraction,
                    indication = LocalIndication.current,
                    onClick = onToggleQueue
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                contentDescription = stringResource(R.string.music_queue),
                tint = queueFg,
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
        // Large shadowed rounded album cover matching QT screenshots 2 & 3,
        // subtly breathing when playing vs paused.
        val coverScale by animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0.94f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "coverPlayScale"
        )
        Box(
            modifier = Modifier
                .size(coverSize)
                .graphicsLayer {
                    scaleX = coverScale
                    scaleY = coverScale
                }
                .shadow(
                    elevation = if (state.isPlaying) 22.dp else 12.dp,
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
    val lyricsIx = remember { MutableInteractionSource() }
    val modeIx = remember { MutableInteractionSource() }
    val queueIx = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .pressScale(lyricsIx)
                .clip(CircleShape)
                .background(pillBg)
                .clickable(interactionSource = lyricsIx, indication = LocalIndication.current, onClick = onOpenLyrics)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Text(stringResource(R.string.music_lyrics), style = MaterialTheme.typography.labelMedium, color = fg)
        }
        Row(
            modifier = Modifier
                .pressScale(modeIx)
                .clip(CircleShape)
                .background(pillBg)
                .clickable(interactionSource = modeIx, indication = LocalIndication.current, onClick = onCycleMode)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(playbackModeIcon(playbackMode), contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Text(stringResource(playbackModeLabelRes(playbackMode)), style = MaterialTheme.typography.labelMedium, color = fg)
        }
        Row(
            modifier = Modifier
                .pressScale(queueIx)
                .clip(CircleShape)
                .background(pillBg)
                .clickable(interactionSource = queueIx, indication = LocalIndication.current, onClick = onOpenQueue)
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
                val rowBg by animateColorAsState(
                    targetValue = if (isCurrent) fg.copy(alpha = if (darkTheme) 0.14f else 0.09f) else Color.Transparent,
                    animationSpec = tween(220),
                    label = "queueRowBg"
                )
                LaunchedEffect(item.coverId) {
                    if (item.coverId.isNotBlank() && !state.covers.containsKey(item.coverId)) {
                        onRequestCover(item.coverId)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(rowBg)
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
                    val modeBg by animateColorAsState(
                        targetValue = if (selected) activeBg else fg.copy(alpha = 0.07f),
                        animationSpec = tween(200),
                        label = "modeBtnBg"
                    )
                    val modeFg by animateColorAsState(
                        targetValue = if (selected) activeFg else fg.copy(alpha = 0.78f),
                        animationSpec = tween(200),
                        label = "modeBtnFg"
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(modeBg)
                            .clickable { onSetMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = playbackModeIcon(mode),
                            contentDescription = stringResource(playbackModeLabelRes(mode)),
                            tint = modeFg,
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
 * - Smoothly auto-follows playback into the upper-third focal band (only user drags pause follow).
 * - Active line pops with pure ink, larger scale, extra-bold weight, and subtle highlight glow;
 *   inactive lines soften with distance-graduated opacity and real Gaussian blur (虚化).
 * - Tap any timed line to seek (preserves pause state, holds line within 300ms packet window).
 * - Manual scroll unblurs all lines for readability and resumes following after 4.5s or button tap.
 */
@Composable
private fun SynchronizedLyricsPanel(
    state: NavidromeUiState,
    darkTheme: Boolean,
    isWide: Boolean,
    onSeekToLyric: (Int) -> Unit,
    onRetryLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg = MaterialTheme.colorScheme.onBackground
    val activeInk = if (darkTheme) Color.White else Color(0xFF0E1016)
    val lyrics = state.lyrics
    val timed = state.lyricsState == NavidromeLyricsState.TIMED
    val listState = rememberLazyListState()
    var browsing by remember(state.currentTrack?.id) { mutableStateOf(false) }
    var manualScrollTick by remember { mutableIntStateOf(0) }
    var soughtLine by remember(state.currentTrack?.id) { mutableIntStateOf(-1) }
    var soughtTimeMs by remember(state.currentTrack?.id) { mutableLongStateOf(-1L) }

    // Smoothly interpolate playback position between player ticks for crisp line & word-level sync.
    var smoothPositionMs by remember(state.currentTrack?.id) { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(state.positionMs, state.isPlaying, state.buffering, timed) {
        smoothPositionMs = state.positionMs
        if (!timed || !state.isPlaying || state.buffering) return@LaunchedEffect
        val basePos = state.positionMs
        val baseReal = SystemClock.elapsedRealtime()
        while (true) {
            delay(50L)
            val delta = (SystemClock.elapsedRealtime() - baseReal).coerceAtMost(550L)
            val next = basePos + delta
            smoothPositionMs = if (state.durationMs > 0L) next.coerceAtMost(state.durationMs) else next
        }
    }

    val holdSought = soughtLine >= 0 && soughtTimeMs >= 0L &&
        smoothPositionMs in (soughtTimeMs - 300L) until soughtTimeMs
    val activeLine = when {
        !timed -> -1
        holdSought -> soughtLine
        else -> lyrics.lineAt(smoothPositionMs)
    }

    LaunchedEffect(smoothPositionMs, soughtLine, soughtTimeMs) {
        if (soughtLine >= 0 && (smoothPositionMs >= soughtTimeMs + 50L || smoothPositionMs < soughtTimeMs - 300L)) {
            soughtLine = -1
            soughtTimeMs = -1L
        }
    }

    // Detect ONLY user manual input (touch drag / wheel), never programmatic animateScrollToItem.
    val latestTimed by rememberUpdatedState(timed)
    val userScrollDetector = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && latestTimed) {
                    browsing = true
                    manualScrollTick++
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState, timed) {
        if (!timed) {
            browsing = false
            return@LaunchedEffect
        }
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                browsing = true
                manualScrollTick++
            }
        }
    }
    LaunchedEffect(browsing, manualScrollTick, listState.isScrollInProgress, timed) {
        if (!timed) {
            browsing = false
            return@LaunchedEffect
        }
        if (browsing && !listState.isScrollInProgress) {
            delay(4_500L)
            browsing = false
        }
    }

    // Smoothly auto-follow the active lyric into the upper-third focal band (mirrors QT focusY).
    var didInitialFollow by remember(state.currentTrack?.id, timed, lyrics) { mutableStateOf(false) }
    LaunchedEffect(activeLine, browsing, timed, lyrics) {
        if (!timed || browsing || lyrics.lines.isEmpty()) return@LaunchedEffect
        val targetIndex = activeLine.coerceIn(0, lyrics.lines.lastIndex)
        if (!didInitialFollow) {
            listState.scrollToItem(targetIndex, scrollOffset = 0)
            didInitialFollow = true
        } else {
            listState.animateScrollToItem(targetIndex, scrollOffset = 0)
        }
    }

    val fontSize = if (isWide) 30.sp else 25.sp
    val lineHeight = if (isWide) 42.sp else 35.sp

    BoxWithConstraints(modifier = modifier) {
        val viewportHeight = maxHeight
        val topFocusPad = if (timed) (viewportHeight * 0.28f).coerceIn(56.dp, 220.dp) else 20.dp
        val bottomFocusPad = if (timed) (viewportHeight - topFocusPad).coerceAtLeast(140.dp) else 80.dp

        if (state.lyricsState == NavidromeLyricsState.TIMED || state.lyricsState == NavidromeLyricsState.PLAIN) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    top = topFocusPad,
                    bottom = bottomFocusPad,
                    start = 8.dp,
                    end = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(if (timed) 10.dp else 6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(userScrollDetector)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.16f to Color.Black,
                                0.82f to Color.Black,
                                1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                itemsIndexed(lyrics.lines) { index, lineText ->
                    val isActive = timed && index == activeLine
                    val interactive = timed && lineText.isNotEmpty()
                    val focusIndex = if (activeLine >= 0) activeLine else 0
                    val distance = kotlin.math.abs(index - focusIndex)
                    val shouldBlur = timed && !browsing && !isActive

                    val targetAlpha = when {
                        isActive -> 1f
                        !timed || browsing -> 0.84f
                        activeLine < 0 -> when (distance) {
                            0 -> 0.54f
                            1 -> 0.38f
                            else -> 0.22f
                        }
                        index < activeLine -> when (distance) {
                            1 -> 0.26f
                            2 -> 0.18f
                            else -> 0.12f
                        }
                        else -> when (distance) {
                            1 -> 0.42f
                            2 -> 0.28f
                            else -> 0.16f
                        }
                    }
                    val targetScale = when {
                        isActive -> 1.04f
                        !timed || browsing -> 0.98f
                        distance == 1 -> 0.91f
                        else -> 0.87f
                    }
                    val targetBlur = when {
                        !shouldBlur -> 0.dp
                        distance <= 1 -> 1.8.dp
                        distance == 2 -> 3.0.dp
                        else -> 4.2.dp
                    }

                    val alpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                        label = "lyricAlpha"
                    )
                    val scale by animateFloatAsState(
                        targetValue = targetScale,
                        animationSpec = tween(340, easing = FastOutSlowInEasing),
                        label = "lyricScale"
                    )
                    val blurRadius by animateDpAsState(
                        targetValue = targetBlur,
                        animationSpec = tween(320, easing = FastOutSlowInEasing),
                        label = "lyricBlur"
                    )
                    val activePillBg by animateColorAsState(
                        targetValue = if (isActive) {
                            activeInk.copy(alpha = if (darkTheme) 0.11f else 0.06f)
                        } else Color.Transparent,
                        animationSpec = tween(280),
                        label = "lyricActivePill"
                    )

                    val sungLen = if (isActive) lyrics.sungLength(index, smoothPositionMs) else -1
                    val displayed = lineText.ifEmpty { if (timed) "•••" else " " }

                    // On Android < 12 where RenderEffect blur is unavailable, emulate soft defocus
                    // with a diffused shadow on inactive lines; on active lines add a crisp glow.
                    val textShadow = when {
                        isActive -> Shadow(
                            color = activeInk.copy(alpha = if (darkTheme) 0.34f else 0.12f),
                            blurRadius = 16f
                        )
                        shouldBlur && Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> Shadow(
                            color = activeInk.copy(alpha = alpha * 0.65f),
                            blurRadius = 12f
                        )
                        else -> null
                    }
                    val lyricTextStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                        shadow = textShadow
                    )
                    val blurMod = if (blurRadius > 0.1.dp) {
                        Modifier.blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                    } else Modifier

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(activePillBg)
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
                            .padding(horizontal = 14.dp, vertical = if (timed) 11.dp else 7.dp)
                    ) {
                        if (sungLen >= 0) {
                            val clamped = sungLen.coerceIn(0, displayed.length)
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = activeInk)) {
                                        append(displayed.substring(0, clamped))
                                    }
                                    withStyle(SpanStyle(color = activeInk.copy(alpha = 0.34f))) {
                                        append(displayed.substring(clamped))
                                    }
                                },
                                style = lyricTextStyle,
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                            )
                        } else {
                            val renderedAlpha = if (shouldBlur && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                                alpha * 0.82f
                            } else alpha
                            Text(
                                text = displayed,
                                color = activeInk.copy(alpha = renderedAlpha),
                                style = lyricTextStyle,
                                modifier = Modifier
                                    .then(blurMod)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = browsing && timed,
                enter = slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(220)) + fadeIn(tween(200)),
                exit = slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(180)) + fadeOut(tween(160)),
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
