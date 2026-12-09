package com.yinjue.music.data.remote

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.data.model.Song

/**
 * 发现页接口返回值的纯解析器。
 *
 * 单独拆出来是因为这里全是字符串处理，不碰网络，可以在 JVM 上直接单测，
 * 不必连真机或模拟器。DiscoverApi 只负责把响应体交给这里。
 *
 * 三个接口来自 NeteaseCloudMusicApiEnhanced（gbclstudio 公共实例），
 * 返回的都是网易云原始结构，字段命名不统一，所以每个接口各写一套取值逻辑。
 */
object DiscoverParser {

    /**
     * 每日推荐：/recommend/songs → data.dailySongs[]
     * 每项形如 { name, id, ar:[{name}], al:{picUrl} }
     */
    fun dailySongs(json: String): List<Song> = parseArray(json, "data", "dailySongs") { o ->
        val id = o.str("id")
        Song(
            id = id,
            title = o.str("name"),
            author = firstArtist(o, "ar"),
            pic = https(o.obj("al")?.str("picUrl").orEmpty()),
            url = AuthSigner.audioUrl("netease", id),
            lrc = AuthSigner.lrcUrl("netease", id),
            server = "netease"
        )
    }

    /**
     * 推荐新歌：/personalized/newsong → result[]
     * 每项形如 { id, name, song:{ artists:[{name}], album:{picUrl} } }
     */
    fun newSongs(json: String): List<Song> = parseArray(json, "result") { o ->
        val id = o.str("id")
        val song = o.obj("song")
        Song(
            id = id,
            title = song?.str("name").orEmpty().ifBlank { o.str("name") },
            author = song?.let { firstArtist(it, "artists") }.orEmpty(),
            pic = https(song?.obj("album")?.str("picUrl").orEmpty()),
            url = AuthSigner.audioUrl("netease", id),
            lrc = AuthSigner.lrcUrl("netease", id),
            server = "netease"
        )
    }

    /**
     * 推荐播客节目：/personalized/djprogram → result[]
     * 每项形如 { name, program:{ name, mainSong:{id,name}, dj:{nickname}, coverUrl } }
     * 只有 mainSong.id 是可播放的歌曲 id —— 用它接回 nxvav 链路。
     */
    fun podcastPrograms(json: String): List<Song> = parseArray(json, "result") { o ->
        val program = o.obj("program") ?: o
        val mainSong = program.obj("mainSong")
        val id = mainSong?.str("id").orEmpty()
        Song(
            id = id,
            title = program.str("name").ifBlank { mainSong?.str("name").orEmpty() },
            author = program.obj("dj")?.str("nickname").orEmpty(),
            pic = https(program.str("coverUrl").ifBlank { o.str("picUrl") }),
            url = AuthSigner.audioUrl("netease", id),
            lrc = AuthSigner.lrcUrl("netease", id),
            server = "netease"
        )
    }

    // ---------------- 内部工具 ----------------

    /**
     * 从 json 里取出指定路径下的数组，逐项交给 [map] 转成 Song。
     * 任何一步结构不对（缺字段、类型不符、解析异常）都返回空列表，绝不抛异常给上层。
     */
    private inline fun parseArray(
        json: String,
        vararg path: String,
        map: (JsonObject) -> Song
    ): List<Song> {
        return try {
            var el: JsonElement? = JsonParser.parseString(json)
            for (key in path) {
                el = el?.takeIf { it.isJsonObject }?.asJsonObject?.get(key)
            }
            val arr: JsonArray = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            arr.mapNotNull { item ->
                if (!item.isJsonObject) return@mapNotNull null
                val song = map(item.asJsonObject)
                // 没有 id 就没有播放链接，是脏数据，丢掉
                song.takeIf { it.id.isNotBlank() }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.str(key: String): String {
        return try {
            val v = get(key) ?: return ""
            if (v.isJsonNull) "" else v.asString
        } catch (e: Exception) {
            ""
        }
    }

    /** 取歌手：ar / artists 数组的第一个元素的 name */
    private fun firstArtist(o: JsonObject, key: String): String {
        val arr = o.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return ""
        val first = arr.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return ""
        return first.str("name")
    }

    /** 网易云返回的图片直链多为 http://，Android 9+ 默认拦截明文流量，统一升级为 https */
    private fun https(url: String): String =
        if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
}
