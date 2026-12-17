package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ChannelFilterSection
import com.example.ui.components.ChannelListColumn
import com.example.ui.components.ImportPlaylistBottomSheet
import com.example.ui.components.IptvVideoPlayer
import com.example.ui.components.OnboardingImportScreen
import com.example.ui.components.PlaylistHeaderBar
import com.example.ui.components.SavedPlaylistsBottomSheet

@Composable
fun IptvMainScreen(
    viewModel: IptvViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearUserMessage()
        }
    }

    if (uiState.isFullscreen && uiState.currentChannel != null) {
        Box(modifier = Modifier.fillMaxSize()) {
            IptvVideoPlayer(
                player = viewModel.playerManager.player,
                currentChannel = uiState.currentChannel,
                playbackState = uiState.playbackState,
                channels = uiState.filteredChannels.ifEmpty { uiState.allChannels },
                isFullscreen = true,
                isCropScale = uiState.isCropScale,
                onTogglePlayPause = viewModel.playerManager::togglePlayPause,
                onPreviousChannel = viewModel::playPreviousChannel,
                onNextChannel = viewModel::playNextChannel,
                onSelectChannel = viewModel::playChannel,
                onToggleFullscreen = viewModel::toggleFullscreen,
                onExitFullscreen = { viewModel.setFullscreen(false) },
                onToggleScale = viewModel::toggleCropScale,
                onToggleMute = viewModel.playerManager::toggleMute,
                onRetry = viewModel::retryPlayback,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        val selectedPlaylist = uiState.selectedPlaylist

        if (selectedPlaylist == null) {
            OnboardingImportScreen(
                isImporting = uiState.isImporting,
                importError = uiState.importError,
                onImportInput = viewModel::importPlaylistFromInput,
                onImportFile = viewModel::importPlaylistFromFile,
                onLoadPublicSample = viewModel::loadPublicSamplePlaylist,
                onClearError = viewModel::clearImportError,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val isWideLayout = maxWidth >= 700.dp

                if (isWideLayout) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // Left Pane: Player + Active Channel Info
                        Column(
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            IptvVideoPlayer(
                                player = viewModel.playerManager.player,
                                currentChannel = uiState.currentChannel,
                                playbackState = uiState.playbackState,
                                channels = uiState.filteredChannels.ifEmpty { uiState.allChannels },
                                isFullscreen = false,
                                isCropScale = uiState.isCropScale,
                                onTogglePlayPause = viewModel.playerManager::togglePlayPause,
                                onPreviousChannel = viewModel::playPreviousChannel,
                                onNextChannel = viewModel::playNextChannel,
                                onSelectChannel = viewModel::playChannel,
                                onToggleFullscreen = viewModel::toggleFullscreen,
                                onExitFullscreen = { viewModel.setFullscreen(false) },
                                onToggleScale = viewModel::toggleCropScale,
                                onToggleMute = viewModel.playerManager::toggleMute,
                                onRetry = viewModel::retryPlayback,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                            )

                            uiState.currentChannel?.let { active ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                ) {
                                    Text(
                                        text = active.name,
                                        style = MaterialTheme.typography.headlineSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = active.groupTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // Right Pane: Playlist Header + Filters + Channel List
                        Column(
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxHeight()
                        ) {
                            PlaylistHeaderBar(
                                selectedPlaylist = selectedPlaylist,
                                isRefreshing = uiState.isRefreshing,
                                onOpenPlaylistsSheet = { viewModel.setShowPlaylistsSheet(true) },
                                onRefreshPlaylist = viewModel::refreshActivePlaylist,
                                onAddPlaylist = { viewModel.setShowImportDialog(true) }
                            )
                            ChannelFilterSection(
                                searchQuery = uiState.searchQuery,
                                categories = uiState.categories,
                                selectedCategory = uiState.selectedCategory,
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSelectCategory = viewModel::selectCategory
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            ChannelListColumn(
                                channels = uiState.filteredChannels,
                                currentChannel = uiState.currentChannel,
                                selectedCategory = uiState.selectedCategory,
                                onSelectChannel = viewModel::playChannel,
                                onToggleFavorite = viewModel::toggleFavorite,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    // Compact Portrait Phone Layout
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp)
                            .align(Alignment.TopCenter)
                    ) {
                        IptvVideoPlayer(
                            player = viewModel.playerManager.player,
                            currentChannel = uiState.currentChannel,
                            playbackState = uiState.playbackState,
                            channels = uiState.filteredChannels.ifEmpty { uiState.allChannels },
                            isFullscreen = false,
                            isCropScale = uiState.isCropScale,
                            onTogglePlayPause = viewModel.playerManager::togglePlayPause,
                            onPreviousChannel = viewModel::playPreviousChannel,
                            onNextChannel = viewModel::playNextChannel,
                            onSelectChannel = viewModel::playChannel,
                            onToggleFullscreen = viewModel::toggleFullscreen,
                            onExitFullscreen = { viewModel.setFullscreen(false) },
                            onToggleScale = viewModel::toggleCropScale,
                            onToggleMute = viewModel.playerManager::toggleMute,
                            onRetry = viewModel::retryPlayback,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        )

                        PlaylistHeaderBar(
                            selectedPlaylist = selectedPlaylist,
                            isRefreshing = uiState.isRefreshing,
                            onOpenPlaylistsSheet = { viewModel.setShowPlaylistsSheet(true) },
                            onRefreshPlaylist = viewModel::refreshActivePlaylist,
                            onAddPlaylist = { viewModel.setShowImportDialog(true) }
                        )

                        ChannelFilterSection(
                            searchQuery = uiState.searchQuery,
                            categories = uiState.categories,
                            selectedCategory = uiState.selectedCategory,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSelectCategory = viewModel::selectCategory
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )

                        ChannelListColumn(
                            channels = uiState.filteredChannels,
                            currentChannel = uiState.currentChannel,
                            selectedCategory = uiState.selectedCategory,
                            onSelectChannel = viewModel::playChannel,
                            onToggleFavorite = viewModel::toggleFavorite,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (uiState.showImportDialog) {
        ImportPlaylistBottomSheet(
            isImporting = uiState.isImporting,
            importError = uiState.importError,
            onDismiss = { viewModel.setShowImportDialog(false) },
            onImportInput = viewModel::importPlaylistFromInput,
            onImportFile = viewModel::importPlaylistFromFile,
            onLoadPublicSample = viewModel::loadPublicSamplePlaylist,
            onClearError = viewModel::clearImportError
        )
    }

    if (uiState.showPlaylistsSheet) {
        SavedPlaylistsBottomSheet(
            playlists = uiState.playlists,
            selectedPlaylistId = uiState.selectedPlaylist?.id,
            onSelectPlaylist = viewModel::selectPlaylist,
            onDeletePlaylist = viewModel::deletePlaylist,
            onAddPlaylist = { viewModel.setShowImportDialog(true) },
            onDismiss = { viewModel.setShowPlaylistsSheet(false) }
        )
    }
}
