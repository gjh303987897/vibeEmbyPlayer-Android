package com.vibeplayer.app.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.vibeplayer.app.R
import com.vibeplayer.app.model.HomeLayout
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.model.MediaLibrary
import com.vibeplayer.app.model.ServiceType
import com.vibeplayer.app.ui.components.AppMessageCard
import com.vibeplayer.app.ui.components.HeroToolbarPill
import com.vibeplayer.app.ui.components.MediaAccent
import com.vibeplayer.app.ui.components.MediaActionButton
import com.vibeplayer.app.ui.components.ServiceBrandGlyph
import com.vibeplayer.app.ui.components.WatchProgressBar
import com.vibeplayer.app.ui.components.pressScale
import com.vibeplayer.app.ui.components.serviceBrandColor
import com.vibeplayer.app.ui.components.topEdgeInsets
import com.vibeplayer.app.ui.navigation.Routes
import com.vibeplayer.app.util.seasonEpisodeText
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Emby / Jellyfin server home screen.
 *
 * Trendy layout mirrors the Qt desktop client's cinematic poster-driven home
 * (floating translucent toolbar pills, full-bleed hero with 3-zone sampled
 * atmosphere background, warm amber accent actions/indicators, 16:9 continue
 * watching rail with watched progress, and 16:9 server-artwork library rail),
 * adapted responsively for narrow phones, landscape phones, and tablets.
 */
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val homeLayout by viewModel.homeLayout.collectAsState()

    if (homeLayout == HomeLayout.TRENDY) {
        TrendyMediaHome(
            state = state,
            onBack = { navController.popBackStack() },
            onSearch = { navController.navigate(Routes.search(state.serverId)) },
            onRefresh = viewModel::load,
            onOpenDetails = { item -> navController.navigate(Routes.details(state.serverId, item.id)) },
            onOpenLibrary = { lib -> navController.navigate(Routes.library(state.serverId, lib.id)) }
        )
    } else {
        TraditionalMediaHome(
            state = state,
            onBack = { navController.popBackStack() },
            onSearch = { navController.navigate(Routes.search(state.serverId)) },
            onRefresh = viewModel::load,
            onOpenDetails = { item -> navController.navigate(Routes.details(state.serverId, item.id)) },
            onOpenLibrary = { lib -> navController.navigate(Routes.library(state.serverId, lib.id)) }
        )
    }
}

