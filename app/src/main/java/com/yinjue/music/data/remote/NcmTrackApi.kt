package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.AuthCookieStore

/**
 * 歌曲增强接口：多档音质链接、副歌时间、动态封面。
 */
object NcmTrackApi {

    /**
     * 按指定音质取播放链接（/song/url/v1）。
     * 海外 IP 或会员限制下可能返回 code=404，此时返回 null，由上层回退。
     */
    suspend fun playUrl(context: Context, id: String, level: String = AudioQualityStore.current(context)): String? {
        if (id.isBlank()) return null
        val body = NcmClient.get(context, "/song/url/v1", mapOf("id" to id, "level" to level)) ?: return null
        val arr = obj(body)?.arr("data") ?: return null
        for (el in arr) {
            val o = el.asJsonObjectOrNull() ?: continue
            if (o.str("id") == id && o.num("code") == 200L) {
                o.str("url").takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return null
    }

    /** 副歌起始时间（毫秒），没有副歌信息时返回 null */
    suspend fun chorusStart(context: Context, id: String): Long? {
        if (id.isBlank()) return null
        val body = NcmClient.get(context, "/song/chorus", mapOf("id" to id)) ?: return null
        val arr = obj(body)?.arr("chorus") ?: return null
        return arr.firstOrNull()?.asJsonObjectOrNull()?.num("startTime")?.takeIf { it > 0 }
    }

    /** 动态封面视频地址（/song/dynamic/cover） */
    suspend fun dynamicCover(context: Context, id: String): String? {
        if (id.isBlank()) return null
        val body = NcmClient.get(context, "/song/dynamic/cover", mapOf("id" to id)) ?: return null
        return obj(body)?.obj("data")?.str("videoPlayUrl")?.takeIf { it.isNotBlank() }
    }

    /** 当前是否已登录（部分高音质依赖登录态） */
    fun loggedIn(context: Context): Boolean = AuthCookieStore.isLoggedIn(context)

    /** 按 ID 构造可播放的完整 Song：专辑、歌手、榜单、相似歌曲等列表点击时复用 */
    suspend fun song(context: Context, id: String): Song? {
        if (id.isBlank()) return null
        val level = AudioQualityStore.current(context)
        val detail = NcmClient.get(context, "/song/detail", mapOf("ids" to id))
        val parsed = BackupMusicParser.parseSearch(detail ?: "")
        val base = parsed.firstOrNull { it.id == id } ?: return null
        val v1 = NcmClient.get(context, "/song/url/v1", mapOf("id" to id, "level" to level))
        var result = BackupMusicParser.mergeUrls(listOf(base), v1)
        if (result.first().url.isBlank()) {
            result = BackupMusicParser.mergeUrls(
                result,
                NcmClient.get(context, "/song/url", mapOf("id" to id))
            )
        }
        val url = result.first().url.ifBlank { AuthSigner.audioUrl("netease", id) }
        return result.first().copy(url = url)
    }
}
