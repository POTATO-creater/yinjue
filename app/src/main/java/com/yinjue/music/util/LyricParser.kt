package com.yinjue.music.util

/** 一行歌词；translation 为对应中文译文（可选） */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = ""
)

/**
 * LRC 歌词解析。
 *
 * 支持标准格式 [mm:ss.xx] 以及 [mm:ss:xx] 变体，
 * 会忽略 [ti:] [ar:] [by:] 这类元信息行。
 */
object LyricParser {

    private val LINE = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]\s*(.*)""")

    fun parse(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<LyricLine>()

        for (line in raw.lineSequence()) {
            val m = LINE.find(line) ?: continue
            val min = m.groupValues[1].toLongOrNull() ?: continue
            val sec = m.groupValues[2].toLongOrNull() ?: continue
            val fracRaw = m.groupValues[3]
            val text = m.groupValues[4].trim()

            // 毫秒部分：2 位是百分秒，3 位是毫秒
            val frac = when (fracRaw.length) {
                0 -> 0L
                1 -> fracRaw.toLong() * 100
                2 -> fracRaw.toLong() * 10
                else -> fracRaw.toLong()
            }

            val timeMs = (min * 60 + sec) * 1000 + frac
            if (text.isNotEmpty()) out.add(LyricLine(timeMs, text))
        }

        return out.sortedBy { it.timeMs }
    }

    /**
     * 把中文译文 LRC 按时间戳合并到原文行上。
     * 允许 ±150ms 误差（原文与译文的时间戳偶尔差几十毫秒）。
     */
    fun mergeTranslation(original: List<LyricLine>, translationRaw: String?): List<LyricLine> {
        val trans = parse(translationRaw)
        if (original.isEmpty() || trans.isEmpty()) return original
        val byTime = trans.associateBy { it.timeMs }
        return original.map { line ->
            val match = byTime[line.timeMs]
                ?: trans.firstOrNull { kotlin.math.abs(it.timeMs - line.timeMs) <= 150 }
            if (match != null) line.copy(translation = match.text) else line
        }
    }

    /** 根据当前播放位置，找应该高亮的那一行下标 */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
