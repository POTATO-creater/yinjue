package com.yinjue.music.data.remote

import android.content.Context

/**
 * 歌词增强：/lyric 同时提供原文 LRC 与中文翻译 LRC（tlyric.lyric）。
 * /lyric/new 提供新版逐字歌词（yrc / lrc JSON），留作后续逐字高亮扩展。
 */
object NcmLyricApi {

    data class LyricBundle(val original: String?, val translation: String?)

    suspend fun lyric(context: Context, id: String): LyricBundle {
        if (id.isBlank()) return LyricBundle(null, null)
        val body = NcmClient.get(context, "/lyric", mapOf("id" to id)) ?: return LyricBundle(null, null)
        return NcmParsers.lyricBundle(body)
    }

    /** 逐字歌词原文（yrc 优先），当前仅做数据能力储备 */
    suspend fun wordLyric(context: Context, id: String): String? {
        if (id.isBlank()) return null
        val body = NcmClient.get(context, "/lyric/new", mapOf("id" to id)) ?: return null
        val o = obj(body) ?: return null
        return o.obj("yrc")?.str("lyric")?.takeIf { it.isNotBlank() }
            ?: o.obj("lrc")?.str("lyric")?.takeIf { it.isNotBlank() }
    }
}
