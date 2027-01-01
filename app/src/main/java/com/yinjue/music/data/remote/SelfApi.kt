package com.yinjue.music.data.remote

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.ApiSourceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 自建 yinjue-api（解析链路第二段）的客户端。
 *
 * 服务端聚合酷我 / 咪咕 / 网易云通道，统一返回 { ok, data }：
 * - /search  → data.items[]（source / id / title / artist / cover ...）
 * - /resolve → data.chosen.url（已经过服务端匹配打分 + 歌手一致性校验）
 * - /lyric   → data.lrc
 *
 * 这里只做「发请求 + 取字段」，匹配打分全在服务端，客户端不重复实现。
 */
object SelfApi {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun url(ctx: Context, path: String, params: Map<String, String>): String? {
        val base = ApiSourceStore.selfBase(ctx).toHttpUrlOrNull() ?: return null
        val b = base.newBuilder().addPathSegment(path.trimStart('/'))
        params.forEach { (k, v) -> if (v.isNotBlank()) b.addQueryParameter(k, v) }
        val code = ApiSourceStore.selfCode(ctx)
        if (code.isNotBlank()) b.addQueryParameter("sharecode", code)
        return b.build().toString()
    }

    suspend fun search(ctx: Context, keyword: String, limit: Int = 20): List<Song> =
        withContext(Dispatchers.IO) {
            if (keyword.isBlank()) return@withContext emptyList()
            val u = url(ctx, "/search", mapOf("q" to keyword, "limit" to limit.toString()))
                ?: return@withContext emptyList()
            val body = getText(u) ?: return@withContext emptyList()
            parseItems(body)
        }

    /** 取直链；服务端全部源失败时返回 null */
    suspend fun resolve(ctx: Context, title: String, artist: String, lossless: Boolean): String? =
        withContext(Dispatchers.IO) {
            if (title.isBlank()) return@withContext null
            val u = url(
                ctx,
                "/resolve",
                mapOf(
                    "title" to title,
                    "artist" to artist,
                    "lossless" to if (lossless) "1" else "0"
                )
            ) ?: return@withContext null
            val body = getText(u) ?: return@withContext null
            parseChosenUrl(body)
        }

    suspend fun lyric(
        ctx: Context,
        title: String,
        artist: String,
        source: String = "",
        id: String = ""
    ): String? = withContext(Dispatchers.IO) {
            if (title.isBlank() && (source.isBlank() || id.isBlank())) return@withContext null
            val u = url(
                ctx,
                "/lyric",
                mapOf("title" to title, "artist" to artist, "source" to source, "id" to id)
            ) ?: return@withContext null
            val body = getText(u) ?: return@withContext null
            parseLyric(body)
        }

    // ---------------- 解析（纯逻辑，单测覆盖） ----------------

    internal fun parseItems(json: String): List<Song> = runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        if (!root.bool("ok")) return emptyList()
        val arr = root.getAsJsonObject("data")?.getAsJsonArray("items") ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el.asJsonObject
            val title = o.str("title")
            val src = o.str("source")
            val sid = o.str("id")
            if (title.isBlank() || src.isBlank() || sid.isBlank()) return@mapNotNull null
            Song(
                title = title,
                author = o.str("artist"),
                url = "",
                pic = o.str("cover"),
                lrc = "",
                server = "self",
                // 保留「源:id」，歌词接口可直接复用，不必再匹配一次
                id = "$src:$sid"
            )
        }
    }.getOrDefault(emptyList())

    internal fun parseChosenUrl(json: String): String? = runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        if (!root.bool("ok")) return null
        val chosen = root.getAsJsonObject("data")?.get("chosen") ?: return null
        if (chosen.isJsonNull) return null
        chosen.asJsonObject.str("url").takeIf { it.startsWith("http") }
    }.getOrNull()

    internal fun parseLyric(json: String): String? = runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        if (!root.bool("ok")) return null
        root.getAsJsonObject("data")?.str("lrc")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    // ---------------- 网络 ----------------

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

    private fun JsonObject.str(key: String): String {
        val v = get(key) ?: return ""
        if (v.isJsonNull) return ""
        return try {
            v.asString
        } catch (e: Exception) {
            ""
        }
    }

    private fun JsonObject.bool(key: String): Boolean = try {
        val v = get(key)
        v != null && !v.isJsonNull && v.asBoolean
    } catch (e: Exception) {
        false
    }
}