@Composable
private fun TrendyMediaHome(
    state: HomeUiState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    onOpenLibrary: (MediaLibrary) -> Unit
) {
    val themeBg = MaterialTheme.colorScheme.background
    val darkTheme = themeBg.luminance() < 0.5f
    val featuredItems = remember(state.suggestedSeries, state.continueWatching) {
        state.suggestedSeries.ifEmpty { state.continueWatching }.take(HERO_MAX_DOTS)
    }
    val tonesByUrl = remember { mutableStateMapOf<String, PosterTones>() }
    var activeHeroIndex by remember { mutableIntStateOf(0) }
    val activeItem = featuredItems.getOrNull(activeHeroIndex.coerceIn(0, (featuredItems.size - 1).coerceAtLeast(0)))
    val activeArtworkUrl = activeItem?.let(::heroArtworkUrl).orEmpty()
    val rawTones = tonesByUrl[activeArtworkUrl] ?: PosterPaletteSampler.cached(activeArtworkUrl)
    val themedTones = rawTones?.forTheme(darkTheme)

    val leftTint by animateColorAsState(
        targetValue = themedTones?.left ?: themeBg,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "homeLeftTint"
    )
    val centerTint by animateColorAsState(
        targetValue = themedTones?.center ?: themeBg,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "homeCenterTint"
    )
    val rightTint by animateColorAsState(
        targetValue = themedTones?.right ?: themeBg,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "homeRightTint"
    )
    val edgeOverlayAlpha = if (darkTheme) 0.68f else 0.20f
    val edgeLeft = lerp(leftTint, themeBg, edgeOverlayAlpha)
    val edgeCenter = lerp(centerTint, themeBg, edgeOverlayAlpha)
    val edgeRight = lerp(rightTint, themeBg, edgeOverlayAlpha)

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(themeBg)) {
        val isCompactWidth = maxWidth < 600.dp
        val isNarrowPhone = maxWidth < 400.dp
        val gutter = if (isCompactWidth) 16.dp else 28.dp
        val heroHeight = computeTrendyHeroHeight(
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            hasFeatured = featuredItems.isNotEmpty()
        )
        val railCardWidth = computeRailCardWidth(maxWidth = maxWidth, gutter = gutter)
        val initialLoading = state.loading &&
            state.libraries.isEmpty() &&
            state.continueWatching.isEmpty() &&
            state.suggestedSeries.isEmpty()

        // Three-zone poster atmosphere wash behind the scrollable rails, mirroring QT PosterAtmosphere.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to leftTint,
                        0.5f to centerTint,
                        1f to rightTint
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to themeBg.copy(alpha = edgeOverlayAlpha),
                        0.45f to themeBg.copy(alpha = if (darkTheme) 0.72f else 0.34f),
                        0.76f to themeBg.copy(alpha = if (darkTheme) 0.88f else 0.72f),
                        1f to themeBg
                    )
                )
        )

        if (initialLoading) {
            CircularProgressIndicator(
                color = MediaAccent,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                item(key = "hero") {
                    TrendyHeroSection(
                        items = featuredItems,
                        serverName = state.serverName,
                        heroHeight = heroHeight,
                        gutter = gutter,
                        isCompactWidth = isCompactWidth,
                        darkTheme = darkTheme,
                        leftTint = leftTint,
                        edgeLeft = edgeLeft,
                        edgeCenter = edgeCenter,
                        edgeRight = edgeRight,
                        onActiveIndexChanged = { activeHeroIndex = it },
                        onPaletteSampled = { url, tones -> tonesByUrl[url] = tones },
                        onOpenDetails = onOpenDetails
                    )
                }

                if (state.continueWatching.isNotEmpty()) {
                    item(key = "continue-header") {
                        SectionTitleRow(
                            title = stringResource(R.string.continue_watching),
                            count = state.continueWatching.size,
                            gutter = gutter,
                            topPadding = 6.dp
                        )
                    }
                    item(key = "continue-rail") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = gutter),
                            horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 12.dp else 16.dp)
                        ) {
                            items(state.continueWatching, key = { it.id }) { item ->
                                ContinueWatchingLandscapeCard(
                                    item = item,
                                    cardWidth = railCardWidth,
                                    onClick = { onOpenDetails(item) }
                                )
                            }
                        }
                    }
                }

                if (state.libraries.isNotEmpty()) {
                    item(key = "libraries-header") {
                        SectionTitleRow(
                            title = stringResource(R.string.libraries),
                            count = state.libraries.size,
                            gutter = gutter,
                            topPadding = 24.dp
                        )
                    }
                    item(key = "libraries-rail") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = gutter),
                            horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 12.dp else 16.dp)
                        ) {
                            items(state.libraries, key = { it.id }) { library ->
                                LibraryArtworkCard(
                                    library = library,
                                    serviceType = state.serviceType,
                                    modifier = Modifier.width(railCardWidth),
                                    onClick = { onOpenLibrary(library) }
                                )
                            }
                        }
                    }
                }

                val homeError = state.error
                if (homeError != null) {
                    item(key = "home-error") {
                        AppMessageCard(
                            message = homeError,
                            modifier = Modifier.padding(horizontal = gutter, vertical = 16.dp),
                            actionLabel = stringResource(R.string.message_retry),
                            onAction = onRefresh
                        )
                    }
                }

                if (state.error == null &&
                    state.continueWatching.isEmpty() &&
                    state.libraries.isEmpty() &&
                    state.suggestedSeries.isEmpty()
                ) {
                    item(key = "home-empty") {
                        Text(
                            text = stringResource(R.string.home_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = gutter, vertical = 20.dp)
                        )
                    }
                }

                item(key = "nav-bottom-spacer") {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }

        // Floating translucent toolbar over hero artwork (clears status bar & cutouts).
        TrendyFloatingTopBar(
            serverName = state.serverName,
            serviceType = state.serviceType,
            refreshing = state.loading && !initialLoading,
            gutter = gutter,
            isNarrowPhone = isNarrowPhone,
            onBack = onBack,
            onSearch = onSearch,
            onRefresh = onRefresh,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun TrendyFloatingTopBar(
    serverName: String,
    serviceType: ServiceType,
    refreshing: Boolean,
    gutter: Dp,
    isNarrowPhone: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val searchLabel = stringResource(R.string.search)
    val refreshLabel = stringResource(R.string.refresh)
    // Keep text pills compact on narrow phones when English labels are longer.
    val showRefreshText = !isNarrowPhone || refreshLabel.length <= 3
    val showSearchText = !isNarrowPhone || searchLabel.length <= 4

    Row(
        modifier = modifier
            .fillMaxWidth()
            .topEdgeInsets()
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HeroToolbarPill(
            onClick = onBack,
            contentDescriptionText = stringResource(R.string.back),
            horizontalPadding = 12.dp,
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 220.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            ServiceBrandGlyph(serviceType = serviceType, modifier = Modifier.size(20.dp))
            Text(
                text = serverName.ifBlank { serviceType.displayName },
                color = Color.White,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.weight(1f))

        HeroToolbarPill(
            onClick = onSearch,
            contentDescriptionText = searchLabel,
            horizontalPadding = if (showSearchText) 13.dp else 11.dp
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            if (showSearchText) {
                Text(
                    text = searchLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1
                )
            }
        }

        HeroToolbarPill(
            onClick = onRefresh,
            enabled = !refreshing,
            contentDescriptionText = refreshLabel,
            horizontalPadding = if (showRefreshText) 13.dp else 11.dp
        ) {
            if (refreshing) {
                CircularProgressIndicator(
                    color = MediaAccent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (showRefreshText) {
                Text(
                    text = refreshLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TrendyHeroSection(
    items: List<MediaItem>,
    serverName: String,
    heroHeight: Dp,
    gutter: Dp,
    isCompactWidth: Boolean,
    darkTheme: Boolean,
    leftTint: Color,
    edgeLeft: Color,
    edgeCenter: Color,
    edgeRight: Color,
    onActiveIndexChanged: (Int) -> Unit,
    onPaletteSampled: (String, PosterTones) -> Unit,
    onOpenDetails: (MediaItem) -> Unit
) {
    val count = items.size
    if (count == 0) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xCC0C0D11),
                        0.65f to Color(0x880C0D11),
                        1f to edgeCenter
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.topEdgeInsets().padding(horizontal = gutter, vertical = 24.dp)
            ) {
                Text(
                    text = serverName,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        return
    }

    val pagerState = rememberPagerState { count }
    val scope = rememberCoroutineScope()
    val shadowTint = heroShadowTint(leftTint)

    LaunchedEffect(count) {
        if (pagerState.currentPage >= count) pagerState.scrollToPage(0)
    }
    LaunchedEffect(pagerState.currentPage) {
        onActiveIndexChanged(pagerState.currentPage)
    }

    // 10-second idle auto-advance, matching QT's featuredTimer (pauses while dragging).
    LaunchedEffect(count) {
        if (count < 2) return@LaunchedEffect
        var elapsed = 0L
        var settledPage = pagerState.currentPage
        while (isActive) {
            delay(HERO_TICK_MS)
            if (pagerState.isScrollInProgress) continue
            val page = pagerState.currentPage
            if (page != settledPage) {
                settledPage = page
                elapsed = 0L
            }
            elapsed += HERO_TICK_MS
            if (elapsed < HERO_AUTO_ADVANCE_MS) continue
            elapsed = 0L
            val next = (settledPage + 1) % count
            settledPage = next
            pagerState.animateScrollToPage(next)
        }
    }

    Box(modifier = Modifier.fillMaxWidth().height(heroHeight)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = count > 1
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val artworkUrl = heroArtworkUrl(item)
            val distance = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                .absoluteValue.coerceIn(0f, 1f)
            val settled = 1f - distance

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onOpenDetails(item) }
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(artworkUrl.takeIf { it.isNotBlank() })
                        .apply {
                            if (item.imageToken.isNotBlank()) addHeader("X-Emby-Token", item.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        if (artworkUrl.isNotBlank() && PosterPaletteSampler.cached(artworkUrl) == null) {
                            scope.launch {
                                val tones = withContext(Dispatchers.Default) {
                                    PosterPaletteSampler.sampleDrawable(artworkUrl, success.result.drawable)
                                }
                                if (tones != null) onPaletteSampled(artworkUrl, tones)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val zoom = lerp(1.045f, 1f, settled)
                            scaleX = zoom
                            scaleY = zoom
                            alpha = lerp(0.55f, 1f, settled)
                        }
                )
            }
        }

        // 1. Horizontal left-to-right tinted readability scrim (matches QT Main.qml 5184–5192).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to shadowTint.copy(alpha = if (isCompactWidth) 0.72f else 0.90f),
                        0.45f to shadowTint.copy(alpha = if (isCompactWidth) 0.36f else 0.56f),
                        0.92f to Color.Transparent
                    )
                )
        )

        // 2. Top-to-bottom readability scrim (clears floating pills + bottom caption).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x8A0C0D11),
                        0.28f to Color(0x140C0D11),
                        0.58f to shadowTint.copy(alpha = 0.42f),
                        1f to shadowTint.copy(alpha = 0.76f)
                    )
                )
        )

        // 3. Bottom 3-zone atmospheric fade matching QT poster-fade.frag so the
        //    hero artwork dissolves seamlessly into the horizontal wash below.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(heroHeight * 0.44f)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to edgeLeft,
                            0.5f to edgeCenter,
                            1f to edgeRight
                        )
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.Black.copy(alpha = 0.35f),
                            0.78f to Color.Black.copy(alpha = 0.88f),
                            1f to Color.Black
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        )

        // Hero metadata & action overlay.
        val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = gutter, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier.then(
                    if (isCompactWidth) Modifier.fillMaxWidth()
                    else Modifier.fillMaxWidth(0.56f).widthIn(max = 560.dp)
                ),
                verticalArrangement = Arrangement.spacedBy(if (isCompactWidth) 6.dp else 10.dp)
            ) {
                HeroTitles(item = currentItem, isCompactWidth = isCompactWidth)
                HeroMetaRow(item = currentItem)
                HeroOverview(item = currentItem, maxLines = if (isCompactWidth) 2 else 3)
            }

            Spacer(Modifier.height(if (isCompactWidth) 12.dp else 16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaActionButton(
                    text = stringResource(R.string.view_details),
                    onClick = { onOpenDetails(currentItem) }
                )

                if (count > 1) {
                    HeroPageDots(
                        count = count,
                        currentPage = pagerState.currentPage,
                        darkTheme = darkTheme,
                        onSelect = { target ->
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPageDots(
    count: Int,
    currentPage: Int,
    darkTheme: Boolean,
    onSelect: (Int) -> Unit
) {
    val dotCount = count.coerceAtMost(HERO_MAX_DOTS)
    Row(
        modifier = Modifier
            .then(
                if (!darkTheme) {
                    Modifier
                        .clip(CircleShape)
                        .background(Color(0x750C0D11))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                } else {
                    Modifier.padding(vertical = 4.dp)
                }
            ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(dotCount) { dot ->
            val selected = dot == currentPage
            val width by animateDpAsState(
                targetValue = if (selected) 22.dp else 6.dp,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "heroDotWidth"
            )
            val color by animateColorAsState(
                targetValue = if (selected) MediaAccent else Color(0xAAFFFFFF),
                animationSpec = tween(240),
                label = "heroDotColor"
            )
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onSelect(dot) }
            )
        }
    }
}

@Composable
private fun HeroTitles(item: MediaItem, isCompactWidth: Boolean) {
    val seriesName = item.seriesName.takeIf { it.isNotBlank() }
    val title = seriesName ?: item.name.takeIf { it.isNotBlank() }
    val episodeSubtitle = if (seriesName != null) {
        item.name.takeIf { it.isNotBlank() && it != seriesName }
    } else null
    val titleShadow = Shadow(
        color = Color.Black.copy(alpha = 0.55f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    )

    title?.let {
        Text(
            text = it,
            style = (if (isCompactWidth) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall)
                .copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    shadow = titleShadow
                ),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
    episodeSubtitle?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, shadow = titleShadow),
            color = Color(0xFFEDF1F6),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroMetaRow(item: MediaItem) {
    val seasonEp = seasonEpisodeText(item)
    val hasAny = item.communityRating.isNotBlank() ||
        item.productionYear.isNotBlank() ||
        item.officialRating.isNotBlank() ||
        item.runTime.isNotBlank() ||
        seasonEp.isNotBlank()
    if (!hasAny) return

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (item.communityRating.isNotBlank()) {
            Text(
                text = "★ ${item.communityRating}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MediaAccent
            )
        }
        if (item.productionYear.isNotBlank()) {
            Text(
                text = item.productionYear,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE7EBF1)
            )
        }
        if (item.officialRating.isNotBlank()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0x33000000))
                    .border(1.dp, Color(0x80FFFFFF), RoundedCornerShape(5.dp))
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            ) {
                Text(
                    text = item.officialRating,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color(0xFFE7EBF1)
                )
            }
        }
        if (item.runTime.isNotBlank()) {
            Text(
                text = item.runTime,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE7EBF1)
            )
        }
        if (seasonEp.isNotBlank()) {
            Text(
                text = seasonEp,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE7EBF1)
            )
        }
    }
}

