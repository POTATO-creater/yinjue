package com.yinjue.music.data.remote

import com.google.gson.JsonParser
import com.yinjue.music.data.model.UpdateInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 拉取更新清单。
 *
 * 为什么用「静态 JSON」而不是自己搭接口：
 * 这个 App 没有后端，也没必要为了更新功能专门买个服务器。
 * 把 update.json 和 APK 放到任意一个能直链的地方（GitHub Releases、对象存储、
 * 甚至自己的静态站点）就够了，维护成本最低。
 *
 * 清单格式（字段全部可选，缺谁用默认值）：
 * {
 *   "versionCode": 6,
 *   "versionName": "1.0.5",
 *   "url": "https://xxx/yinjue-1.0.5.apk",
 *   "size": 3709750,
 *   "changelog": "修复启动闪退\n新增应用内更新",
 *   "force": false
 * }
 *
 * 解析刻意用 JsonParser 手动取字段，不用 data class 反序列化：
 * 少一层 Gson 反射，也就少一个「混淆后解析不出来」的坑。
 */
object UpdateApi {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 同步请求，调用方必须在 IO 线程。
     * @return 解析成功的版本信息；网络失败/格式错误返回 null（交给上层给一句人话提示）
     */
    fun fetch(manifestUrl: String): UpdateInfo? {
        if (manifestUrl.isBlank()) return null

        val request = Request.Builder()
            .url(manifestUrl)
            // 更新清单必须拿最新的，别让中间层缓存
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "YinJue-Android")
            .build()

        val body = runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        }.getOrNull() ?: return null

        return parse(body)
    }

    fun parse(body: String?): UpdateInfo? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            val obj = JsonParser.parseString(body).asJsonObject
            UpdateInfo(
                versionCode = obj.get("versionCode")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                versionName = obj.get("versionName")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                size = obj.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                changelog = obj.get("changelog")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                force = obj.get("force")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                minVersionCode = obj.get("minVersionCode")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            )
        }.getOrNull()
    }
}
