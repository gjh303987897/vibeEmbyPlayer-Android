package com.vibeplayer.app.ui.details

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.model.MediaPerson
import com.vibeplayer.app.ui.components.AppMessageCard
import com.vibeplayer.app.ui.components.HeroToolbarPill
import com.vibeplayer.app.ui.components.MediaAccent
import com.vibeplayer.app.ui.components.MediaActionButton
import com.vibeplayer.app.ui.components.MediaInk
import com.vibeplayer.app.ui.components.WatchProgressBar
import com.vibeplayer.app.ui.components.mediaFocusColor
import com.vibeplayer.app.ui.components.pressScale
import com.vibeplayer.app.ui.components.topEdgeInsets
import com.vibeplayer.app.ui.home.PosterPaletteSampler
import com.vibeplayer.app.ui.home.PosterTones
import com.vibeplayer.app.ui.home.percentWatched
import com.vibeplayer.app.ui.navigation.Routes
import com.vibeplayer.app.util.seasonEpisodeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Emby / Jellyfin media details screen mirroring QT's `DetailPage`:
 * full-page scrollable hero with sampled backdrop atmosphere, logo title fallback,
 * collapsible overview, warm amber primary play action targeting the active episode,
 * season pills + episode-number quick selector + 16:9 episode cards, and cast & crew rail.
 */
