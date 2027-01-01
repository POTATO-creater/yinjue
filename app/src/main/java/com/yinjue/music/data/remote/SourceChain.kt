package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.ApiSourceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 解析链路（v1.0.31 重构）。
 *
 * 按「我的 → 解析链路」里启用的顺序依次尝试，前一段失败自动落到下一段：
 *   1. legacy 最早的 nxvav 签名接口（本地 HMAC 签名，v1.0.3 起就在用）
 *   2. self   自建 yinjue-api（/resolve，服务端聚合酷我 / 咪咕 / 网易云并做匹配打分）
 *   3. doc    docs.nxvav.cn 文档接口（search 自带 auth 的直链）
 * 三段全挂时，再用本地直连酷我 → 咪咕兜底（前提是「换源解析」开关打开）。
 *
 * 结果按 song.key 缓存 5 分钟（上游直链有效期有限），避免反复请求。
 * 搜索与歌词也走同一条链路：搜索优先最早接口，空结果落到自建 /search；
 * 歌词按 已有链接 → 本地签名 → 自建 /lyric → 文档搜索 的顺序取。
 */
object SourceChain {

    private data class Entry(val url: String, val at: Long)

    private const val TTL_MS = 5 * 60 * 1000L

    private val cache = ConcurrentHashMap<String, Entry>()

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // ---------------- 缓存 ----------------

    fun cached(song: Song): String? {
        val e = cache[song.key] ?: return null
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            cache.remove(song.key)
            return null
        }
        return e.url
    }

    fun put(song: Song, url: String) {
        if (url.isBlank()) return
        cache[song.key] = Entry(url, System.currentTimeMillis())
    }

    internal fun clear() = cache.clear()

    // ---------------- 搜索 ----------------

    /** 搜索：最早的签名接口优先，没结果再落到自建服务 */
    suspend fun search(ctx: Context?, keyword: String, server: String = "netease"): List<Song> {
        if (keyword.isBlank()) return emptyList()
        val order = ctx?.let { ApiSourceStore.chain(it) } ?: listOf(ApiSourceStore.LEGACY, ApiSourceStore.SELF, ApiSourceStore.DOC)
        for (stage in order) {
            val list = when (stage) {
                ApiSourceStore.LEGACY -> runCatching { MusicApi.search(server, keyword) }.getOrNull()
                ApiSourceStore.SELF -> if (ctx != null) runCatching { SelfApi.search(ctx, keyword) }.getOrNull() else null
                ApiSourceStore.DOC -> runCatching { DocMusicApi.search(keyword) }.getOrNull()
                else -> null
            }.orEmpty()
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    // ---------------- 直链 ----------------

    /**
     * 取可播放直链。返回 null 表示整条链路都没找到。
     * 每次成功都会写入缓存（[cached] 可先查一次，省掉失败重试的时间）。
     */
    suspend fun resolve(ctx: Context, song: Song, lossless: Boolean): String? {
        cached(song)?.let { return it }
        if (song.url.isNotBlank() && song.url.startsWith("http")) {
            put(song, song.url)
            return song.url
        }
        val title = song.title.trim()
        if (title.isBlank()) return null

        for (stage in ApiSourceStore.chain(ctx)) {
            val url = when (stage) {
                ApiSourceStore.LEGACY -> legacyResolve(song)
                ApiSourceStore.SELF -> SelfApi.resolve(ctx, title, song.author, lossless)
                ApiSourceStore.DOC -> DocMusicApi.resolve(title, song.author)
                else -> null
            }
            if (!url.isNullOrBlank()) {
                put(song, url)
                return url
            }
        }

        // 最后兜底：本地直连酷我 → 咪咕（受「换源解析」开关控制）
        CrossSourceResolver.localFallback(ctx, song, lossless)?.let { url ->
            put(song, url)
            return url
        }
        return null
    }

    /** 最早接口：用本地 HMAC 签名按歌曲 ID 直接取直链，并探活一次避免把死链回给播放器 */
    private suspend fun legacyResolve(song: Song): String? {
        if (song.server == "self" || song.server == "local" || song.id.isBlank()) return null
        val url = AuthSigner.audioUrl(song.server, song.id)
        return if (probe(url)) url else null
    }

    /** GET Range 探活：200 / 206 才算活链 */
    private suspend fun probe(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "YinJue/1.0 (Android)")
                .header("Range", "bytes=0-1023")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                resp.code == 200 || resp.code == 206
            }
        } catch (e: Exception) {
            false
        }
    }

    // ---------------- 歌词 ----------------

    suspend fun lyric(ctx: Context, song: Song): String? {
        if (song.server == "local") return null
        // 1) 搜索时已经拿到带 auth 的歌词链接
        if (song.lrc.isNotBlank() && song.lrc.startsWith("http")) {
            MusicApi.lyric(song.lrc)?.let { if (it.isNotBlank()) return it }
        }
        for (stage in ApiSourceStore.chain(ctx)) {
            val text = when (stage) {
                ApiSourceStore.LEGACY -> if (song.server != "self" && song.id.isNotBlank()) {
                    MusicApi.lyric(AuthSigner.lrcUrl(song.server, song.id))
                } else null
                ApiSourceStore.SELF -> {
                    // 自建搜索结果 id 形如「kuwo:123」，服务端可直接按 source + id 取
                    if (song.server == "self" && song.id.contains(":")) {
                        val src = song.id.substringBefore(":")
                        val rid = song.id.substringAfter(":")
                        SelfApi.lyric(ctx, song.title, song.author, src, rid)
                    } else {
                        SelfApi.lyric(ctx, song.title, song.author)
                    }
                }
                ApiSourceStore.DOC -> docLyric(song)
                else -> null
            }
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private suspend fun docLyric(song: Song): String? {
        if (song.lrc.isNotBlank() && song.lrc.startsWith("http")) return MusicApi.lyric(song.lrc)
        val keyword = listOf(song.title, song.author).filter { it.isNotBlank() }.joinToString(" ")
        if (keyword.isBlank()) return null
        val hits = DocMusicApi.search(keyword).filter { it.lrc.isNotBlank() }
        val best = CrossSourceMatcher.pickBestSong(hits, song.title, song.author) ?: return null
        if (!CrossSourceMatcher.artistMatches(song.author, best.author)) return null
        return MusicApi.lyric(best.lrc)
    }
}
