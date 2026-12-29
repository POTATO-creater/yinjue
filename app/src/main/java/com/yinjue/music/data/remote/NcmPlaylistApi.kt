package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song

/**
 * 歌单全量曲目：/playlist/track/all 突破 /playlist/detail 只回前若干首的限制。
 * 返回结构与 /search 的 songs[] 一致，复用 BackupMusicParser 解析。
 */
object NcmPlaylistApi {

    suspend fun tracks(context: Context, playlistId: String): List<Song> {
        if (playlistId.isBlank()) return emptyList()
        val body = NcmClient.get(context, "/playlist/track/all", mapOf("id" to playlistId)) ?: return emptyList()
        val songs = BackupMusicParser.parseSearch(body)
        if (songs.isEmpty()) return emptyList()

        val ids = songs.joinToString(",") { it.id }
        var result = BackupMusicParser.mergeDetails(
            songs,
            NcmClient.get(context, "/song/detail", mapOf("ids" to ids))
        )
        result = BackupMusicParser.mergeUrls(
            result,
            NcmClient.get(context, "/song/url", mapOf("id" to ids))
        )
        return result.map { s ->
            if (s.url.isBlank()) s.copy(url = AuthSigner.audioUrl("netease", s.id)) else s
        }
    }
}
