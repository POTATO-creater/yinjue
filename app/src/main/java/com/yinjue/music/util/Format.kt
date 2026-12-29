package com.yinjue.music.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 格式化工具：时长、文件大小、速度 */
object Format {

    /** 毫秒 -> m:ss（超过 1 小时则 h:mm:ss） */
    fun duration(ms: Long): String {
        if (ms <= 0) return "0:00"
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    /** 字节 -> 人类可读大小 */
    fun size(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = 1024.0
        return when {
            bytes < kb -> "$bytes B"
            bytes < kb * kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            bytes < kb * kb * kb -> String.format(Locale.US, "%.1f MB", bytes / (kb * kb))
            else -> String.format(Locale.US, "%.2f GB", bytes / (kb * kb * kb))
        }
    }

    /** 速度：字节/秒 */
    fun speed(bytesPerSec: Long): String = "${size(bytesPerSec)}/s"

    /** 毫秒时间戳 -> yyyy-MM-dd（评论时间等） */
    fun date(ms: Long): String = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    }.getOrDefault("")
}
