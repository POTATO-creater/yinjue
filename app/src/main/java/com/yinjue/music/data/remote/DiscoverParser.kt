package com.yinjue.music.data.remote

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.PodcastCategory
import com.yinjue.music.data.model.PodcastRadio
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

    // ---------------- 播客全量浏览 ----------------

    /**
     * 播客分类：/dj/catelist → categories[]
     * 每项形如 { id, name, pic56x56Url }
     */
    fun podcastCategories(json: String): List<PodcastCategory> = parseObjects(
        json, "categories"
    ) { o ->
        val id = intStr(o, "id")
        PodcastCategory(
            id = id,
            name = o.str("name"),
            pic = https(o.str("pic56x56Url"))
        ).takeIf { it.id.isNotBlank() }
    }

    /**
     * 分类下热门电台：/dj/radio/hot → djRadios[]
     * 每项形如 { id, name, picUrl, desc, programCount }
     */
    fun podcastRadios(json: String): List<PodcastRadio> = parseObjects(
        json, "djRadios"
    ) { o ->
        val id = intStr(o, "id")
        PodcastRadio(
            id = id,
            name = o.str("name"),
            pic = https(o.str("picUrl")),
            desc = o.str("desc"),
            programCount = o.objInt("programCount")
        ).takeIf { it.id.isNotBlank() }
    }

    /**
     * 电台节目：/dj/program → programs[]
     * 每项形如 { name, mainSong:{id,name}, dj:{nickname}|"字符串", coverUrl }
     * mainSong.id 可接回 nxvav 的 url/lrc 签名链路，实现播放与下载。
     */
    fun radioPrograms(json: String): List<Song> = parseObjects(json, "programs") { o ->
        val mainSong = o.obj("mainSong")
        val id = intStr(mainSong ?: o, "id")
        Song(
            id = id,
            title = o.str("name").ifBlank { mainSong?.str("name").orEmpty() },
            author = djName(o),
            pic = https(o.str("coverUrl")),
            url = AuthSigner.audioUrl("netease", id),
            lrc = AuthSigner.lrcUrl("netease", id),
            server = "netease"
        ).takeIf { it.id.isNotBlank() }
    }

    // ---------------- 歌单详情（我的歌单） ----------------

    /**
     * 网易云歌单：/playlist/detail?id=xxx → playlist{ id, name, trackCount, coverImgUrl, tracks[] }
     * tracks[] 每项形如 { id, name, ar:[{name}], al:{picUrl} }，
     * 转成 Song 后 url/lrc 由 AuthSigner 生成，直接接回 nxvav 播放/下载链路。
     * 歌单不存在、没有曲目或结构异常时返回 null。
     */
    fun playlistDetail(json: String): MyPlaylist? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()
            ?: return null
        val pl = root.obj("playlist") ?: return null
        val id = intStr(pl, "id")
        val name = pl.str("name")
        if (id.isBlank() || name.isBlank()) return null

        val songs = parseObjects(json, "playlist", "tracks") { o ->
            val songId = intStr(o, "id")
            Song(
                id = songId,
                title = o.str("name"),
                author = firstArtist(o, "ar"),
                pic = https(o.obj("al")?.str("picUrl").orEmpty()),
                url = AuthSigner.audioUrl("netease", songId),
                lrc = AuthSigner.lrcUrl("netease", songId),
                server = "netease"
            ).takeIf { it.id.isNotBlank() }
        }
        if (songs.isEmpty()) return null

        return MyPlaylist(
            id = id,
            name = name,
            trackCount = pl.objInt("trackCount").takeIf { it > 0 } ?: songs.size,
            coverUrl = https(pl.str("coverImgUrl")),
            songs = songs
        )
    }

    // ---------------- 内部工具 ----------------

    /**
     * 从指定路径取数组，逐项转成任意类型；结构不对返回空列表，绝不抛异常。
     * [map] 返回 null 的项会被丢弃，方便调用方过滤脏数据。
     */
    private inline fun <reified T> parseObjects(
        json: String,
        vararg path: String,
        map: (JsonObject) -> T?
    ): List<T> {
        return try {
            var el: JsonElement? = JsonParser.parseString(json)
            for (key in path) {
                el = el?.takeIf { it.isJsonObject }?.asJsonObject?.get(key)
            }
            val arr: JsonArray = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            arr.mapNotNull { item ->
                if (!item.isJsonObject) null else map(item.asJsonObject)
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 旧版 Song 数组解析，委托给通用实现 */
    private inline fun parseArray(
        json: String,
        vararg path: String,
        map: (JsonObject) -> Song
    ): List<Song> = parseObjects(json, *path) { o ->
        val song = map(o)
        song.takeIf { it.id.isNotBlank() }
    }

    /** 取 id：网易云的 id 是数字，asString 对数字也返回字面量 */
    private fun intStr(o: JsonObject, key: String): String {
        val v = o.get(key) ?: return ""
        return try {
            if (v.isJsonNull) "" else v.asString
        } catch (e: Exception) {
            ""
        }
    }

    private fun JsonObject.objInt(key: String): Int {
        val v = get(key) ?: return 0
        return try {
            if (v.isJsonNull) 0 else v.asInt
        } catch (e: Exception) {
            0
        }
    }

    /**
     * dj 字段在 /dj/program 里是字符串（"四十只烤翅"），
     * 在 /personalized/djprogram 里是对象（{nickname}）——两种都要兼容。
     */
    private fun djName(program: JsonObject): String {
        val dj = program.get("dj") ?: return ""
        if (dj.isJsonPrimitive) return runCatching { dj.asString }.getOrDefault("")
        if (dj.isJsonObject) {
            val o = dj.asJsonObject
            return o.str("nickname").ifBlank { o.str("name") }
        }
        return ""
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
