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
 * 咪咕音乐免登录接口（对应 musicdl 的 MiguMusicClient 官方通道）。
 *
 * - 搜索：c.musicapp.migu.cn/v1.0/content/search_all.do（明文 JSON）
 * - 解析：c.musicapp.migu.cn/strategy/listen-url/h5/v2.4，响应头带 signature:1 时是
 *   「\xab\xcd\x01 + seed」开头的异或密文，需用固定 KEY 还原（见 [decrypt]）
 * - 歌词：搜索结果里的 lyricUrl 直接是 LRC 文本
 *
 * 酷我解析不到时作为第二顺位兜底。
 */
object MiguApi {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Safari/537.36"

    private val KEY = "Jk8qzuePiJ1qE3mDYhLQ3T73DtDoAhLP".toByteArray(Charsets.UTF_8)

    /** 音质优先级：无损先试，失败再降级 */
    private val LOSSLESS_FLAGS = listOf("SQ", "ZQ", "HQ")
    private val NORMAL_FLAGS = listOf("HQ", "PQ", "LQ")

    data class Format(val formatType: String, val resourceType: String)

    data class Hit(
        val contentId: String,
        val copyrightId: String,
        val name: String,
        val artist: String,
        val formats: List<Format>,
        val lyricUrl: String = ""
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun headers(): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Accept" to "application/json, text/plain, */*",
        "Origin" to "https://h5.nf.migu.cn",
        "Referer" to "https://h5.nf.migu.cn/",
        "ua" to "Android_migu",
        "version" to "6.8.8",
        "channel" to "014021I",
        "subchannel" to "014021I"
    )

    suspend fun search(keyword: String, limit: Int = 6): List<Hit> = withContext(Dispatchers.IO) {
        if (keyword.isBlank()) return@withContext emptyList()
        val sw = """{"song":1,"album":0,"singer":0,"tagSong":1,"mvSong":0,"bestShow":1}"""
        val url = "https://c.musicapp.migu.cn/v1.0/content/search_all.do?text=" +
            URLEncoder.encode(keyword, "UTF-8") +
            "&pageNo=1&pageSize=$limit&isCopyright=1&sort=1&searchSwitch=" +
            URLEncoder.encode(sw, "UTF-8")
        val body = getText(url, headers()) ?: return@withContext emptyList()
        parseSearch(body)
    }

    /** 取直链：按档位挑格式，逐个尝试 */
    suspend fun playUrl(hit: Hit, lossless: Boolean): String? = withContext(Dispatchers.IO) {
        if (hit.contentId.isBlank() || hit.copyrightId.isBlank()) return@withContext null
        val flags = if (lossless) LOSSLESS_FLAGS else NORMAL_FLAGS
        for (flag in flags) {
            val fmt = hit.formats.firstOrNull { it.formatType == flag && it.resourceType.isNotBlank() } ?: continue
            val url = resolveFormat(hit, fmt)
            if (!url.isNullOrBlank()) return@withContext url
        }
        null
    }

    /** 取歌词文本（lyricUrl 返回的就是 LRC） */
    suspend fun lyric(hit: Hit): String? = withContext(Dispatchers.IO) {
        if (hit.lyricUrl.isBlank()) return@withContext null
        getText(hit.lyricUrl, mapOf("User-Agent" to UA, "Referer" to "https://y.migu.cn/"))
    }

    // ---------------- 内部 ----------------

    private fun resolveFormat(hit: Hit, fmt: Format): String? {
        val url = "https://c.musicapp.migu.cn/strategy/listen-url/h5/v2.4" +
            "?contentId=${hit.contentId}&copyrightId=${hit.copyrightId}&resourceType=${fmt.resourceType}" +
            "&netType=01&toneFlag=${fmt.formatType}&scene=&lowerQualityContentId=${hit.contentId}"
        val h = headers().toMutableMap()
        h["Content-Type"] = "application/json;charset=UTF-8"
        h["birth"] = "h5page"
        h["signature"] = "1"
        val raw = getBytes(url, h) ?: return null
        return parseListenUrl(decrypt(raw))
    }

    /**
     * 还原咪咕的「\xab\xcd\x01 + seed」异或密文：
     * plain[i] = (raw[4+i] + seed - key[i % 32]) & 0xFF；明文 JSON 直接原样返回。
     */
    internal fun decrypt(raw: ByteArray): String {
        if (raw.size <= 4) return String(raw, Charsets.UTF_8)
        val magic = (raw[0].toInt() and 0xFF) == 0xAB && (raw[1].toInt() and 0xFF) == 0xCD && (raw[2].toInt() and 0xFF) == 0x01
        if (!magic) return String(raw, Charsets.UTF_8)
        val seed = raw[3].toInt() and 0xFF
        val out = ByteArray(raw.size - 4)
        for (i in out.indices) {
            val k = KEY[i % KEY.size].toInt() and 0xFF
            out[i] = (((raw[4 + i].toInt() and 0xFF) + seed - k) and 0xFF).toByte()
        }
        return String(out, Charsets.UTF_8)
    }

    internal fun parseListenUrl(json: String): String? {
        return try {
            val root = JsonParser.parseString(json)
            root.asJsonObject.getAsJsonObject("data")?.get("url")?.takeIf { !it.isJsonNull }?.asString
                ?.takeIf { it.startsWith("http") }
        } catch (e: Exception) {
            null
        }
    }

    internal fun parseSearch(body: String): List<Hit> {
        return try {
        val root = JsonParser.parseString(body)
        val arr = root.asJsonObject.getAsJsonObject("songResultData")?.getAsJsonArray("result") ?: return emptyList()
        arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val o = el.asJsonObject
            val contentId = o.str("contentId")
            val copyrightId = o.str("copyrightId")
            val name = o.str("name").ifBlank { o.str("songName") }
            if (contentId.isBlank() || copyrightId.isBlank() || name.isBlank()) return@mapNotNull null
            val artist = try {
                o.getAsJsonArray("singers")?.mapNotNull { s ->
                    s.asJsonObject.get("name")?.takeIf { !it.isJsonNull }?.asString
                }?.joinToString(", ").orEmpty()
            } catch (e: Exception) {
                ""
            }
            val formats = ArrayList<Format>()
            for (key in listOf("rateFormats", "newRateFormats", "audioFormats")) {
                val arr2 = o.getAsJsonArray(key) ?: continue
                for (f in arr2) {
                    if (!f.isJsonObject) continue
                    val fo = f.asJsonObject
                    val ft = fo.str("formatType")
                    val rt = fo.str("resourceType")
                    if (ft.isBlank() || rt.isBlank() || ft == "Z3D") continue
                    val candidate = Format(ft, rt)
                    if (formats.none { it.formatType == ft && it.resourceType == rt }) formats += candidate
                }
            }
            Hit(contentId, copyrightId, name, artist, formats, o.str("lyricUrl"))
        }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun getText(url: String, headers: Map<String, String>): String? =
        getBytes(url, headers)?.let { String(it, Charsets.UTF_8) }

    private fun getBytes(url: String, headers: Map<String, String>): ByteArray? = try {
        val b = Request.Builder().url(url)
        for ((k, v) in headers) b.header(k, v)
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.bytes()
        }
    } catch (e: Exception) {
        null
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
