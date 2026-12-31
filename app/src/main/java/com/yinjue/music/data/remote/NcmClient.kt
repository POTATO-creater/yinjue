package com.yinjue.music.data.remote

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yinjue.music.util.ApiSourceStore
import com.yinjue.music.util.AuthCookieStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 自建 NeteaseCloudMusicApi 的统一请求层。
 *
 * 所有新功能共用这一层：自动带上用户 Cookie、对平台网关偶发 502 重试一次、
 * 统一 URL 编码与 JSON 解析。纯数据访问，不碰 UI。
 */
object NcmClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun base(context: Context): String = ApiSourceStore.backupBase(context)

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun isBackup(context: Context): Boolean =
        ApiSourceStore.current(context) == ApiSourceStore.BACKUP

    /** 拼查询参数：跳过空值，自动 URL 编码 */
    fun url(context: Context, path: String, params: Map<String, String?>): String {
        val qs = params.entries.filter { !it.value.isNullOrBlank() }
            .joinToString("&") { "${it.key}=${encode(it.value.orEmpty())}" }
        val p = if (path.startsWith("/")) path else "/$path"
        return base(context) + p + if (qs.isBlank()) "" else "?$qs"
    }

    /** 发 GET，失败重试一次；返回原始 JSON 字符串 */
    suspend fun get(context: Context, path: String, params: Map<String, String?> = emptyMap()): String? =
        withContext(Dispatchers.IO) { getText(url(context, path, params), withCookie = true) }

    /** 发 GET（不自动附加 cookie），用于登录前的二维码接口；attempts 可针对易 502 的接口加大重试 */
    suspend fun getAnonymous(
        context: Context,
        path: String,
        params: Map<String, String?> = emptyMap(),
        attempts: Int = 2
    ): String? = withContext(Dispatchers.IO) {
        getText(url(context, path, params), withCookie = false, attempts = attempts)
    }

    fun getText(url: String, withCookie: Boolean = true, cookie: String = "", attempts: Int = 2): String? {
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            try {
                val b = Request.Builder().url(url)
                    .header("User-Agent", "YinJue/1.0 (Android)")
                val c = if (withCookie) cookie else ""
                if (c.isNotBlank()) b.header("Cookie", c)
                client.newCall(b.build()).execute().use { resp ->
                    if (resp.isSuccessful) return resp.body?.string()
                }
            } catch (e: Exception) {
                // 网络异常同样重试
            }
            if (attempt < attempts - 1) Thread.sleep(400)
        }
        return null
    }

    /** 带当前登录态发请求 */
    fun getWithCookie(context: Context, url: String): String? =
        getText(url, withCookie = true, cookie = AuthCookieStore.cookie(context))
}

// ---------------- JSON 纯助手（顶层扩展，R8 安全，不依赖反射） ----------------

fun obj(json: String): JsonObject? = runCatching {
    val root = JsonParser.parseString(json)
    if (root.isJsonObject) root.asJsonObject else null
}.getOrNull()

fun JsonObject.obj(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

fun JsonObject.arr(key: String): JsonArray? =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray

fun JsonObject.str(key: String): String = runCatching {
    val v = get(key) ?: return@runCatching ""
    if (v.isJsonNull) "" else v.asString
}.getOrDefault("")

fun JsonObject.num(key: String, default: Long = 0): Long = runCatching {
    get(key)?.takeIf { !it.isJsonNull }?.asLong ?: default
}.getOrDefault(default)

fun JsonObject.bool(key: String): Boolean = runCatching {
    get(key)?.takeIf { !it.isJsonNull }?.asBoolean ?: false
}.getOrDefault(false)

fun JsonElement?.str(): String = runCatching {
    if (this == null || isJsonNull) "" else asString
}.getOrDefault("")

fun JsonElement?.asJsonObjectOrNull(): JsonObject? =
    this?.takeIf { it.isJsonObject }?.asJsonObject

/** JsonArray 可空时当空数组用（Gson JsonArray 只实现 Iterable，没有标准库 orEmpty） */
fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray()
