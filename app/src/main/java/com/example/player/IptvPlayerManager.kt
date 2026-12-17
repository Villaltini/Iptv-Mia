package com.example.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.data.local.ChannelEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlayerPlaybackState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val isLive: Boolean = true,
    val errorCode: Int? = null,
    val errorMessage: String? = null,
    val qualityBadge: String? = null
)

@OptIn(UnstableApi::class)
class IptvPlayerManager(context: Context) {

    private val appContext = context.applicationContext

    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(15_000)
        .setUserAgent(DEFAULT_USER_AGENT)

    private val dataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 15_000,
            /* maxBufferMs = */ 50_000,
            /* bufferForPlaybackMs = */ 1_500,
            /* bufferForPlaybackAfterRebufferMs = */ 3_000
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    private val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        .setLiveTargetOffsetMs(4_000)

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(mediaSourceFactory)
        .setLoadControl(loadControl)
        .setLivePlaybackSpeedControl(
            DefaultLivePlaybackSpeedControl.Builder()
                .setFallbackMaxPlaybackSpeed(1.03f)
                .setFallbackMinPlaybackSpeed(0.97f)
                .build()
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val _playbackState = MutableStateFlow(PlayerPlaybackState())
    val playbackState: StateFlow<PlayerPlaybackState> = _playbackState.asStateFlow()

    private var activeChannel: ChannelEntity? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playbackState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val clearError = playbackState == Player.STATE_READY
            _playbackState.update { state ->
                state.copy(
                    isBuffering = buffering,
                    isLive = player.isCurrentMediaItemLive || state.isLive,
                    errorCode = if (clearError) null else state.errorCode,
                    errorMessage = if (clearError) null else state.errorMessage
                )
            }
        }

        override fun onVolumeChanged(volume: Float) {
            _playbackState.update { it.copy(isMuted = volume == 0f) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            val height = videoSize.height
            val badge = when {
                height >= 2160 -> "4K"
                height >= 1080 -> "1080p"
                height >= 720 -> "720p"
                height >= 480 -> "480p"
                height > 0 -> "${height}p"
                else -> null
            }
            _playbackState.update { it.copy(qualityBadge = badge) }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                player.play()
                return
            }
            _playbackState.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorCode = error.errorCode,
                    errorMessage = error.localizedMessage ?: "Stream error (${error.errorCodeName})"
                )
            }
        }
    }

    init {
        player.addListener(playerListener)
    }

    fun playChannel(channel: ChannelEntity) {
        activeChannel = channel

        // Apply per-channel HTTP headers if provided in #EXTVLCOPT
        val headers = buildMap {
            if (!channel.referrer.isNullOrBlank()) {
                put("Referer", channel.referrer)
            }
        }
        httpDataSourceFactory.setUserAgent(
            channel.userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
        )
        httpDataSourceFactory.setDefaultRequestProperties(headers)

        val uri = Uri.parse(channel.streamUrl)
        val pathLower = channel.streamUrl.substringBefore('?').lowercase()

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(channel.id.toString())

        if (pathLower.endsWith(".m3u8")) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (pathLower.endsWith(".mpd")) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }

        _playbackState.update {
            it.copy(
                isBuffering = true,
                errorCode = null,
                errorMessage = null,
                qualityBadge = null
            )
        }

        player.setMediaItem(mediaItemBuilder.build())
        player.prepare()
        player.playWhenReady = true
    }

    fun retry() {
        val channel = activeChannel ?: return
        playChannel(channel)
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.play()
        }
    }

    fun toggleMute() {
        player.volume = if (player.volume == 0f) 1f else 0f
    }

    fun pauseOnStop() {
        if (player.isPlaying) {
            player.pause()
        }
    }

    fun stopAndClear() {
        activeChannel = null
        player.stop()
        player.clearMediaItems()
        _playbackState.value = PlayerPlaybackState()
    }

    fun release() {
        player.removeListener(playerListener)
        player.release()
    }

    companion object {
        private const val DEFAULT_USER_AGENT = "PulsoTV/1.0 (Linux; Android) ExoPlayer"
    }
}
