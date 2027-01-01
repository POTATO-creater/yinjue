package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.ResolvePrefs
import java.util.concurrent.ConcurrentHashMap

/**
 * 跨平台换源解析：本来自建/备用源拿不到链接（或播放失败）时，
 * 拿歌名 + 歌手去酷我搜同款，再解析出直链。
 *
 * 对应 musicdl 的「解析」环节，只是把解析池换成了当前真能用的酷我官方通道。
 * 结果按 song.key 缓存 10 分钟，避免同一首歌反复请求。
 */
object CrossSourceResolver {

    private data class Entry(val url: String, val at: Long)

    private const val TTL_MS = 10 * 60 * 1000L

    private val cache = ConcurrentHashMap<String, Entry>()

    /** 命中缓存则直接给，不再发请求 */
    fun cached(song: Song): String? {
        val e = cache[song.key] ?: return null
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            cache.remove(song.key)
            return null
        }
        return e.url
    }

    /** 手动写入缓存（换源成功后调用） */
    fun put(song: Song, url: String) {
        if (url.isBlank()) return
        cache[song.key] = Entry(url, System.currentTimeMillis())
    }

    /**
     * 解析一首歌的备用直链；失败返回 null（静默，交给上层）。
     * 音质跟随设置：无损/Hi-Res 优先 flac，其余用 mp3。
     */
    suspend fun resolve(context: Context, song: Song): String? {
        if (!ResolvePrefs.enabled(context)) return null
        cached(song)?.let { return it }
        val title = song.title.trim()
        if (title.isBlank()) return null

        val keyword = if (song.author.isBlank()) title else "$title ${song.author}"
        val level = AudioQualityStore.current(context)
        val lossless = level == AudioQualityStore.LOSSLESS || level == AudioQualityStore.HIRES

        // 第一顺位：酷我（免登录给无损 FLAC）
        val kuwoHits = runCatching { KuwoApi.search(keyword) }.getOrNull().orEmpty()
        CrossSourceMatcher.pickBest(kuwoHits, title, song.author)?.let { best ->
            KuwoApi.playUrl(best.rid, lossless)?.let { url ->
                put(song, url)
                return url
            }
        }

        // 第二顺位：咪咕
        val miguHits = runCatching { MiguApi.search(keyword) }.getOrNull().orEmpty()
        CrossSourceMatcher.pickBestMigu(miguHits, title, song.author)?.let { best ->
            MiguApi.playUrl(best, lossless)?.let { url ->
                put(song, url)
                return url
            }
        }
        return null
    }

    /** 清空缓存（测试用） */
    internal fun clear() = cache.clear()
}
