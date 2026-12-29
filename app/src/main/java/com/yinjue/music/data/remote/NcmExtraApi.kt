package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AuthCookieStore

/** 第三步扩展接口：相似歌曲、最近播放、听歌排行、精品歌单、新碟上架、听歌打卡 */
object NcmExtraApi {

    /** 相似歌曲：/simi/song?id=xxx */
    suspend fun similarSongs(context: Context, id: String): List<Song> {
        if (id.isBlank()) return emptyList()
        val body = NcmClient.get(context, "/simi/song", mapOf("id" to id)) ?: return emptyList()
        return NcmSongMapper.enrichUrls(context, NcmSongMapper.parseArray(body, "songs"))
    }

    /** 最近播放：/record/recent/song（需登录，匿名返回空列表） */
    suspend fun recentSongs(context: Context): List<Song> {
        if (!AuthCookieStore.isLoggedIn(context)) return emptyList()
        val body = NcmClient.get(context, "/record/recent/song", mapOf("limit" to "50")) ?: return emptyList()
        return NcmSongMapper.enrichUrls(context, NcmSongMapper.parseArray(body, "data", "list"))
    }

    /** 个人听歌排行：/user/record?uid=xxx&type=1（需登录） */
    suspend fun userRecord(context: Context): List<Song> {
        if (!AuthCookieStore.isLoggedIn(context)) return emptyList()
        val uid = AuthCookieStore.uid(context).ifBlank { return emptyList() }
        val body = NcmClient.get(context, "/user/record", mapOf("uid" to uid, "type" to "1")) ?: return emptyList()
        return NcmSongMapper.enrichUrls(context, NcmSongMapper.parseArray(body, "allData"))
    }

    /** 精品歌单分类：/playlist/catlist → sub[].name */
    suspend fun highqualityCategories(context: Context): List<String> {
        val body = NcmClient.get(context, "/playlist/catlist") ?: return emptyList()
        return obj(body)?.arr("sub").orEmpty().mapNotNull { el ->
            el.asJsonObjectOrNull()?.str("name")?.takeIf { it.isNotBlank() }
        }.take(30)
    }

    /** 精品歌单：/top/playlist/highquality?cat=xxx&limit=30 */
    suspend fun highqualityPlaylists(context: Context, cat: String = ""): List<NcmHit> {
        val body = NcmClient.get(
            context,
            "/top/playlist/highquality",
            mapOf("cat" to cat, "limit" to "30")
        ) ?: return emptyList()
        return obj(body)?.arr("playlists").orEmpty().mapNotNull { el ->
            val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
            NcmHit(
                id = id,
                title = o.str("name"),
                subtitle = o.obj("creator")?.str("nickname").orEmpty(),
                pic = o.str("coverImgUrl"),
                kind = "playlist"
            )
        }
    }

    /** 新碟上架：/album/newest → albums[] */
    suspend fun newAlbums(context: Context): List<NcmHit> {
        val body = NcmClient.get(context, "/album/newest") ?: return emptyList()
        return obj(body)?.arr("albums").orEmpty().mapNotNull { el ->
            val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
            NcmHit(
                id = id,
                title = o.str("name"),
                subtitle = o.obj("artist")?.str("name").orEmpty(),
                pic = o.str("picUrl"),
                kind = "album"
            )
        }
    }

    /** 听歌打卡：/scrobble?id=&time=<秒>&sourceid= */
    suspend fun scrobble(context: Context, songId: String, seconds: Long): Boolean {
        if (!AuthCookieStore.isLoggedIn(context) || songId.isBlank() || seconds <= 0) return false
        val body = NcmClient.get(
            context, "/scrobble",
            mapOf("id" to songId, "time" to seconds.toString(), "sourceid" to songId)
        ) ?: return false
        return obj(body)?.num("code") == 200L
    }
}