@Composable
private fun HeroOverview(item: MediaItem, maxLines: Int) {
    val overview = item.overview.trim().takeIf { it.isNotEmpty() } ?: return
    Text(
        text = overview,
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
        color = Color(0xFFE0E1E5),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun SectionTitleRow(
    title: String,
    count: Int,
    gutter: Dp,
    topPadding: Dp = 12.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = gutter, end = gutter, top = topPadding, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 16:9 landscape continue-watching card matching QT's `ContinueWatchingCard`:
 * rounded artwork, bottom dark gradient with "Watched X%" label and warm amber
 * progress bar, followed by bold title and episode/metadata subtitle below.
 */
@Composable
private fun ContinueWatchingLandscapeCard(
    item: MediaItem,
    cardWidth: Dp,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val artworkUrl = continueLandscapeArtworkUrl(item)
    val watched = percentWatched(item)
    val primaryTitle = item.seriesName.takeIf { it.isNotBlank() } ?: item.name
    val subtitle = continueSubtitle(item)

    Column(
        modifier = Modifier
            .width(cardWidth)
            .pressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            if (artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(artworkUrl)
                        .apply {
                            if (item.imageToken.isNotBlank()) addHeader("X-Emby-Token", item.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = primaryTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                FallbackArtworkPlaceholder(label = primaryTitle, icon = Icons.Outlined.Movie)
            }

            // Bottom gradient scrim for progress text and bar legibility.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.32f to Color(0x73000000),
                            1f to Color(0xE8000000)
                        )
                    )
            )

            if (watched != null) {
                Text(
                    text = stringResource(R.string.watched_percent, watched),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(color = Color(0xCC000000), offset = Offset(0f, 1f), blurRadius = 3f)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 16.dp)
                )
                WatchProgressBar(
                    percentage = item.playedPercentage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(7.dp))
        Text(
            text = primaryTitle,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 16:9 server-artwork library card matching QT's `LibraryCard`:
 * rounded artwork with optional item-count pill badge and bold title underneath.
 */
@Composable
private fun LibraryArtworkCard(
    library: MediaLibrary,
    serviceType: ServiceType,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val brandTint = serviceBrandColor(serviceType)
    val categoryIcon = when (library.collectionType.lowercase()) {
        "movies" -> Icons.Outlined.Movie
        "tvshows" -> Icons.Outlined.Tv
        "music" -> Icons.Outlined.MusicNote
        else -> Icons.Outlined.VideoLibrary
    }

    Column(
        modifier = modifier
            .pressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            brandTint.copy(alpha = 0.28f),
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    )
                )
        ) {
            if (library.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(library.imageUrl)
                        .apply {
                            if (library.imageToken.isNotBlank()) addHeader("X-Emby-Token", library.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = library.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                FallbackArtworkPlaceholder(label = library.name, icon = categoryIcon)
            }

            if (library.childCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(9.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = library.childCount.toString(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = library.name,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TraditionalMediaHome(
    state: HomeUiState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    onOpenLibrary: (MediaLibrary) -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ServiceBrandGlyph(serviceType = state.serviceType, modifier = Modifier.size(20.dp))
                        Text(state.serverName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.search))
                    }
                    IconButton(onClick = onRefresh, enabled = !state.loading) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val gutter = if (maxWidth < 600.dp) 16.dp else 24.dp
            val libraryColumns = when {
                maxWidth >= 900.dp -> 4
                maxWidth >= 600.dp -> 3
                else -> 2
            }
            when {
                state.loading && state.libraries.isEmpty() && state.continueWatching.isEmpty() -> {
                    CircularProgressIndicator(
                        color = MediaAccent,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 28.dp)
                    ) {
                        if (state.continueWatching.isNotEmpty()) {
                            item {
                                SectionTitleRow(
                                    title = stringResource(R.string.continue_watching),
                                    count = state.continueWatching.size,
                                    gutter = gutter,
                                    topPadding = 12.dp
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = gutter),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(state.continueWatching, key = { it.id }) { item ->
                                        TraditionalContinueCard(
                                            item = item,
                                            onClick = { onOpenDetails(item) }
                                        )
                                    }
                                }
                            }
                        }

                        if (state.libraries.isNotEmpty()) {
                            item {
                                SectionTitleRow(
                                    title = stringResource(R.string.libraries),
                                    count = state.libraries.size,
                                    gutter = gutter,
                                    topPadding = 20.dp
                                )
                            }
                            items(state.libraries.chunked(libraryColumns)) { row ->
                                Row(
                                    modifier = Modifier
                                        .animateItem()
                                        .fillMaxWidth()
                                        .padding(horizontal = gutter, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    row.forEach { library ->
                                        LibraryArtworkCard(
                                            library = library,
                                            serviceType = state.serviceType,
                                            modifier = Modifier.weight(1f),
                                            onClick = { onOpenLibrary(library) }
                                        )
                                    }
                                    repeat(libraryColumns - row.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        val homeError = state.error
                        if (homeError != null) {
                            item {
                                AppMessageCard(
                                    message = homeError,
                                    modifier = Modifier.padding(horizontal = gutter, vertical = 12.dp),
                                    actionLabel = stringResource(R.string.message_retry),
                                    onAction = onRefresh
                                )
                            }
                        }

                        if (state.error == null &&
                            state.continueWatching.isEmpty() &&
                            state.libraries.isEmpty() &&
                            state.suggestedSeries.isEmpty()
                        ) {
                            item {
                                Text(
                                    text = stringResource(R.string.home_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(gutter)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Portrait continue-watching card for Traditional layout, mirroring QT TraditionalContinueWatchingCard. */
@Composable
private fun TraditionalContinueCard(
    item: MediaItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val artworkUrl = item.seriesImageUrl.ifBlank { item.imageUrl }
    val title = item.seriesName.ifBlank { item.name }
    val subtitle = continueSubtitle(item)
    val watched = percentWatched(item)

    Box(
        modifier = Modifier
            .width(148.dp)
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(artworkUrl)
                    .apply {
                        if (item.imageToken.isNotBlank()) addHeader("X-Emby-Token", item.imageToken)
                    }
                    .crossfade(true)
                    .build(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            FallbackArtworkPlaceholder(label = title, icon = Icons.Outlined.Movie)
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(126.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.36f to Color(0xA6000000),
                        1f to Color(0xEB000000)
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color(0xFFD8E1EE),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (watched != null) {
                Text(
                    text = stringResource(R.string.watched_percent, watched),
                    color = Color(0xFFC0CADA),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                WatchProgressBar(percentage = item.playedPercentage)
            }
        }
    }
}

@Composable
private fun FallbackArtworkPlaceholder(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(34.dp)
        )
    }
}

internal fun computeTrendyHeroHeight(
    maxWidth: Dp,
    maxHeight: Dp,
    hasFeatured: Boolean
): Dp {
    if (!hasFeatured) return 220.dp
    return if (maxWidth < 600.dp) {
        (maxHeight * 0.54f).coerceIn(390.dp, 490.dp)
    } else {
        (maxHeight * 0.58f).coerceIn(330.dp, 540.dp)
    }
}

internal fun computeRailCardWidth(maxWidth: Dp, gutter: Dp): Dp {
    val usable = (maxWidth - gutter * 2).coerceAtLeast(220.dp)
    return if (maxWidth < 600.dp) {
        (usable * 0.74f).coerceIn(220.dp, 286.dp)
    } else {
        val spacing = 16.dp
        val columns = (((usable + spacing) / 276.dp).roundToInt()).coerceIn(2, 4)
        ((usable - spacing * (columns - 1)) / columns).coerceIn(220.dp, 310.dp)
    }
}

internal fun heroArtworkUrl(item: MediaItem): String =
    item.backdropImageUrl.ifBlank { item.seriesImageUrl.ifBlank { item.imageUrl } }

internal fun continueLandscapeArtworkUrl(item: MediaItem): String =
    item.backdropImageUrl.ifBlank { item.imageUrl.ifBlank { item.seriesImageUrl } }

internal fun continueSubtitle(item: MediaItem): String {
    val se = seasonEpisodeText(item)
    val isEpisode = item.seriesName.isNotBlank() && item.name.isNotBlank() && item.name != item.seriesName
    val detail = if (isEpisode) item.name else listOf(item.productionYear, item.runTime)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    return listOf(se, detail).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Whole percent watched, or null when there is no progress to report. */
internal fun percentWatched(item: MediaItem): Int? =
    item.playedPercentage.takeIf { it > 0.0 && it < 100.0 }?.roundToInt()?.coerceAtLeast(1)

/** Poster auto-advance interval matching QT's 10-second timer. */
private const val HERO_AUTO_ADVANCE_MS = 10_000L

/** Idle countdown resolution for the home hero carousel. */
private const val HERO_TICK_MS = 250L

/** Maximum featured dots shown in the hero indicator, matching QT. */
private const val HERO_MAX_DOTS = 8
