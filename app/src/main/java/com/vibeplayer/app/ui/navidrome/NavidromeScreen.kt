package com.vibeplayer.app.ui.navidrome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.vibeplayer.app.R
import com.vibeplayer.app.model.NavidromeItem
import com.vibeplayer.app.model.NavidromeItemKind
import com.vibeplayer.app.model.NavidromeSection
import com.vibeplayer.app.ui.components.AppMessageCard
import com.vibeplayer.app.ui.components.MediaAccent
import com.vibeplayer.app.ui.components.MediaInk
import com.vibeplayer.app.ui.components.navidromeAccentColor
import com.vibeplayer.app.ui.components.pressScale
import com.vibeplayer.app.ui.components.topEdgeInsets
import com.vibeplayer.app.ui.home.PosterTones
import java.io.File

/**
 * Navidrome music library screen mirroring QT's Apple-Music-inspired `NavidromePage`:
 * - Wide screens (>= 720dp): left sidebar ("资料库" + 6 rosy sections) + right content pane.
 * - Phones (< 720dp): compact top bar + horizontal rosy section pills + adaptive 2-column cover grid.
 * - Floating cover-tinted Mini Player that expands into full-screen `NavidromePlayerOverlay`.
 */
@Composable
fun NavidromeScreen(
    serverId: String,
    navController: NavController,
    viewModel: NavidromeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = navidromeAccentColor(darkTheme)
    val currentCoverFile = state.currentTrack?.coverId?.let { state.covers[it] }
    val coverTones = rememberCoverPalette(currentCoverFile)

    LaunchedEffect(serverId) { viewModel.open(serverId) }

    val handleBack: () -> Unit = {
        if (!viewModel.navigateBackInLibrary()) {
            navController.popBackStack()
        }
    }
    BackHandler(enabled = state.playerExpanded || state.canGoBackInLibrary || state.busy, onBack = handleBack)

    var searchQuery by remember(state.query) { mutableStateOf(state.query) }
    var searchFieldOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val screenWidth = maxWidth
        val isWide = screenWidth >= 720.dp
        val isCompactPhone = screenWidth < 460.dp

        if (isWide) {
            // Desktop / Tablet 2-pane layout matching Screenshot 1.
            Row(modifier = Modifier.fillMaxSize().topEdgeInsets()) {
                NavidromeSidebar(
                    selected = state.parentSection,
                    accent = accent,
                    darkTheme = darkTheme,
                    onBack = handleBack,
                    onSelect = { viewModel.browse(it) },
                    modifier = Modifier.width(204.dp).fillMaxHeight()
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    WideContentHeader(
                        title = stringResource(sectionTitleRes(state.section)),
                        busy = state.busy,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSubmitSearch = { viewModel.search(searchQuery) },
                        onClearSearch = {
                            searchQuery = ""
                            if (state.section == NavidromeSection.SEARCH) viewModel.browse(NavidromeSection.NEWEST)
                        },
                        onRefresh = viewModel::refresh
                    )
                    NavidromeContentBody(
                        state = state,
                        contentWidth = screenWidth - 205.dp,
                        isCompactPhone = false,
                        accent = accent,
                        darkTheme = darkTheme,
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        } else {
            // Mobile portrait layout: top header + horizontal section pills + adaptive grid/list.
            Column(modifier = Modifier.fillMaxSize().topEdgeInsets()) {
                PhoneContentHeader(
                    title = stringResource(sectionTitleRes(state.section)),
                    serverName = state.serverName,
                    busy = state.busy,
                    searchOpen = searchFieldOpen || state.section == NavidromeSection.SEARCH,
                    query = searchQuery,
                    onBack = handleBack,
                    onToggleSearch = {
                        if (searchFieldOpen && searchQuery.isBlank()) searchFieldOpen = false
                        else searchFieldOpen = !searchFieldOpen
                    },
                    onQueryChange = { searchQuery = it },
                    onSubmitSearch = { viewModel.search(searchQuery) },
                    onClearSearch = {
                        searchQuery = ""
                        searchFieldOpen = false
                        if (state.section == NavidromeSection.SEARCH) viewModel.browse(NavidromeSection.NEWEST)
                    },
                    onRefresh = viewModel::refresh
                )

                PhoneSectionPillBar(
                    selected = state.parentSection,
                    accent = accent,
                    darkTheme = darkTheme,
                    onSelect = { viewModel.browse(it) }
                )

                NavidromeContentBody(
                    state = state,
                    contentWidth = screenWidth,
                    isCompactPhone = isCompactPhone,
                    accent = accent,
                    darkTheme = darkTheme,
                    viewModel = viewModel,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }

        // Floating cover-tinted Mini Player when playing and collapsed.
        AnimatedVisibility(
            visible = state.playbackActive && !state.playerExpanded && state.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            state.currentTrack?.let { current ->
                NavidromeMiniPlayer(
                    track = current,
                    coverFile = currentCoverFile,
                    coverTones = coverTones,
                    isPlaying = state.isPlaying,
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    darkTheme = darkTheme,
                    onExpand = { viewModel.setPlayerExpanded(true) },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onNext = viewModel::playNext,
                    modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                )
            }
        }

        // Full-screen Now Playing audio player overlay.
        AnimatedVisibility(
            visible = state.playbackActive && state.playerExpanded && state.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it / 4 }, animationSpec = tween(260)) + fadeIn(tween(220)),
            exit = slideOutVertically(targetOffsetY = { it / 4 }, animationSpec = tween(200)) + fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            NavidromePlayerOverlay(
                state = state,
                coverTones = coverTones,
                onCollapse = { viewModel.setPlayerExpanded(false) },
                onStopAndExit = viewModel::stopPlayback,
                onTogglePlayPause = viewModel::togglePlayPause,
                onPrevious = viewModel::playPrevious,
                onNext = viewModel::playNext,
                onSeek = viewModel::seekTo,
                onVolumeChange = viewModel::setVolume,
                onSelectQueueTrack = viewModel::selectQueueTrack,
                onSetPlaybackMode = viewModel::setPlaybackMode,
                onToggleFavorite = viewModel::toggleFavorite,
                onLyricsVisibleChanged = viewModel::setLyricsVisible,
                onRetryLyrics = viewModel::retryLyrics,
                onSeekToLyric = viewModel::seekToLyric,
                onRequestCover = viewModel::requestCover
            )
        }

        if (state.needsSignIn) {
            NavidromeSignInPrompt(
                serverName = state.serverName,
                busy = state.busy,
                error = state.error,
                onDismiss = { navController.popBackStack() },
                onSignIn = viewModel::signInAndOpen
            )
        }
    }
}

@Composable
private fun NavidromeSidebar(
    selected: NavidromeSection,
    accent: Color,
    darkTheme: Boolean,
    onBack: () -> Unit,
    onSelect: (NavidromeSection) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.music_library),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        NavidromeSection.primarySections.forEach { section ->
            val chosen = section == selected
            val pillBg by animateColorAsState(
                targetValue = if (chosen) accent.copy(alpha = if (darkTheme) 0.20f else 0.12f) else Color.Transparent,
                animationSpec = tween(200),
                label = "navPillBg"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(pillBg)
                    .clickable { onSelect(section) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Icon(
                    imageVector = sectionIcon(section),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(sectionTitleRes(section)),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (chosen) accent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WideContentHeader(
    title: String,
    busy: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        PillSearchField(
            query = query,
            onQueryChange = onQueryChange,
            onSubmit = onSubmitSearch,
            onClear = onClearSearch,
            modifier = Modifier.width(260.dp)
        )
        IconButton(onClick = onRefresh, enabled = !busy) {
            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
        }
    }
}

@Composable
private fun PhoneContentHeader(
    title: String,
    serverName: String,
    busy: Boolean,
    searchOpen: Boolean,
    query: String,
    onBack: () -> Unit,
    onToggleSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onRefresh: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (serverName.isNotBlank()) {
                    Text(
                        text = serverName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            }
            IconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = stringResource(R.string.search)
                )
            }
            IconButton(onClick = onRefresh, enabled = !busy) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
            }
        }
        AnimatedVisibility(visible = searchOpen) {
            PillSearchField(
                query = query,
                onQueryChange = onQueryChange,
                onSubmit = onSubmitSearch,
                onClear = onClearSearch,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun PhoneSectionPillBar(
    selected: NavidromeSection,
    accent: Color,
    darkTheme: Boolean,
    onSelect: (NavidromeSection) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(NavidromeSection.primarySections, key = { it.key }) { section ->
            val chosen = section == selected
            val bg by animateColorAsState(
                targetValue = if (chosen) accent.copy(alpha = if (darkTheme) 0.22f else 0.13f)
                else MaterialTheme.colorScheme.surfaceContainerLow,
                animationSpec = tween(200),
                label = "phoneSectionPill"
            )
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .clickable { onSelect(section) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = sectionIcon(section),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = stringResource(sectionTitleRes(section)),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (chosen) accent else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun PillSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val fg = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.music_find),
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = { if (it.length <= 256) onQueryChange(it) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = fg),
                cursorBrush = SolidColor(fg),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    onSubmit()
                }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cancel),
                tint = muted,
                modifier = Modifier.size(18.dp).clickable(onClick = onClear)
            )
        }
    }
}

@Composable
private fun NavidromeContentBody(
    state: NavidromeUiState,
    contentWidth: Dp,
    isCompactPhone: Boolean,
    accent: Color,
    darkTheme: Boolean,
    viewModel: NavidromeViewModel,
    modifier: Modifier = Modifier
) {
    val gutter = if (isCompactPhone) 16.dp else 24.dp
    val gridColumns = computeMusicGridColumns(contentWidth - gutter * 2)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomExtra = (if (state.playbackActive && !state.playerExpanded) 104.dp else 28.dp) + navBottom
    val listState = rememberLazyListState()

    // Always start at the top when entering a section, opening an album/artist/playlist,
    // searching, or turning pages (avoids LazyColumn scroll-anchoring to bottom items).
    LaunchedEffect(state.pageVersion) {
        listState.scrollToItem(0)
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = gutter,
            end = gutter,
            top = 10.dp,
            bottom = bottomExtra
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (state.error != null) {
            item(key = "navidrome-error") {
                AppMessageCard(
                    message = state.error,
                    actionLabel = stringResource(R.string.message_retry),
                    onAction = viewModel::refresh,
                    onDismiss = viewModel::clearError
                )
            }
        }

        // Featured Hero Banner (on "现在就听" page 1 or Album/Artist/Playlist detail).
        state.heroItem?.let { hero ->
            item(key = "hero-${hero.id}-${state.section.key}") {
                LaunchedEffect(hero.coverId) {
                    if (hero.coverId.isNotBlank()) viewModel.requestCover(hero.coverId)
                }
                NavidromeHeroBanner(
                    hero = hero,
                    section = state.section,
                    isFeaturedHome = state.isFeaturedHome,
                    hasSongs = state.songs.isNotEmpty(),
                    coverFile = state.covers[hero.coverId],
                    isCompactPhone = isCompactPhone,
                    busy = state.busy,
                    onPrimaryPlay = {
                        if (state.isFeaturedHome) viewModel.openTile(hero, autoplay = true)
                        else viewModel.playFromCurrentSongs(0, shuffle = false)
                    },
                    onSecondaryAction = {
                        if (state.isFeaturedHome) viewModel.openTile(hero, autoplay = false)
                        else viewModel.playFromCurrentSongs(0, shuffle = true)
                    }
                )
            }
        }

        // "最近添加" subheading on featured Listen Now page.
        if (state.isFeaturedHome && state.gridTiles.isNotEmpty()) {
            item(key = "recent-heading") {
                Text(
                    text = stringResource(R.string.music_recent),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        // Square cover grid (Albums / Artists / Playlists).
        if (state.gridTiles.isNotEmpty()) {
            val rows = state.gridTiles.chunked(gridColumns)
            items(rows, key = { row -> "grid-${row.first().kind.key}-${row.first().id}" }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 14.dp else 18.dp)
                ) {
                    row.forEach { tile ->
                        LaunchedEffect(tile.coverId) {
                            if (tile.coverId.isNotBlank()) viewModel.requestCover(tile.coverId)
                        }
                        MusicTileCard(
                            item = tile,
                            coverFile = state.covers[tile.coverId],
                            onClick = { viewModel.openTile(tile, autoplay = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(gridColumns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // Tracks list header + song rows (Album / Playlist / Favorites / Search).
        if (state.songs.isNotEmpty()) {
            item(key = "tracks-header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${stringResource(R.string.music_tracks)}  ·  ${state.songs.size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.heroItem == null) {
                        OutlinedButton(
                            onClick = { viewModel.playFromCurrentSongs(0, shuffle = true) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.music_shuffle), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            itemsIndexed(state.songs, key = { idx, s -> "song-$idx-${s.id}" }) { index, song ->
                val isPlayingTrack = state.playbackActive && state.currentTrack?.id == song.id
                val showThumb = state.section != NavidromeSection.ALBUM
                if (showThumb) {
                    LaunchedEffect(song.coverId) {
                        if (song.coverId.isNotBlank()) viewModel.requestCover(song.coverId)
                    }
                }
                MusicSongRow(
                    index = index,
                    song = song,
                    coverFile = if (showThumb) state.covers[song.coverId] else null,
                    showCover = showThumb,
                    isPlaying = isPlayingTrack,
                    accent = accent,
                    darkTheme = darkTheme,
                    onClick = { viewModel.playFromCurrentSongs(index, shuffle = false) },
                    onToggleFavorite = { viewModel.toggleFavorite(song) }
                )
            }
        }

        // Empty state when nothing loaded and not busy.
        if (!state.busy && state.tiles.isEmpty() && state.songs.isEmpty() && state.error == null) {
            item(key = "empty-state") {
                Text(
                    text = stringResource(
                        if (state.section == NavidromeSection.SEARCH) R.string.music_no_results else R.string.music_empty
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp)
                )
            }
        }

        // Pagination footer when applicable.
        if (state.hasMore || state.pageNumber > 1) {
            item(key = "pagination") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { viewModel.changePage(-1) },
                        enabled = state.pageNumber > 1 && !state.busy,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.music_prev_page))
                    }
                    Text(
                        text = state.pageNumber.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { viewModel.changePage(1) },
                        enabled = state.hasMore && !state.busy,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.music_next_page))
                    }
                }
            }
        }
    }
}

/**
 * Dark plum-indigo featured hero card matching Screenshot 1:
 * soft cover background blend, square (or circular artist) cover on left,
 * rosy micro-label, bold white title, metadata, warm amber Play button + crisp white secondary button.
 */
@Composable
private fun NavidromeHeroBanner(
    hero: NavidromeItem,
    section: NavidromeSection,
    isFeaturedHome: Boolean,
    hasSongs: Boolean,
    coverFile: File?,
    isCompactPhone: Boolean,
    busy: Boolean,
    onPrimaryPlay: () -> Unit,
    onSecondaryAction: () -> Unit
) {
    val isArtist = section == NavidromeSection.ARTIST
    val coverSize = if (isCompactPhone) 104.dp else 164.dp
    val countText = if (hero.count > 0) {
        pluralStringResource(
            if (isArtist) R.plurals.music_album_count else R.plurals.music_track_count,
            hero.count,
            hero.count
        )
    } else ""
    val metaText = listOfNotNull(
        hero.artist.takeIf { it.isNotBlank() },
        hero.year.takeIf { it > 0 }?.toString(),
        hero.genre.takeIf { it.isNotBlank() },
        countText.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    0f to Color(0xFF512436),
                    1f to Color(0xFF231C31)
                )
            )
    ) {
        if (coverFile != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(coverFile)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.45f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color(0xDD151221),
                            0.65f to Color(0xAB17131E),
                            1f to Color(0x40101620)
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompactPhone) 16.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 14.dp else 22.dp)
        ) {
            MusicCoverArt(
                coverFile = coverFile,
                isArtist = isArtist,
                contentDescription = hero.name,
                modifier = Modifier.size(coverSize)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (isCompactPhone) 5.dp else 7.dp)
            ) {
                Text(
                    text = stringResource(if (isFeaturedHome) R.string.music_featured else sectionTitleRes(section)),
                    color = Color(0xFFFFBFCC),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )
                )
                Text(
                    text = hero.name,
                    color = Color.White,
                    style = (if (isCompactPhone) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
                        .copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        color = Color(0xE8FFFFFF),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isFeaturedHome || hasSongs) {
                    Spacer(Modifier.height(if (isCompactPhone) 4.dp else 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onPrimaryPlay,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MediaAccent,
                                contentColor = MediaInk
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.play),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Button(
                            onClick = onSecondaryAction,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF1A1B20)
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Text(
                                text = stringResource(if (isFeaturedHome) R.string.music_open_album else R.string.music_shuffle),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicTileCard(
    item: NavidromeItem,
    coverFile: File?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isArtist = item.kind == NavidromeItemKind.ARTIST
    val subtitle = when (item.kind) {
        NavidromeItemKind.ALBUM -> item.artist.ifBlank { stringResource(R.string.music_album) }
        NavidromeItemKind.ARTIST -> pluralStringResource(R.plurals.music_album_count, item.count, item.count)
        NavidromeItemKind.PLAYLIST -> pluralStringResource(R.plurals.music_track_count, item.count, item.count)
        NavidromeItemKind.SONG -> item.artist
    }

    Column(
        modifier = modifier
            .pressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        MusicCoverArt(
            coverFile = coverFile,
            isArtist = isArtist,
            contentDescription = item.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun MusicSongRow(
    index: Int,
    song: NavidromeItem,
    coverFile: File?,
    showCover: Boolean,
    isPlaying: Boolean,
    accent: Color,
    darkTheme: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val rowBg = if (isPlaying) accent.copy(alpha = if (darkTheme) 0.16f else 0.10f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            if (isPlaying) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (showCover) {
            MusicCoverArt(
                coverFile = coverFile,
                isArtist = false,
                contentDescription = song.name,
                cornerRadius = 8.dp,
                modifier = Modifier.size(44.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (isPlaying) accent else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = song.artist.ifBlank { song.album }
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (song.durationSec > 0) {
            Text(
                text = formatMusicTime(song.durationSec * 1000L),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (song.starred) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(if (song.starred) R.string.music_unstar else R.string.music_star),
                tint = if (song.starred) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * Floating cover-tinted Mini Player mirroring QT `WebDavAudioMiniPlayer`.
 */
@Composable
private fun NavidromeMiniPlayer(
    track: NavidromeItem,
    coverFile: File?,
    coverTones: PosterTones?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    darkTheme: Boolean,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceBase = MaterialTheme.colorScheme.surfaceContainerHigh
    val themed = coverTones?.forTheme(darkTheme)
    val leftTint by animateColorAsState(
        targetValue = themed?.left ?: surfaceBase,
        animationSpec = tween(520),
        label = "miniLeft"
    )
    val centerTint by animateColorAsState(
        targetValue = themed?.center ?: surfaceBase,
        animationSpec = tween(520),
        label = "miniCenter"
    )
    val rightTint by animateColorAsState(
        targetValue = themed?.right ?: surfaceBase,
        animationSpec = tween(520),
        label = "miniRight"
    )
    val cardLeft = lerp(surfaceBase, leftTint, if (darkTheme) 0.42f else 0.50f)
    val cardMid = lerp(surfaceBase, centerTint, if (darkTheme) 0.34f else 0.42f)
    val cardRight = lerp(surfaceBase, rightTint, if (darkTheme) 0.30f else 0.38f)
    val fg = MaterialTheme.colorScheme.onBackground
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Column(
        modifier = modifier
            .shadow(12.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black.copy(alpha = 0.25f))
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(0f to cardLeft, 0.5f to cardMid, 1f to cardRight))
            .border(1.dp, fg.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .clickable(onClick = onExpand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MusicCoverArt(
                coverFile = coverFile,
                isArtist = false,
                contentDescription = track.name,
                cornerRadius = 10.dp,
                modifier = Modifier.size(46.dp)
            )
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
                        color = fg.copy(alpha = 0.72f),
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
            IconButton(onClick = onNext) {
                Icon(
                    imageVector = Icons.Outlined.SkipNext,
                    contentDescription = null,
                    tint = fg
                )
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            color = fg.copy(alpha = 0.85f),
            trackColor = fg.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth().height(3.dp)
        )
    }
}

@Composable
private fun MusicCoverArt(
    coverFile: File?,
    isArtist: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val shape = if (isArtist) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        if (coverFile != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(coverFile)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (isArtist) Icons.Outlined.Person else Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun NavidromeSignInPrompt(
    serverName: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSignIn: (password: String, savePassword: Boolean) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(serverName.ifBlank { "Navidrome" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pwd,
                    onValueChange = { pwd = it },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = save, onCheckedChange = { save = it }, enabled = !busy)
                    Text(stringResource(R.string.save_password_auto_enter), style = MaterialTheme.typography.bodyMedium)
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = pwd.isNotBlank() && !busy, onClick = { onSignIn(pwd, save) }) {
                Text(stringResource(if (busy) R.string.services_signing_in else R.string.sign_in))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

internal fun computeMusicGridColumns(availableWidth: Dp): Int = when {
    availableWidth >= 1020.dp -> 6
    availableWidth >= 820.dp -> 5
    availableWidth >= 620.dp -> 4
    availableWidth >= 460.dp -> 3
    else -> 2
}

private fun sectionIcon(section: NavidromeSection): ImageVector = when (section) {
    NavidromeSection.NEWEST -> Icons.Outlined.Headphones
    NavidromeSection.FREQUENT -> Icons.Outlined.GraphicEq
    NavidromeSection.ALBUMS, NavidromeSection.ALBUM -> Icons.Outlined.Album
    NavidromeSection.ARTISTS, NavidromeSection.ARTIST -> Icons.Outlined.Person
    NavidromeSection.FAVORITES -> Icons.Outlined.FavoriteBorder
    NavidromeSection.PLAYLISTS, NavidromeSection.PLAYLIST -> Icons.AutoMirrored.Outlined.QueueMusic
    NavidromeSection.SEARCH -> Icons.Outlined.Search
}

private fun sectionTitleRes(section: NavidromeSection): Int = when (section) {
    NavidromeSection.NEWEST -> R.string.music_newest
    NavidromeSection.FREQUENT -> R.string.music_frequent
    NavidromeSection.ALBUMS -> R.string.music_albums
    NavidromeSection.ARTISTS -> R.string.music_artists
    NavidromeSection.FAVORITES -> R.string.music_favorites
    NavidromeSection.PLAYLISTS -> R.string.music_playlists
    NavidromeSection.SEARCH -> R.string.music_search
    NavidromeSection.ALBUM -> R.string.music_album
    NavidromeSection.ARTIST -> R.string.music_artist
    NavidromeSection.PLAYLIST -> R.string.music_playlist
}