@Composable
fun MediaDetailsScreen(
    serverId: String,
    itemId: String,
    navController: NavController,
    viewModel: MediaDetailsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val themeBg = MaterialTheme.colorScheme.background
    val darkTheme = themeBg.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    LaunchedEffect(itemId) { viewModel.load(itemId) }

    val item = state.item
    val activeTarget = state.activePlaybackItem
    val backdropUrl = remember(item, activeTarget) {
        activeTarget?.backdropImageUrl?.takeIf { it.isNotBlank() }
            ?: item?.backdropImageUrl?.takeIf { it.isNotBlank() }
            ?: item?.imageUrl.orEmpty()
    }
    var sampledTones by remember(backdropUrl) {
        mutableStateOf(PosterPaletteSampler.cached(backdropUrl))
    }
    val themedCenterTint = sampledTones?.forTheme(darkTheme)?.center ?: themeBg
    val pageTint by animateColorAsState(
        targetValue = lerp(themeBg, themedCenterTint, if (darkTheme) 0.38f else 0.44f),
        animationSpec = tween(560, easing = FastOutSlowInEasing),
        label = "detailPageTint"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(themeBg)) {
        val isCompactWidth = maxWidth < 600.dp
        val gutter = if (isCompactWidth) 16.dp else 28.dp
        val backdropMinHeight = if (isCompactWidth) {
            (maxHeight * 0.34f).coerceIn(240.dp, 320.dp)
        } else {
            (maxHeight * 0.46f).coerceIn(300.dp, 420.dp)
        }
        val episodeCardWidth = if (isCompactWidth) {
            ((maxWidth - gutter * 2) * 0.76f).coerceIn(232.dp, 296.dp)
        } else {
            (maxWidth * 0.29f).coerceIn(270.dp, 340.dp)
        }

        // Subtle atmospheric wash fading from backdrop tint into the theme background.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to pageTint,
                        0.58f to lerp(pageTint, themeBg, 0.55f),
                        1f to themeBg
                    )
                )
        )

        when {
            state.loading -> {
                CircularProgressIndicator(
                    color = MediaAccent,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            item == null -> {
                AppMessageCard(
                    message = state.error.orEmpty(),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    actionLabel = stringResource(R.string.message_retry),
                    onAction = { viewModel.retry(itemId) }
                )
            }
            else -> {
                val episodeRailState = rememberLazyListState()
                var overviewExpanded by remember(item.id) { mutableStateOf(false) }

                // Smoothly keep the selected episode card visible when picked from the number bar.
                LaunchedEffect(state.selectedEpisodeId, state.episodes) {
                    val idx = state.episodes.indexOfFirst { it.id == state.selectedEpisodeId }
                    if (idx >= 0) {
                        episodeRailState.animateScrollToItem(idx)
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 36.dp)
                ) {
                    item(key = "detail-hero") {
                        DetailHeroHeader(
                            item = item,
                            activeTarget = activeTarget,
                            backdropUrl = backdropUrl,
                            backdropMinHeight = backdropMinHeight,
                            gutter = gutter,
                            isCompactWidth = isCompactWidth,
                            darkTheme = darkTheme,
                            pageTint = pageTint,
                            overviewExpanded = overviewExpanded,
                            onToggleOverview = { overviewExpanded = !overviewExpanded },
                            onPaletteSampled = { tones -> sampledTones = tones },
                            onPlay = { target ->
                                navController.navigate(Routes.player(serverId, target.id))
                            }
                        )
                    }

                    if (state.error != null) {
                        item(key = "detail-error") {
                            AppMessageCard(
                                message = state.error.orEmpty(),
                                modifier = Modifier.padding(horizontal = gutter, vertical = 10.dp),
                                actionLabel = stringResource(R.string.message_retry),
                                onAction = { viewModel.retry(itemId) }
                            )
                        }
                    }

                    if (state.seasons.isNotEmpty() || state.episodes.isNotEmpty()) {
                        item(key = "seasons-episodes") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (state.seasons.size > 1) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = gutter),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(state.seasons, key = { it.id }) { season ->
                                            SeasonPill(
                                                title = season.name,
                                                selected = season.id == state.selectedSeasonId,
                                                darkTheme = darkTheme,
                                                onClick = { viewModel.selectSeason(season.id) }
                                            )
                                        }
                                    }
                                } else {
                                    val seasonHeading = state.seasons.firstOrNull()?.name
                                        ?.takeIf { it.isNotBlank() }
                                        ?: if (state.seasons.isNotEmpty()) stringResource(R.string.season)
                                        else stringResource(R.string.details_episodes)
                                    Text(
                                        text = seasonHeading,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(horizontal = gutter)
                                    )
                                }

                                if (state.episodesLoading && state.episodes.isEmpty()) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = MediaAccent,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                } else if (state.episodes.isNotEmpty()) {
                                    // Episode number quick-jump circles (mirrors QT DetailPage).
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = gutter),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(state.episodes, key = { _, ep -> "num-${ep.id}" }) { index, ep ->
                                            val isSelected = ep.id == state.selectedEpisodeId
                                            val numberText = ep.indexNumber.takeIf { it.isNotBlank() } ?: (index + 1).toString()
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) MediaAccent
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                                    )
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (isSelected) MediaAccent
                                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                        shape = CircleShape
                                                    )
                                                    .clickable {
                                                        viewModel.selectEpisode(ep.id)
                                                        scope.launch { episodeRailState.animateScrollToItem(index) }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = numberText,
                                                    color = if (isSelected) MediaInk else MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    // Horizontal 16:9 episode cards (mirrors QT DetailEpisodeCard).
                                    LazyRow(
                                        state = episodeRailState,
                                        contentPadding = PaddingValues(horizontal = gutter),
                                        horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 12.dp else 18.dp)
                                    ) {
                                        items(state.episodes, key = { it.id }) { episode ->
                                            DetailEpisodeCard(
                                                episode = episode,
                                                selected = episode.id == state.selectedEpisodeId,
                                                cardWidth = episodeCardWidth,
                                                darkTheme = darkTheme,
                                                onClick = {
                                                    viewModel.selectEpisode(episode.id)
                                                    navController.navigate(Routes.player(serverId, episode.id))
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (item.peopleList.isNotEmpty()) {
                        item(key = "cast-crew") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.details_cast_crew),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = gutter)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = gutter),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(
                                        items = item.peopleList.take(24),
                                        key = { "${it.id}-${it.name}-${it.role}" }
                                    ) { person ->
                                        PersonPortraitCard(person = person)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "detail-nav-spacer") {
                        Spacer(Modifier.navigationBarsPadding())
                    }
                }
            }
        }

        // Floating translucent Back and Search pills matching QT DetailPage.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .topEdgeInsets()
                .padding(horizontal = gutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeroToolbarPill(
                onClick = { navController.popBackStack() },
                contentDescriptionText = stringResource(R.string.back),
                horizontalPadding = 12.dp
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.back),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            HeroToolbarPill(
                onClick = { navController.navigate(Routes.search(serverId)) },
                contentDescriptionText = stringResource(R.string.search),
                horizontalPadding = 12.dp
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.search),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailHeroHeader(
    item: MediaItem,
    activeTarget: MediaItem?,
    backdropUrl: String,
    backdropMinHeight: Dp,
    gutter: Dp,
    isCompactWidth: Boolean,
    darkTheme: Boolean,
    pageTint: Color,
    overviewExpanded: Boolean,
    onToggleOverview: () -> Unit,
    onPaletteSampled: (PosterTones) -> Unit,
    onPlay: (MediaItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusColor = mediaFocusColor(darkTheme)
    val displayItem = activeTarget ?: item
    val titleText = item.seriesName.ifBlank { item.name }
    val episodeHeading = remember(item, activeTarget) {
        val target = activeTarget ?: return@remember ""
        if (!target.itemType.equals("Episode", ignoreCase = true)) return@remember ""
        val se = seasonEpisodeText(target)
        val epName = target.name.takeIf { it.isNotBlank() && it != titleText }
        listOf(se, epName).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
    }
    val genresList = remember(item.genres) {
        item.genres.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(5)
    }
    val overviewText = displayItem.overview.ifBlank { item.overview }.trim()
    var logoFailed by remember(item.logoImageUrl) { mutableStateOf(false) }
    var overviewTruncated by remember(overviewText) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Edge-to-edge top backdrop alpha-masked to 0% at its bottom edge so it dissolves
        // seamlessly into the continuous page background gradient with zero horizontal seam.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(backdropMinHeight)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            0.46f to Color.Black,
                            0.64f to Color.Black.copy(alpha = 0.84f),
                            0.79f to Color.Black.copy(alpha = 0.44f),
                            0.91f to Color.Black.copy(alpha = 0.13f),
                            0.97f to Color.Black.copy(alpha = 0.02f),
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            if (backdropUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(backdropUrl)
                        .apply {
                            if (item.imageToken.isNotBlank()) addHeader("X-Emby-Token", item.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = titleText,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        if (PosterPaletteSampler.cached(backdropUrl) == null) {
                            scope.launch {
                                val tones = withContext(Dispatchers.Default) {
                                    PosterPaletteSampler.sampleDrawable(backdropUrl, success.result.drawable)
                                }
                                if (tones != null) onPaletteSampled(tones)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to MaterialTheme.colorScheme.surfaceContainerHighest,
                                1f to pageTint
                            )
                        )
                )
            }

            // Top dark scrim for floating back/search pills & status bar.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x880C0D11),
                            0.34f to Color.Transparent,
                            1f to Color.Transparent
                        )
                    )
            )
            // Subtle horizontal side scrim on wider layouts.
            if (!isCompactWidth) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to pageTint.copy(alpha = 0.78f),
                                0.45f to pageTint.copy(alpha = 0.30f),
                                1f to Color.Transparent
                            )
                        )
                )
            }
        }

        // Metadata, synopsis, progress & primary play button below backdrop seam.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = gutter)
                .then(
                    if (isCompactWidth) Modifier.fillMaxWidth()
                    else Modifier.widthIn(max = 680.dp)
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (item.logoImageUrl.isNotBlank() && !logoFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(item.logoImageUrl)
                        .apply {
                            if (item.imageToken.isNotBlank()) addHeader("X-Emby-Token", item.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = titleText,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .heightIn(max = if (isCompactWidth) 58.dp else 72.dp)
                        .widthIn(max = if (isCompactWidth) 260.dp else 360.dp)
                )
            } else {
                Text(
                    text = titleText,
                    style = (if (isCompactWidth) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall)
                        .copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            shadow = if (darkTheme) {
                                Shadow(Color(0x55000000), Offset(0f, 2f), 4f)
                            } else null
                        ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (episodeHeading.isNotBlank()) {
                Text(
                    text = episodeHeading,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = focusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Rating + year + runtime + official rating row.
            val metaParts = listOfNotNull(
                item.productionYear.takeIf { it.isNotBlank() },
                displayItem.runTime.ifBlank { item.runTime }.takeIf { it.isNotBlank() },
                item.officialRating.takeIf { it.isNotBlank() }
            )
            if (item.communityRating.isNotBlank() || metaParts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (item.communityRating.isNotBlank()) {
                        Text(
                            text = "★ ${item.communityRating}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (darkTheme) Color(0xFFFFD179) else Color(0xFF874700)
                        )
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            // Genre pills matching QT detail badges.
            if (genresList.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    genresList.forEach { genre ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }

            // Collapsible overview (3 lines by default, matching QT DetailPage).
            val displayedOverview = overviewText.ifEmpty { stringResource(R.string.details_no_overview) }
            Text(
                text = displayedOverview,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (overviewExpanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!overviewExpanded) overviewTruncated = result.hasVisualOverflow
                }
            )
            if (overviewText.isNotEmpty() && (overviewTruncated || overviewExpanded)) {
                Text(
                    text = stringResource(if (overviewExpanded) R.string.details_collapse else R.string.details_expand),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = focusColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleOverview)
                        .padding(vertical = 2.dp)
                )
            }

            // Watched progress bar for active playback target.
            val watched = percentWatched(displayItem)
            if (watched != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WatchProgressBar(
                        percentage = displayItem.playedPercentage,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.watched_percent, watched),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Primary warm amber Play / Resume action button.
            val playLabel = buildString {
                val isResume = (activeTarget?.playbackPositionTicks ?: item.playbackPositionTicks) > 0L
                append(stringResource(if (isResume) R.string.resume else R.string.play))
                val epTag = activeTarget?.takeIf { it.itemType.equals("Episode", ignoreCase = true) }
                    ?.let(::seasonEpisodeText)
                    .orEmpty()
                if (epTag.isNotBlank()) {
                    append(" · ")
                    append(epTag)
                }
            }
            MediaActionButton(
                text = playLabel,
                leadingIcon = Icons.Outlined.PlayArrow,
                enabled = activeTarget != null,
                onClick = { activeTarget?.let(onPlay) },
                modifier = if (isCompactWidth) {
                    Modifier.fillMaxWidth().padding(top = 4.dp)
                } else {
                    Modifier.widthIn(min = 196.dp).padding(top = 4.dp)
                }
            )
        }
    }
}

/** Inverted solid season pill matching QT `SeasonPill`. */
@Composable
private fun SeasonPill(
    title: String,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.onBackground
    } else {
        MaterialTheme.colorScheme.onBackground.copy(alpha = if (darkTheme) 0.10f else 0.06f)
    }
    val fg = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onBackground

    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = fg,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 16:9 horizontal episode card mirroring QT `DetailEpisodeCard`:
 * rounded still image with selection border, watched checkmark badge, progress bar,
 * bold episode label/title, and 2-line overview.
 */
@Composable
private fun DetailEpisodeCard(
    episode: MediaItem,
    selected: Boolean,
    cardWidth: Dp,
    darkTheme: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focusColor = mediaFocusColor(darkTheme)
    val se = seasonEpisodeText(episode)
    val titleLine = if (se.isNotBlank()) "$se · ${episode.name}" else episode.name

    Column(
        modifier = Modifier
            .width(cardWidth)
            .pressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) focusColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            val thumbUrl = episode.imageUrl.ifBlank { episode.backdropImageUrl }
            if (thumbUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(thumbUrl)
                        .apply {
                            if (episode.imageToken.isNotBlank()) addHeader("X-Emby-Token", episode.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = episode.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (episode.played) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MediaAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = stringResource(R.string.history_completed),
                        tint = MediaInk,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (episode.playedPercentage > 0.0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(
                            Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xCC000000))
                        )
                )
                WatchProgressBar(
                    percentage = episode.playedPercentage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        Text(
            text = titleLine,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (episode.overview.isNotBlank()) {
            Text(
                text = episode.overview,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Cast & crew portrait card mirroring QT `PersonCard`. */
@Composable
private fun PersonPortraitCard(person: MediaPerson) {
    Column(
        modifier = Modifier.width(102.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (person.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(person.imageUrl)
                        .apply {
                            if (person.imageToken.isNotBlank()) addHeader("X-Emby-Token", person.imageToken)
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Text(
            text = person.name,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (person.role.isNotBlank()) {
            Text(
                text = person.role,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
