package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface IptvDao {

    @Query("SELECT * FROM playlists ORDER BY lastUpdatedAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM channels WHERE playlistId = :playlistId ORDER BY orderIndex ASC")
    fun observeChannelsForPlaylist(playlistId: Long): Flow<List<ChannelEntity>>

    @Query("SELECT streamUrl FROM channels WHERE playlistId = :playlistId AND isFavorite = 1")
    suspend fun getFavoriteUrlsForPlaylist(playlistId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE playlistId = :playlistId")
    suspend fun deleteChannelsForPlaylist(playlistId: Long)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylistById(playlistId: Long)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun updateChannelFavorite(channelId: Long, isFavorite: Boolean)

    @Query("UPDATE playlists SET channelCount = :count, lastUpdatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistMeta(playlistId: Long, count: Int, updatedAt: Long)

    @Query("UPDATE playlists SET lastChannelId = :channelId WHERE id = :playlistId")
    suspend fun updateLastChannelId(playlistId: Long, channelId: Long)

    @Transaction
    suspend fun replacePlaylistChannels(
        playlistId: Long,
        newChannels: List<ChannelEntity>,
        updatedAt: Long
    ) {
        val favoriteUrls = getFavoriteUrlsForPlaylist(playlistId).toHashSet()
        deleteChannelsForPlaylist(playlistId)
        val merged = newChannels.map { channel ->
            channel.copy(
                playlistId = playlistId,
                isFavorite = favoriteUrls.contains(channel.streamUrl)
            )
        }
        insertChannels(merged)
        updatePlaylistMeta(playlistId, merged.size, updatedAt)
    }
}
