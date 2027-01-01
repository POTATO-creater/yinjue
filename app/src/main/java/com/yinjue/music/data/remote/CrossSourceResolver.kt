package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.ResolvePrefs

/**
 * 换源解析的对外入口（v1.0.31 起只是 [SourceChain] 的薄壳）。
 *
 * 真正的链路顺序（最早签名源 → 自建 yinjue-api → nxvav 文档接口 → 本地酷我/咪咕）
 * 都在 [SourceChain] 里；这里只保留旧调用方用到的 cached / put / resolve 三个方法。
 */
object CrossSourceResolver {

    fun cached(song: Song): String? = SourceChain.cached(song)

    fun put(song: Song, url: String) = SourceChain.put(song, url)

    suspend fun resolve(context: Context, song: Song): String? {
        if (!ResolvePrefs.enabled(context)) return null
        val level = AudioQualityStore.current(context)
        val lossless = level == AudioQualityStore.LOSSLESS || level == AudioQualityStore.HIRES
        return SourceChain.resolve(context, song, lossless)
    }

    /** 最后一段兜底：本地直连酷我 → 咪咕。失败返回 null（静默，交给上层） */
    suspend fun localFallback(context: Context, song: Song, lossless: Boolean): String? {
        if (!ResolvePrefs.enabled(context)) return null
        val title = song.title.trim()
        if (title.isBlank()) return null
        val keyword = if (song.author.isBlank()) title else "$title ${song.author}"

        // 第一顺位：酷我（免登录给无损 FLAC）
        val kuwoHits = runCatching { KuwoApi.search(keyword) }.getOrNull().orEmpty()
        CrossSourceMatcher.pickBest(kuwoHits, title, song.author)?.let { best ->
            KuwoApi.playUrl(best.rid, lossless)?.let { url ->
                return url
            }
        }

        // 第二顺位：咪咕
        val miguHits = runCatching { MiguApi.search(keyword) }.getOrNull().orEmpty()
        CrossSourceMatcher.pickBestMigu(miguHits, title, song.author)?.let { best ->
            MiguApi.playUrl(best, lossless)?.let { url ->
                return url
            }
        }
        return null
    }

    /** 清空缓存（测试用） */
    internal fun clear() = SourceChain.clear()
}
