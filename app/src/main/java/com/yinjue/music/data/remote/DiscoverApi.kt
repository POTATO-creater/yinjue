package com.yinjue.music.data.remote

import com.yinjue.music.data.model.PlaylistLoadResult
import com.yinjue.music.data.model.PodcastCategory
import com.yinjue.music.data.model.PodcastRadio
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

    /** 推荐播客节目（首页推荐区用） */
    suspend fun podcastPrograms(): List<Song> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/personalized/djprogram") ?: return@withContext emptyList()
        DiscoverParser.podcastPrograms(body)
    }

    /** 播客全部分类（/dj/catelist → categories[]） */
    suspend fun podcastCategories(): List<PodcastCategory> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/dj/catelist") ?: return@withContext emptyList()
        DiscoverParser.podcastCategories(body)
    }

    /** 某分类下的热门电台（/dj/radio/hot?cateId= → djRadios[]） */
    suspend fun radiosByCategory(cateId: String): List<PodcastRadio> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/dj/radio/hot?cateId=$cateId&limit=30")
            ?: return@withContext emptyList()
        DiscoverParser.podcastRadios(body)
    }

    /** 某电台的节目列表（/dj/program?rid= → programs[]，转成可播放的 Song） */
    suspend fun programsOfRadio(rid: String): List<Song> = withContext(Dispatchers.IO) {
        val body = getText("$BASE/dj/program?rid=$rid&limit=30")
            ?: return@withContext emptyList()
        DiscoverParser.radioPrograms(body)
    }

    /**
     * 网易云歌单详情：/playlist/detail?id=xxx → 歌单元信息 + 完整曲目。
     * 区分「歌单不存在（404）」与「网络失败」，方便界面给出准确提示。
     */
    suspend fun playlistDetail(id: String): PlaylistLoadResult = withContext(Dispatchers.IO) {
        val (code, body) = getResponse("$BASE/playlist/detail?id=$id")
        if (body == null) {
            return@withContext if (code == 404) PlaylistLoadResult.NotFound
            else PlaylistLoadResult.NetworkError
        }
        val playlist = DiscoverParser.playlistDetail(body)
            ?: return@withContext PlaylistLoadResult.NotFound
        PlaylistLoadResult.Ok(playlist)
    }

    private fun getText(url: String): String? = getResponse(url).second

    /** 返回 HTTP 状态码与响应体；网络异常时状态码为 -1 */
    private fun getResponse(url: String): Pair<Int, String?> = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "YinJue/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            resp.code to (if (resp.isSuccessful) resp.body?.string() else null)
        }
    } catch (e: Exception) {
        -1 to null
    }
}
