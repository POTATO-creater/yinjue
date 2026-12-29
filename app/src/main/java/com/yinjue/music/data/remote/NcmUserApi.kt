package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AuthCookieStore

/**
 * 账号相关音乐接口：每日推荐、私人 FM、喜欢列表、用户歌单、收藏歌单。
 * 写操作（like / subscribe）在未登录时直接返回 false，不弹错误。
 */
object NcmUserApi {

    /** 每日推荐歌曲：/recommend/songs → data.dailySongs */
    suspend fun dailySongs(context: Context): List<Song> {
        val body = NcmClient.get(context, "/recommend/songs") ?: return emptyList()
        val songs = NcmSongMapper.parseArray(body, "data", "dailySongs")
        return NcmSongMapper.enrichUrls(context, songs)
    }

    /** 私人 FM：/personal_fm → data[]，匿名每次返回 1 首 */
    suspend fun personalFm(context: Context): List<Song> {
        val body = NcmClient.get(context, "/personal_fm") ?: return emptyList()
        val songs = NcmSongMapper.parseArray(body, "data")
        return NcmSongMapper.enrichUrls(context, songs)
    }

    /** 我喜欢的音乐 ID 列表：/likelist?uid=xxx */
    suspend fun likedIds(context: Context): List<String> {
        if (!AuthCookieStore.isLoggedIn(context)) return emptyList()
        val uid = AuthCookieStore.uid(context).ifBlank { return emptyList() }
        val body = NcmClient.get(context, "/likelist", mapOf("uid" to uid)) ?: return emptyList()
        return obj(body)?.arr("ids").orEmpty().mapNotNull { it.asString?.takeIf { s -> s.isNotBlank() } }
    }

    /** 按 ID 列表取完整歌曲（我喜欢的音乐） */
    suspend fun songsByIds(context: Context, ids: List<String>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        val chunks = ids.chunked(60)
        val out = ArrayList<Song>()
        for (chunk in chunks) {
            val body = NcmClient.get(context, "/song/detail", mapOf("ids" to chunk.joinToString(",")))
                ?: continue
            out.addAll(NcmSongMapper.parseArray(body, "songs"))
        }
        return NcmSongMapper.enrichUrls(context, out)
    }

    /** 同步红心：/like?id=xxx&like=true|false */
    suspend fun like(context: Context, id: String, like: Boolean): Boolean {
        if (!AuthCookieStore.isLoggedIn(context) || id.isBlank()) return false
        val body = NcmClient.get(
            context, "/like",
            mapOf("id" to id, "like" to if (like) "true" else "false")
        ) ?: return false
        return obj(body)?.num("code") == 200L
    }

    /** 登录用户歌单列表：/user/playlist?uid=xxx */
    suspend fun userPlaylists(context: Context): List<NcmHit> {
        if (!AuthCookieStore.isLoggedIn(context)) return emptyList()
        val uid = AuthCookieStore.uid(context).ifBlank { return emptyList() }
        val body = NcmClient.get(context, "/user/playlist", mapOf("uid" to uid, "limit" to "100"))
            ?: return emptyList()
        return obj(body)?.arr("playlists").orEmpty().mapNotNull { el ->
            val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
            NcmHit(id, o.str("name"), "${o.num("trackCount")} 首", o.str("coverImgUrl"), "playlist")
        }
    }

    /** 收藏/取消收藏歌单：t=1 收藏，t=2 取消 */
    suspend fun subscribePlaylist(context: Context, id: String, subscribe: Boolean): Boolean {
        if (!AuthCookieStore.isLoggedIn(context) || id.isBlank()) return false
        val body = NcmClient.get(
            context, "/playlist/subscribe",
            mapOf("id" to id, "t" to if (subscribe) "1" else "2")
        ) ?: return false
        return obj(body)?.num("code") == 200L
    }
}
