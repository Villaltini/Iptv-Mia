package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.ChannelEntity
import com.example.data.local.IptvDao
import com.example.data.local.PlaylistEntity
import com.example.data.parser.M3uParser
import com.example.data.parser.ParsedChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ImportPlaylistResult(
    val playlistId: Long,
    val channelCount: Int
)

class IptvRepository(
    private val context: Context,
    private val dao: IptvDao
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun observePlaylists(): Flow<List<PlaylistEntity>> = dao.observePlaylists()

    fun observeChannels(playlistId: Long): Flow<List<ChannelEntity>> =
        dao.observeChannelsForPlaylist(playlistId)

    suspend fun importFromInput(
        rawInput: String,
        customName: String?
    ): Result<ImportPlaylistResult> = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("EMPTY_INPUT"))
        }

        val isUrl = M3uParser.isLikelyUrl(trimmed)
        val parsedChannels: List<ParsedChannel>
        val sourceUrl: String?

        if (isUrl) {
            sourceUrl = trimmed
            val fetchedText = try {
                downloadText(trimmed)
            } catch (e: Exception) {
                // If the URL is a direct .m3u8 stream that timed out on full text read or returned binary/error,
                // only treat as direct stream if it explicitly looks like a media stream AND download wasn't a total DNS failure
                if (e is IOException && M3uParser.isDirectStreamUrl(trimmed)) {
                    null
                } else {
                    return@withContext Result.failure(e)
                }
            }

            parsedChannels = if (fetchedText != null) {
                M3uParser.parse(fetchedText, sourceUrl = trimmed)
            } else {
                listOf(
                    ParsedChannel(
                        name = M3uParser.deriveChannelNameFromUrl(trimmed),
                        streamUrl = trimmed,
                        groupTitle = "En vivo",
                        orderIndex = 0
                    )
                )
            }
        } else {
            sourceUrl = null
            parsedChannels = M3uParser.parse(trimmed, sourceUrl = null)
        }

        if (parsedChannels.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("NO_CHANNELS"))
        }

        val playlistName = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: derivePlaylistName(sourceUrl, parsedChannels.size)

        val now = System.currentTimeMillis()
        val playlistId = dao.insertPlaylist(
            PlaylistEntity(
                name = playlistName,
                sourceUrl = sourceUrl,
                isUrlSource = isUrl,
                channelCount = parsedChannels.size,
                createdAt = now,
                lastUpdatedAt = now
            )
        )

        val entities = parsedChannels.map { channel ->
            ChannelEntity(
                playlistId = playlistId,
                name = channel.name,
                streamUrl = channel.streamUrl,
                logoUrl = channel.logoUrl,
                groupTitle = channel.groupTitle,
                userAgent = channel.userAgent,
                referrer = channel.referrer,
                isFavorite = false,
                orderIndex = channel.orderIndex
            )
        }
        dao.insertChannels(entities)

        Result.success(ImportPlaylistResult(playlistId = playlistId, channelCount = entities.size))
    }

    suspend fun importFromFileUri(
        uri: Uri,
        customName: String?
    ): Result<ImportPlaylistResult> = withContext(Dispatchers.IO) {
        try {
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: return@withContext Result.failure(IllegalStateException("FILE_UNREADABLE"))

            val parsed = M3uParser.parse(content, sourceUrl = null)
            if (parsed.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("NO_CHANNELS"))
            }

            val fileName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }

            val playlistName = customName?.trim()?.takeIf { it.isNotEmpty() }
                ?: fileName
                ?: "Lista local (${parsed.size})"

            val now = System.currentTimeMillis()
            val playlistId = dao.insertPlaylist(
                PlaylistEntity(
                    name = playlistName,
                    sourceUrl = null,
                    isUrlSource = false,
                    channelCount = parsed.size,
                    createdAt = now,
                    lastUpdatedAt = now
                )
            )

            val entities = parsed.map { channel ->
                ChannelEntity(
                    playlistId = playlistId,
                    name = channel.name,
                    streamUrl = channel.streamUrl,
                    logoUrl = channel.logoUrl,
                    groupTitle = channel.groupTitle,
                    userAgent = channel.userAgent,
                    referrer = channel.referrer,
                    isFavorite = false,
                    orderIndex = channel.orderIndex
                )
            }
            dao.insertChannels(entities)

            Result.success(ImportPlaylistResult(playlistId = playlistId, channelCount = entities.size))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshPlaylist(playlistId: Long): Result<Int> = withContext(Dispatchers.IO) {
        val playlist = dao.getPlaylistById(playlistId)
            ?: return@withContext Result.failure(IllegalStateException("NOT_FOUND"))
        val url = playlist.sourceUrl
            ?: return@withContext Result.failure(IllegalStateException("NOT_URL_SOURCE"))

        return@withContext try {
            val fetchedText = downloadText(url)
            val parsed = M3uParser.parse(fetchedText, sourceUrl = url)
            if (parsed.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("NO_CHANNELS"))
            }
            val now = System.currentTimeMillis()
            val entities = parsed.map { channel ->
                ChannelEntity(
                    playlistId = playlistId,
                    name = channel.name,
                    streamUrl = channel.streamUrl,
                    logoUrl = channel.logoUrl,
                    groupTitle = channel.groupTitle,
                    userAgent = channel.userAgent,
                    referrer = channel.referrer,
                    isFavorite = false,
                    orderIndex = channel.orderIndex
                )
            }
            dao.replacePlaylistChannels(playlistId, entities, now)
            Result.success(entities.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        dao.deletePlaylistById(playlistId)
    }

    suspend fun toggleFavorite(channelId: Long, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        dao.updateChannelFavorite(channelId, isFavorite)
    }

    suspend fun saveLastChannel(playlistId: Long, channelId: Long) = withContext(Dispatchers.IO) {
        dao.updateLastChannelId(playlistId, channelId)
    }

    private fun downloadText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PulsoTV/1.0 (Android IPTV Player)")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty response body")
            return body.string()
        }
    }

    private fun derivePlaylistName(sourceUrl: String?, count: Int): String {
        if (sourceUrl.isNullOrBlank()) {
            return "Lista IPTV ($count)"
        }
        return try {
            val uri = Uri.parse(sourceUrl)
            val file = uri.lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            val host = uri.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            when {
                file != null && file.length in 2..28 -> file.replace('_', ' ').replace('-', ' ')
                    .replaceFirstChar { it.uppercase() }
                host != null -> host
                else -> "Lista IPTV ($count)"
            }
        } catch (_: Exception) {
            "Lista IPTV ($count)"
        }
    }

    companion object {
        const val PUBLIC_SAMPLE_M3U_URL = "https://iptv-org.github.io/iptv/languages/spa.m3u"
    }
}
