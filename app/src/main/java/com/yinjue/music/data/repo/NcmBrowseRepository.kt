package com.yinjue.music.data.repo

import android.content.Context
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.remote.NcmClient
import com.yinjue.music.data.remote.NcmPlaylistApi
import com.yinjue.music.data.remote.NcmSearchApi
import com.yinjue.music.data.remote.arr
import com.yinjue.music.data.remote.asJsonObjectOrNull
import com.yinjue.music.data.remote.obj
import com.yinjue.music.data.remote.orEmpty
import com.yinjue.music.data.remote.str

/**
 * 通用内容浏览的数据入口：按 kind 把自建 API 的各类列表统一成 [NcmHit]。
 * UI 只负责展示与点击分发，第二、三步的新列表在此追加分支即可。
 */
object NcmBrowseRepository {

    const val KIND_HOT = "hot"
    const val KIND_SEARCH_TYPE = "search_type"
    const val KIND_ALBUM = "album"
    const val KIND_ARTIST = "artist"
    const val KIND_PLAYLIST = "playlist"

    suspend fun browse(
        context: Context,
        kind: String,
        query: String = "",
        id: String = "",
        type: Int = 1
    ): List<NcmHit> {
        return when (kind) {
        KIND_HOT -> NcmSearchApi.hotSearch(context).map { NcmHit(id = it, title = it, subtitle = "热搜", kind = "hot_keyword") }

        KIND_SEARCH_TYPE -> NcmSearchApi.searchType(context, query, type)

        KIND_ALBUM -> {
            val body = NcmClient.get(context, "/album", mapOf("id" to id)) ?: return emptyList()
            val album = obj(body) ?: return emptyList()
            album.arr("songs").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val sid = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
                NcmHit(
                    id = sid,
                    title = o.str("name"),
                    subtitle = o.arr("ar").orEmpty().joinToString(" / ") { it.asJsonObjectOrNull()?.str("name").orEmpty() },
                    pic = album.str("picUrl"),
                    kind = "song"
                )
            }
        }

        KIND_ARTIST -> {
            val body = NcmClient.get(context, "/artist/top/song", mapOf("id" to id)) ?: return emptyList()
            obj(body)?.arr("songs").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val sid = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
                NcmHit(
                    id = sid,
                    title = o.str("name"),
                    subtitle = o.obj("al")?.str("name").orEmpty(),
                    pic = o.obj("al")?.str("picUrl").orEmpty(),
                    kind = "song"
                )
            }
        }

        KIND_PLAYLIST -> NcmPlaylistApi.tracks(context, id).map { s ->
            NcmHit(id = s.id, title = s.title, subtitle = s.author, pic = s.pic, kind = "song")
        }

        else -> emptyList()
        }
    }
}
