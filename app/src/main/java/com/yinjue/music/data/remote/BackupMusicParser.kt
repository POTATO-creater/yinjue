package com.yinjue.music.data.remote

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.data.model.Song

/**
 * 自建 NeteaseCloudMusicApi 的纯解析函数。
 *
 * 与 nxvav 的封装结构不同，这里返回的是网易云原始 JSON：
 * - /search      → result.songs[]（name / artists[] / album.picId）
 * - /song/detail → songs[]（al.picUrl）
 * - /song/url    → data[]（id / code / url）
 * - /lyric       → lrc.lyric
 *
 * 所有函数都是纯函数，不碰网络与 Context，便于单测。
 */
object BackupMusicParser {

    /** 备用源歌词标记：不是真实 URL，由 MusicRepository 与 DownloadEngine 识别后走 /lyric */
    private const val LYRIC_PREFIX = "ncm://lyric?id="

    fun lyricRef(id: String): String = LYRIC_PREFIX + id

    fun isLyricRef(lrc: String): Boolean = lrc.startsWith(LYRIC_PREFIX)

    fun idFromLyricRef(lrc: String): String = lrc.substringAfter(LYRIC_PREFIX)

    /** 解析 /search 的歌曲列表；封面和播放链接随后由 mergeDetails / mergeUrls 补齐 */
    fun parseSearch(json: String): List<Song> {
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return emptyList()
            val songs = root.asJsonObject.obj("result")?.arr("songs") ?: return emptyList()
            songs.mapNotNull { el ->
                if (!el.isJsonObject) return@mapNotNull null
                val o = el.asJsonObject
                val id = o.str("id")
                if (id.isBlank() || id == "0") return@mapNotNull null
                val title = o.str("name")
                val author = o.arr("artists")?.firstOrNull()?.asJsonObject?.str("name").orEmpty()
                if (title.isBlank()) return@mapNotNull null
                Song(
                    title = title,
                    author = author,
                    url = "",
                    pic = "",
                    lrc = lyricRef(id),
                    server = "netease",
                    id = id
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 用 /song/detail 的 al.picUrl 补封面；失败返回原列表 */
    fun mergeDetails(songs: List<Song>, json: String?): List<Song> {
        if (json.isNullOrBlank() || songs.isEmpty()) return songs
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return songs
            val picById = HashMap<String, String>()
            root.asJsonObject.arr("songs")?.forEach { el ->
                if (!el.isJsonObject) return@forEach
                val o = el.asJsonObject
                val id = o.str("id")
                val pic = o.obj("al")?.str("picUrl").orEmpty()
                if (id.isNotBlank() && pic.isNotBlank()) picById[id] = pic
            }
            songs.map { s -> picById[s.id]?.let { s.copy(pic = it) } ?: s }
        } catch (e: Exception) {
            songs
        }
    }

    /** 用 /song/url 的 data[] 补播放链接；code != 200 或 url 为空的保留空串 */
    fun mergeUrls(songs: List<Song>, json: String?): List<Song> {
        if (json.isNullOrBlank() || songs.isEmpty()) return songs
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return songs
            val urlById = HashMap<String, String>()
            root.asJsonObject.arr("data")?.forEach { el ->
                if (!el.isJsonObject) return@forEach
                val o = el.asJsonObject
                val id = o.str("id")
                val code = o.str("code")
                val url = o.str("url")
                if (id.isNotBlank() && code == "200" && url.isNotBlank()) urlById[id] = url
            }
            songs.map { s -> urlById[s.id]?.let { s.copy(url = it) } ?: s }
        } catch (e: Exception) {
            songs
        }
    }

    /** 从 /lyric 的 lrc.lyric 取纯 LRC 文本 */
    fun parseLyric(json: String): String? {
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return null
            val text = root.asJsonObject.obj("lrc")?.str("lyric").orEmpty()
            text.ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String) =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(key: String): String {
        return try {
            val v = get(key) ?: return ""
            if (v.isJsonNull) "" else v.asString
        } catch (e: Exception) {
            ""
        }
    }
}
