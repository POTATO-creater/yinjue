package com.yinjue.music.data.remote

import com.yinjue.music.data.model.NcmComment
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.util.Format

/**
 * 自建 API 的纯 JSON 解析函数集合。
 *
 * 不碰网络、不碰 Context，API 层只管取字符串，这里只管解析，
 * 便于单测直接喂真实返回的样例 JSON。
 */
object NcmParsers {

    fun suggestions(json: String): List<String> {
        val result = obj(json)?.obj("result") ?: return emptyList()
        val out = ArrayList<String>()
        result.arr("songs")?.forEach { el ->
            val o = el.asJsonObjectOrNull() ?: return@forEach
            val name = o.str("name")
            val artist = o.arr("artists")?.firstOrNull()?.asJsonObjectOrNull()?.str("name").orEmpty()
            val label = if (artist.isBlank()) name else "$name - $artist"
            if (label.isNotBlank()) out.add(label)
        }
        result.arr("artists")?.forEach { el ->
            val name = el.asJsonObjectOrNull()?.str("name").orEmpty()
            if (name.isNotBlank()) out.add(name)
        }
        return out.distinct().take(10)
    }

    fun hotWords(json: String): List<String> {
        val root = obj(json) ?: return emptyList()
        val arr = root.arr("data") ?: root.obj("result")?.arr("hots") ?: return emptyList()
        return arr.mapNotNull { el ->
            el.asJsonObjectOrNull()?.str("searchWord")?.takeIf { it.isNotBlank() }
        }.take(20)
    }

    fun hits(json: String, type: Int): List<NcmHit> {
        val result = obj(json)?.obj("result") ?: return emptyList()
        return when (type) {
            1 -> result.arr("songs").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
                NcmHit(
                    id = id,
                    title = o.str("name"),
                    subtitle = o.arr("artists").orEmpty().joinToString(" / ") {
                        it.asJsonObjectOrNull()?.str("name").orEmpty()
                    }.ifBlank { "未知歌手" },
                    pic = o.obj("album")?.str("picUrl").orEmpty(),
                    kind = "song"
                )
            }
            10 -> result.arr("albums").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                NcmHit(id, o.str("name"), o.obj("artist")?.str("name").orEmpty(), o.str("picUrl"), "album")
            }
            100 -> result.arr("artists").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                NcmHit(id, o.str("name"), "歌手", o.str("picUrl"), "artist")
            }
            1000 -> result.arr("playlists").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                NcmHit(id, o.str("name"), o.obj("creator")?.str("nickname").orEmpty(), o.str("coverImgUrl"), "playlist")
            }
            1009 -> result.arr("djRadios").orEmpty().mapNotNull { el ->
                val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
                val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                NcmHit(id, o.str("name"), o.obj("dj")?.str("nickname").orEmpty(), o.str("picUrl"), "radio")
            }
            else -> emptyList()
        }
    }

    fun comments(json: String): List<NcmComment> {
        val o = obj(json) ?: return emptyList()
        val hot = o.arr("hotComments").orEmpty().mapNotNull { parseComment(it, true) }
        val latest = o.arr("comments").orEmpty().mapNotNull { parseComment(it, false) }
        return (hot + latest).distinctBy { it.id }
    }

    private fun parseComment(
        el: com.google.gson.JsonElement,
        isHot: Boolean
    ): NcmComment? {
        val o = el.asJsonObjectOrNull() ?: return null
        val content = o.obj("content")?.str("content").orEmpty()
        if (content.isBlank()) return null
        val time = o.num("time")
        return NcmComment(
            id = o.str("commentId"),
            author = o.obj("user")?.str("nickname").orEmpty().ifBlank { "网易云用户" },
            avatar = o.obj("user")?.str("avatarUrl").orEmpty(),
            content = content,
            timeText = if (time > 0) Format.date(time) else "",
            likedCount = o.num("likedCount").toInt(),
            isHot = isHot
        )
    }

    fun ranks(json: String): List<NcmHit> = obj(json)?.arr("list").orEmpty().mapNotNull { el ->
        val o = el.asJsonObjectOrNull() ?: return@mapNotNull null
        val id = o.str("id").takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
        val name = o.str("name")
        if (name.isBlank()) return@mapNotNull null
        val sub = listOf(o.str("updateFrequency"), o.str("description"))
            .firstOrNull { it.isNotBlank() }.orEmpty()
        NcmHit(id, name, sub, o.str("coverImgUrl"), "rank_tracks")
    }

    fun lyricBundle(json: String): NcmLyricApi.LyricBundle {
        val o = obj(json) ?: return NcmLyricApi.LyricBundle(null, null)
        return NcmLyricApi.LyricBundle(
            original = o.obj("lrc")?.str("lyric")?.takeIf { it.isNotBlank() },
            translation = o.obj("tlyric")?.str("lyric")?.takeIf { it.isNotBlank() }
        )
    }
}
