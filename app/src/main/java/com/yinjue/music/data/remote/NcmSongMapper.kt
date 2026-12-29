package com.yinjue.music.data.remote

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.AuthCookieStore

/**
 * 网易云歌曲对象 → 音掘 [Song] 的统一映射。
 *
 * 不同接口里封面/歌手字段略有差异（al/ar 与 album/artists），
 * 这里统一兼容，再批量补播放链接，供每日推荐、私人 FM、歌单、榜单等复用。
 */
object NcmSongMapper {

    fun parseArray(json: String, vararg path: String): List<Song> {
        var el: com.google.gson.JsonElement? = obj(json)
        for (key in path) {
            el = el?.asJsonObjectOrNull()?.get(key) ?: return emptyList()
        }
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { fromJson(it.asJsonObjectOrNull()) }
    }

    fun fromJson(o: JsonObject?): Song? {
        if (o == null) return null
        val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return null
        val title = o.str("name")
        if (title.isBlank()) return null
        val artist = o.arr("ar").orEmpty().firstOrNull()?.asJsonObjectOrNull()?.str("name").orEmpty()
            .ifBlank {
                o.arr("artists").orEmpty().firstOrNull()?.asJsonObjectOrNull()?.str("name").orEmpty()
            }.ifBlank { "未知歌手" }
        val pic = o.obj("al")?.str("picUrl").orEmpty()
            .ifBlank { o.obj("album")?.str("picUrl").orEmpty() }
        return Song(
            title = title,
            author = artist,
            url = "",
            pic = pic,
            lrc = BackupMusicParser.lyricRef(id),
            server = "netease",
            id = id
        )
    }

    /** 批量补播放链接：按用户音质 → 默认 /song/url → 主源签名兜底 */
    suspend fun enrichUrls(context: Context, songs: List<Song>): List<Song> {
        if (songs.isEmpty()) return songs
        val ids = songs.joinToString(",") { it.id }
        val level = AudioQualityStore.current(context)
        var result = BackupMusicParser.mergeUrls(
            songs,
            NcmClient.get(context, "/song/url/v1", mapOf("id" to ids, "level" to level))
        )
        val missing = result.filter { it.url.isBlank() }.joinToString(",") { it.id }
        if (missing.isNotBlank()) {
            result = BackupMusicParser.mergeUrls(
                result,
                NcmClient.get(context, "/song/url", mapOf("id" to missing))
            )
        }
        return result.map { s ->
            if (s.url.isBlank()) s.copy(url = AuthSigner.audioUrl("netease", s.id)) else s
        }
    }

    /** 当前登录用户的 uid，未登录返回空串 */
    fun uid(context: Context): String = AuthCookieStore.uid(context)
}
