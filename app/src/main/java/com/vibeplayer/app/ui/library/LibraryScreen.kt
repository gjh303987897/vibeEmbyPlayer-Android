package com.vibeplayer.app.ui.library

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.vibeplayer.app.R
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.ui.components.AppMessageCard
import com.vibeplayer.app.ui.components.MediaAccent
import com.vibeplayer.app.ui.components.MediaPoster
import com.vibeplayer.app.ui.components.WatchProgressBar
import com.vibeplayer.app.ui.components.pressScale
import com.vibeplayer.app.ui.navigation.Routes
import kotlinx.coroutines.flow.distinctUntilChanged

/** Media library items grid with adaptive columns and infinite scroll. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    serverId: String,
    libraryId: String,
    navController: NavController,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val gridState = rememberLazyGridState()
    val currentHasMore by rememberUpdatedState(state.hasMore)
    val currentLoadingMore by rememberUpdatedState(state.loadingMore)

    LaunchedEffect(libraryId) { viewModel.load(libraryId) }

    // Infinite scroll: when the last visible item approaches the end, load more.
    LaunchedEffect(gridState, state.items.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .distinctUntilChanged()
            .collect { lastIndex ->
                val total = state.items.size
                if (lastIndex != null && total > 0 && lastIndex >= total - 12 &&
                    currentHasMore && !currentLoadingMore
                ) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { navController.navigate(Routes.search(serverId)) }) {
                        Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.search))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                state.initialLoading -> {
                    CircularProgressIndicator(
                        color = MediaAccent,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                state.error != null && state.items.isEmpty() -> {
                    AppMessageCard(
                        message = state.error.orEmpty(),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        actionLabel = stringResource(R.string.message_retry),
                        onAction = { viewModel.retry(libraryId) }
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 108.dp),
                        state = gridState,
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (state.error != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                AppMessageCard(
                                    message = state.error.orEmpty(),
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    actionLabel = stringResource(R.string.message_retry),
                                    onAction = { viewModel.retry(libraryId) }
                                )
                            }
                        }
                        items(state.items, key = { it.id }) { item ->
                            MediaGridItem(
                                item = item,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    navController.navigate(Routes.details(serverId, item.id))
                                }
                            )
                        }
                        if (state.loadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MediaAccent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaGridItem(item: MediaItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val subtitle = listOfNotNull(
        item.productionYear.takeIf { it.isNotBlank() },
        item.communityRating.takeIf { it.isNotBlank() }?.let { "★ $it" }
    ).joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            MediaPoster(
                url = item.imageUrl,
                token = item.imageToken,
                cornerRadius = 10,
                modifier = Modifier.fillMaxSize()
            )
            if (item.playedPercentage > 0.0) {
                WatchProgressBar(
                    percentage = item.playedPercentage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
