package com.yinjue.music.util

import com.yinjue.music.data.model.Song

/**
 * 文件命名规则 —— 下载器和本地库共用同一套，保证能互相认出来。
 *
 * 格式：{清洗后的歌名}@{歌曲ID}.{扩展名}
 * 用 '@' 分隔，因为清洗时会把歌名里的 @ 去掉，所以最后一个 @ 一定是分隔符。
 */
object FileName {

    private val ILLEGAL = Regex("""[\\/:*?"<>|@\s]+""")

    /** 去掉文件名非法字符，并限制长度 */
    fun sanitize(name: String): String {
        val cleaned = ILLEGAL.replace(name, "_").trim('_', '.', ' ')
        return if (cleaned.isEmpty()) "unknown" else cleaned.take(60)
    }

    fun audio(song: Song, ext: String = "mp3"): String =
        "${sanitize(song.displayTitle)}@${song.id}.$ext"

    fun lrc(song: Song): String =
        "${sanitize(song.displayTitle)}@${song.id}.lrc"

    /** 从文件名还原歌曲 ID，失败返回 null */
    fun idOf(fileName: String): String? {
        val at = fileName.lastIndexOf('@')
        val dot = fileName.lastIndexOf('.')
        if (at < 0 || dot <= at) return null
        return fileName.substring(at + 1, dot).ifBlank { null }
    }

    /** 从文件名取歌名（不含 ID 和扩展名） */
    fun titleOf(fileName: String): String {
        val at = fileName.lastIndexOf('@')
        return if (at > 0) fileName.substring(0, at) else fileName.substringBeforeLast('.')
    }
}
