package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.PlaylistEntity
import com.example.data.repository.IptvRepository
import com.example.player.IptvPlayerManager
import com.example.player.PlayerPlaybackState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CategoryFilter(
    val id: String,
    val label: String,
    val count: Int
)

data class IptvUiState(
    val playlists: List<PlaylistEntity> = emptyList(),
    val selectedPlaylist: PlaylistEntity? = null,
    val allChannels: List<ChannelEntity> = emptyList(),
    val filteredChannels: List<ChannelEntity> = emptyList(),
    val categories: List<CategoryFilter> = emptyList(),
    val selectedCategory: String = CATEGORY_ALL,
    val searchQuery: String = "",
    val currentChannel: ChannelEntity? = null,
    val playbackState: PlayerPlaybackState = PlayerPlaybackState(),
    val isImporting: Boolean = false,
    val isRefreshing: Boolean = false,
    val showImportDialog: Boolean = false,
    val showPlaylistsSheet: Boolean = false,
    val isFullscreen: Boolean = false,
    val isCropScale: Boolean = false,
    val importError: String? = null,
    val userMessage: String? = null
) {
    companion object {
        const val CATEGORY_ALL = "__ALL__"
        const val CATEGORY_FAVORITES = "__FAVORITES__"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class IptvViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val repository = IptvRepository(application, database.iptvDao())
    val playerManager = IptvPlayerManager(application)

    private val selectedPlaylistId = MutableStateFlow<Long?>(null)
    private val selectedCategory = MutableStateFlow(IptvUiState.CATEGORY_ALL)
    private val searchQuery = MutableStateFlow("")
    private val currentChannelId = MutableStateFlow<Long?>(null)
    private val transientFlags = MutableStateFlow(TransientFlags())

    private data class TransientFlags(
        val isImporting: Boolean = false,
        val isRefreshing: Boolean = false,
        val showImportDialog: Boolean = false,
        val showPlaylistsSheet: Boolean = false,
        val isFullscreen: Boolean = false,
        val isCropScale: Boolean = false,
        val importError: String? = null,
        val userMessage: String? = null
    )

    private val playlistsFlow = repository.observePlaylists()

    private val activeChannelsFlow = combine(playlistsFlow, selectedPlaylistId) { playlists, chosenId ->
        val resolved = playlists.firstOrNull { it.id == chosenId } ?: playlists.firstOrNull()
        resolved?.id
    }.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeChannels(id)
    }

    val uiState: StateFlow<IptvUiState> = combine(
        playlistsFlow,
        selectedPlaylistId,
        activeChannelsFlow,
        selectedCategory,
        searchQuery,
        currentChannelId,
        playerManager.playbackState,
        transientFlags
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val playlists = values[0] as List<PlaylistEntity>
        val chosenPlaylistId = values[1] as Long?
        @Suppress("UNCHECKED_CAST")
        val channels = values[2] as List<ChannelEntity>
        val category = values[3] as String
        val query = values[4] as String
        val activeChanId = values[5] as Long?
        val playback = values[6] as PlayerPlaybackState
        val flags = values[7] as TransientFlags

        val selectedPlaylist = playlists.firstOrNull { it.id == chosenPlaylistId }
            ?: playlists.firstOrNull()

        val favoriteCount = channels.count { it.isFavorite }
        val groupCounts = channels.groupingBy { it.groupTitle }.eachCount()

        val categories = buildList {
            add(CategoryFilter(IptvUiState.CATEGORY_ALL, "Todos", channels.size))
            add(CategoryFilter(IptvUiState.CATEGORY_FAVORITES, "Favoritos", favoriteCount))
            groupCounts.entries
                .sortedByDescending { it.value }
                .forEach { (group, count) ->
                    add(CategoryFilter(group, group, count))
                }
        }

        val normalizedCategory = if (categories.any { it.id == category }) {
            category
        } else {
            IptvUiState.CATEGORY_ALL
        }

        val trimmedQuery = query.trim()
        val filtered = channels.filter { channel ->
            val matchesCategory = when (normalizedCategory) {
                IptvUiState.CATEGORY_ALL -> true
                IptvUiState.CATEGORY_FAVORITES -> channel.isFavorite
                else -> channel.groupTitle == normalizedCategory
            }
            val matchesQuery = trimmedQuery.isEmpty() ||
                channel.name.contains(trimmedQuery, ignoreCase = true) ||
                channel.groupTitle.contains(trimmedQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }

        val activeChannel = channels.firstOrNull { it.id == activeChanId }

        IptvUiState(
            playlists = playlists,
            selectedPlaylist = selectedPlaylist,
            allChannels = channels,
            filteredChannels = filtered,
            categories = categories,
            selectedCategory = normalizedCategory,
            searchQuery = query,
            currentChannel = activeChannel,
            playbackState = playback,
            isImporting = flags.isImporting,
            isRefreshing = flags.isRefreshing,
            showImportDialog = flags.showImportDialog,
            showPlaylistsSheet = flags.showPlaylistsSheet,
            isFullscreen = flags.isFullscreen,
            isCropScale = flags.isCropScale,
            importError = flags.importError,
            userMessage = flags.userMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IptvUiState()
    )

    fun importPlaylistFromInput(rawInput: String, customName: String?) {
        viewModelScope.launch {
            transientFlags.update { it.copy(isImporting = true, importError = null) }
            val result = repository.importFromInput(rawInput, customName)
            result.onSuccess { imported ->
                selectedPlaylistId.value = imported.playlistId
                selectedCategory.value = IptvUiState.CATEGORY_ALL
                searchQuery.value = ""
                transientFlags.update {
                    it.copy(
                        isImporting = false,
                        showImportDialog = false,
                        importError = null,
                        userMessage = "Lista cargada: ${imported.channelCount} canales"
                    )
                }
                autoPlayFirstChannelOf(imported.playlistId)
            }.onFailure { error ->
                transientFlags.update {
                    it.copy(
                        isImporting = false,
                        importError = mapImportError(error)
                    )
                }
            }
        }
    }

    fun importPlaylistFromFile(uri: Uri, customName: String?) {
        viewModelScope.launch {
            transientFlags.update { it.copy(isImporting = true, importError = null) }
            val result = repository.importFromFileUri(uri, customName)
            result.onSuccess { imported ->
                selectedPlaylistId.value = imported.playlistId
                selectedCategory.value = IptvUiState.CATEGORY_ALL
                searchQuery.value = ""
                transientFlags.update {
                    it.copy(
                        isImporting = false,
                        showImportDialog = false,
                        importError = null,
                        userMessage = "Archivo importado: ${imported.channelCount} canales"
                    )
                }
                autoPlayFirstChannelOf(imported.playlistId)
            }.onFailure { error ->
                transientFlags.update {
                    it.copy(
                        isImporting = false,
                        importError = mapImportError(error)
                    )
                }
            }
        }
    }

    fun loadPublicSamplePlaylist() {
        importPlaylistFromInput(
            rawInput = IptvRepository.PUBLIC_SAMPLE_M3U_URL,
            customName = "TV Pública en Español"
        )
    }

    private fun autoPlayFirstChannelOf(playlistId: Long) {
        viewModelScope.launch {
            val list = repository.observeChannels(playlistId).firstOrNull { it.isNotEmpty() }
            if (!list.isNullOrEmpty()) {
                playChannel(list.first())
            }
        }
    }

    fun selectPlaylist(playlistId: Long) {
        selectedPlaylistId.value = playlistId
        selectedCategory.value = IptvUiState.CATEGORY_ALL
        searchQuery.value = ""
        transientFlags.update { it.copy(showPlaylistsSheet = false) }
    }

    fun refreshActivePlaylist() {
        val playlist = uiState.value.selectedPlaylist ?: return
        if (!playlist.isUrlSource) return
        viewModelScope.launch {
            transientFlags.update { it.copy(isRefreshing = true) }
            val result = repository.refreshPlaylist(playlist.id)
            result.onSuccess { count ->
                transientFlags.update {
                    it.copy(
                        isRefreshing = false,
                        userMessage = "Lista actualizada ($count canales)"
                    )
                }
            }.onFailure { error ->
                transientFlags.update {
                    it.copy(
                        isRefreshing = false,
                        userMessage = mapImportError(error)
                    )
                }
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            val wasSelected = uiState.value.selectedPlaylist?.id == playlistId
            repository.deletePlaylist(playlistId)
            if (wasSelected) {
                selectedPlaylistId.value = null
                currentChannelId.value = null
                playerManager.stopAndClear()
            }
        }
    }

    fun selectCategory(categoryId: String) {
        selectedCategory.value = categoryId
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun playChannel(channel: ChannelEntity) {
        currentChannelId.value = channel.id
        playerManager.playChannel(channel)
        viewModelScope.launch {
            repository.saveLastChannel(channel.playlistId, channel.id)
        }
    }

    fun playNextChannel() {
        val list = uiState.value.filteredChannels.ifEmpty { uiState.value.allChannels }
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.id == currentChannelId.value }
        val nextChannel = if (currentIdx < 0 || currentIdx >= list.lastIndex) {
            list.first()
        } else {
            list[currentIdx + 1]
        }
        playChannel(nextChannel)
    }

    fun playPreviousChannel() {
        val list = uiState.value.filteredChannels.ifEmpty { uiState.value.allChannels }
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.id == currentChannelId.value }
        val prevChannel = if (currentIdx <= 0) {
            list.last()
        } else {
            list[currentIdx - 1]
        }
        playChannel(prevChannel)
    }

    fun toggleFavorite(channel: ChannelEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(channel.id, !channel.isFavorite)
        }
    }

    fun setShowImportDialog(show: Boolean) {
        transientFlags.update { it.copy(showImportDialog = show, importError = null) }
    }

    fun setShowPlaylistsSheet(show: Boolean) {
        transientFlags.update { it.copy(showPlaylistsSheet = show) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        transientFlags.update { it.copy(isFullscreen = fullscreen) }
    }

    fun toggleFullscreen() {
        transientFlags.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun toggleCropScale() {
        transientFlags.update { it.copy(isCropScale = !it.isCropScale) }
    }

    fun clearImportError() {
        transientFlags.update { it.copy(importError = null) }
    }

    fun clearUserMessage() {
        transientFlags.update { it.copy(userMessage = null) }
    }

    fun retryPlayback() {
        playerManager.retry()
    }

    fun onAppBackgrounded() {
        playerManager.pauseOnStop()
    }

    override fun onCleared() {
        super.onCleared()
        playerManager.release()
    }

    private fun mapImportError(error: Throwable): String {
        return when (error.message) {
            "EMPTY_INPUT" -> "Ingresa una URL M3U/M3U8 o pega el contenido de la lista."
            "NO_CHANNELS" -> "No se encontraron canales válidos en la lista ingresada."
            else -> "No pudimos cargar la lista (${error.message ?: "error de red"})."
        }
    }
}
