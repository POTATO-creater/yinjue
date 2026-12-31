package com.yinjue.music.data.remote

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 酷我音乐免登录接口（对应 musicdl 的 KuwoMusicClient 官方解析通道）。
 *
 * - 搜索：www.kuwo.cn/search/searchMusicBykeyWord
 * - 解析：mobi.kuwo.cn/mobi.s，q 参数要过 [KuwoCrypto] 加密，返回文本里带直链
 * - 歌词：m.kuwo.cn/newh5/singles/songinfoandlrc
 *
 * 这条通道不需要任何账号，VIP 歌曲也能拿到无损 FLAC 链接，是「换源播放」的主力。
 */
object KuwoApi {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    data class Hit(
        val rid: String,
        val name: String,
        val artist: String,
        val album: String,
        val durationSec: Int
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 按关键词搜索，返回最多 [limit] 条 */
    suspend fun search(keyword: String, limit: Int = 6): List<Hit> = withContext(Dispatchers.IO) {
        if (keyword.isBlank()) return@withContext emptyList()
        val url = "http://www.kuwo.cn/search/searchMusicBykeyWord" +
            "?vipver=1&client=kt&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json" +
            "&mobi=1&issubtitle=1&show_copyright_off=1&pn=0&rn=$limit&all=" +
            URLEncoder.encode(keyword, "UTF-8")
        val body = getText(url, UA, "https://www.kuwo.cn/") ?: return@withContext emptyList()
        parseSearch(body)
    }

    /** 取播放直链：优先无损 flac，失败退回 mp3 */
    suspend fun playUrl(rid: String, lossless: Boolean): String? = withContext(Dispatchers.IO) {
        if (rid.isBlank()) return@withContext null
        val formats = if (lossless) listOf("flac", "mp3") else listOf("mp3")
        for (fmt in formats) {
            val url = resolveFormat(rid, fmt)
            if (!url.isNullOrBlank()) return@withContext url
        }
        null
    }

    /** 歌词（LRC 文本），取不到返回 null */
    suspend fun lyric(rid: String): String? = withContext(Dispatchers.IO) {
        if (rid.isBlank()) return@withContext null
        val body = getText(
            "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=$rid",
            UA, "https://m.kuwo.cn/"
        ) ?: return@withContext null
        parseLyric(body)
    }

    // ---------------- 内部 ----------------

    private fun resolveFormat(rid: String, format: String): String? {
        val query = "user=0&corp=kuwo&source=kwplayer_ar_5.1.0.0_B_jiakong_vh.apk&p2p=1" +
            "&type=convert_url2&sig=0&format=$format&rid=$rid"
        val q = URLEncoder.encode(KuwoCrypto.encryptQuery(query), "UTF-8")
        val body = getText("http://mobi.kuwo.cn/mobi.s?f=kuwo&q=$q", "okhttp/3.10.0", null) ?: return null
        val url = Regex("http[^\\s\"']+").find(body)?.value?.trim().orEmpty()
        return url.takeIf { it.startsWith("http") }
    }

    private fun getText(url: String, ua: String, referer: String?): String? {
        return try {
            val b = Request.Builder().url(url).header("User-Agent", ua)
            if (referer != null) b.header("Referer", referer)
            client.newCall(b.build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        } catch (e: Exception) {
            null
        }
    }

    internal fun parseSearch(body: String): List<Hit> {
        return try {
        val root = JsonParser.parseString(body)
        if (!root.isJsonObject) return emptyList()
        val arr = root.asJsonObject.getAsJsonArray("abslist") ?: return emptyList()
        arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val o = el.asJsonObject
            val rid = o.str("MUSICRID").removePrefix("MUSIC_").ifBlank { o.str("DC_TARGETID") }
            val name = o.str("SONGNAME").ifBlank { o.str("NAME") }
            if (rid.isBlank() || name.isBlank()) return@mapNotNull null
            Hit(
                rid = rid,
                name = name,
                artist = o.str("ARTIST"),
                album = o.str("ALBUM"),
                durationSec = o.str("DURATION").toIntOrNull() ?: 0
            )
        }
        } catch (e: Exception) {
            emptyList()
        }
    }

    internal fun parseLyric(body: String): String? {
        return try {
        val root = JsonParser.parseString(body)
        val data = root.asJsonObject.getAsJsonObject("data") ?: return null
        val list = data.getAsJsonArray("lrclist") ?: return null
        if (list.size() == 0) return null
        val sb = StringBuilder()
        for (el in list) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            val text = o.str("lineLyric")
            val t = o.str("time").toDoubleOrNull() ?: continue
            if (text.isBlank()) continue
            val ms = (t * 1000).toLong().coerceAtLeast(0L)
            val min = ms / 60000
            val sec = (ms % 60000) / 1000
            val cent = (ms % 1000) / 10
            sb.append('[').append(pad2(min)).append(':').append(pad2(sec)).append('.').append(pad2(cent)).append("]")
                .append(text).append('\n')
        }
        sb.toString().ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private fun pad2(n: Long): String = if (n < 10) "0$n" else n.toString()

    private fun JsonObject.str(key: String): String {
        return try {
            val v = get(key) ?: return ""
            if (v.isJsonNull) "" else v.asString
        } catch (e: Exception) {
            ""
        }
    }
}
