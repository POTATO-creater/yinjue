package com.yinjue.music.data.remote

import com.yinjue.music.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 发现页数据接口。
 *
 * 数据源：NeteaseCloudMusicApiEnhanced（github.com/TH911/NeteaseCloudMusicApi），
 * 这里用 gbclstudio 的公共实例，免登录即可调用推荐与播客接口，实测可用。
 *
 * 设计要点：
 * - 只负责「发请求拿原始字符串」，解析全交给 DiscoverParser（纯函数、可单测）。
 * - 失败一律返回空列表，不抛异常 —— 发现页是锦上添花，绝不能因为接口挂了影响主流程。
 * - 和 MusicApi 一样只用 OkHttp + Gson，不引新依赖，符合「越小越好」。
 */
object DiscoverApi {

    private const val BASE = "https://ncm-api.prod.gbclstudio.cn"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 每日推荐歌曲 */
    suspend fun dailySongs(): List<Song> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/recommend/songs") ?: return@withContext emptyList()
        DiscoverParser.dailySongs(body)
    }

    /** 推荐新歌 */
    suspend fun newSongs(): List<Song> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/personalized/newsong") ?: return@withContext emptyList()
        DiscoverParser.newSongs(body)
    }

    /** 推荐播客节目 */
    suspend fun podcastPrograms(): List<Song> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/personalized/djprogram") ?: return@withContext emptyList()
        DiscoverParser.podcastPrograms(body)
    }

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
}
