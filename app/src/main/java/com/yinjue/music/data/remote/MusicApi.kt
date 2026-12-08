package com.yinjue.music.data.remote

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 音乐接口封装。
 *
 * 只依赖 OkHttp + Gson，不引 Retrofit，省一两百 KB。
 * 所有方法都在 IO 线程执行，返回值直接给上层用。
 */
object MusicApi {

    private const val BASE = "https://api.nxvav.cn/api/music/"

    /** 目前实测可用的平台（tencent/baidu/kuwo 上游失效） */
    val AVAILABLE_SERVERS = listOf("netease" to "网易云", "kugou" to "酷狗")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 搜索歌曲 */
    suspend fun search(server: String, keyword: String): List<Song> = withContext(Dispatchers.IO) {
        if (keyword.isBlank()) return@withContext emptyList()
        val url = BASE.toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("server", server)
            .addQueryParameter("type", "search")
            .addQueryParameter("id", keyword)
            .build()
        val body = getText(url.toString()) ?: return@withContext emptyList()
        parseSongList(body)
    }

    /** 按 ID 取歌曲详情 */
    suspend fun detail(server: String, id: String): Song? = withContext(Dispatchers.IO) {
        val url = BASE.toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("server", server)
            .addQueryParameter("type", "song")
            .addQueryParameter("id", id)
            .build()
        val body = getText(url.toString()) ?: return@withContext null
        parseSongList(body).firstOrNull()
    }

    /** 拉取歌词文本（传入带 auth 的 lrc 链接） */
    suspend fun lyric(lrcUrl: String): String? = withContext(Dispatchers.IO) {
        if (lrcUrl.isBlank()) return@withContext null
        getText(lrcUrl)
    }

    // ---------------- 内部 ----------------

    private fun getText(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "YinJue/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    } catch (e: Exception) {
        null
    }

    /**
     * 解析歌曲数组。
     * 兼容两种字段命名：title/name、author/artist（文档与示例不一致）。
     */
    private fun parseSongList(json: String): List<Song> {
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonArray) return emptyList()
            root.asJsonArray.mapNotNull { el ->
                if (!el.isJsonObject) return@mapNotNull null
                val o = el.asJsonObject
                val title = o.str("title").ifBlank { o.str("name") }
                val author = o.str("author").ifBlank { o.str("artist") }
                val audio = o.str("url")
                val pic = o.str("pic")
                val lrc = o.str("lrc")

                // 没有标题也没有播放链接的脏数据直接丢掉
                if (title.isBlank() && audio.isBlank()) return@mapNotNull null

                val id = Query.param(audio, "id").orEmpty()
                    .ifBlank { Query.param(pic, "id").orEmpty() }
                // 百度/酷我返回 id=undefined，不可用
                if (id.isBlank() || id == "undefined") return@mapNotNull null

                val server = Query.param(audio, "server").orEmpty()
                    .ifBlank { Query.param(pic, "server").orEmpty() }
                    .ifBlank { "netease" }

                Song(
                    title = title,
                    author = author,
                    url = audio,
                    pic = pic,
                    lrc = lrc,
                    server = server,
                    id = id
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.str(key: String): String {
        return try {
            val v = get(key) ?: return ""
            if (v.isJsonNull) "" else v.asString
        } catch (e: Exception) {
            ""
        }
    }
}

/** 从 URL 查询串里取参数，不依赖额外库 */
object Query {
    fun param(url: String, key: String): String? {
        if (url.isBlank()) return null
        val q = url.substringAfter('?', "")
        if (q.isEmpty()) return null
        for (pair in q.split('&')) {
            val kv = pair.split('=', limit = 2)
            if (kv.size == 2 && kv[0] == key) return kv[1]
        }
        return null
    }
}
