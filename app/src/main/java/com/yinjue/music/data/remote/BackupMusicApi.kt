package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.ApiSourceStore
import com.yinjue.music.util.AudioQualityStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 自建 NeteaseCloudMusicApi 的请求层。
 *
 * 只负责发请求拿原始字符串，解析全交给 [BackupMusicParser]。
 * 网关偶发 502（平台边缘代理波动）时自动重试一次，避免整页搜索白屏。
 * 服务器在海外，部分歌曲可能返回 code=404 无播放链接，此时回退到主源签名链接。
 */
object BackupMusicApi {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun base(context: Context): String = ApiSourceStore.backupBase(context)

    /** 搜索歌曲：/search → 批量补封面（/song/detail）与播放链接（/song/url） */
    suspend fun search(context: Context, keyword: String): List<Song> = withContext(Dispatchers.IO) {
        if (keyword.isBlank()) return@withContext emptyList()
        val b = base(context)
        val kw = URLEncoder.encode(keyword, "UTF-8")
        val body = getText("$b/search?keywords=$kw&type=1&limit=30") ?: return@withContext emptyList()
        val songs = BackupMusicParser.parseSearch(body)
        if (songs.isEmpty()) return@withContext emptyList()

        val ids = songs.joinToString(",") { it.id }
        val level = AudioQualityStore.current(context)
        var result = BackupMusicParser.mergeDetails(songs, getText("$b/song/detail?ids=$ids"))
        // 先按用户所选音质取链接，再用默认 /song/url 补齐空档，最后回退主源签名
        result = BackupMusicParser.mergeUrls(result, getText("$b/song/url/v1?id=$ids&level=$level"))
        val missing = result.filter { it.url.isBlank() }.joinToString(",") { it.id }
        if (missing.isNotBlank()) {
            result = BackupMusicParser.mergeUrls(result, getText("$b/song/url?id=$missing"))
        }
        result.map { s ->
            if (s.url.isBlank()) s.copy(url = AuthSigner.audioUrl("netease", s.id)) else s
        }
    }

    /** 取歌词纯文本：/lyric?id=xxx → lrc.lyric */
    suspend fun lyricText(context: Context, id: String): String? = withContext(Dispatchers.IO) {
        NcmLyricApi.lyric(context, id).original
    }

    /** 取歌词原文与中文翻译 */
    suspend fun lyricBundle(context: Context, id: String) = NcmLyricApi.lyric(context, id)

    /** 失败重试一次；两次都失败返回 null */
    private fun getText(url: String): String? {
        repeat(2) { attempt ->
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "YinJue/1.0 (Android)")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) return resp.body?.string()
                }
            } catch (e: Exception) {
                // 网络异常同样重试一次
            }
            if (attempt == 0) Thread.sleep(250)
        }
        return null
    }
}
