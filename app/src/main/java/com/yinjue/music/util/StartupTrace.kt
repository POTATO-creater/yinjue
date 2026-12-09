package com.yinjue.music.util

import java.util.Locale

/**
 * 启动分段报告：把一串时间点变成人能看懂的文字。
 *
 * 【职责边界】
 * - 本文件只管「数据长什么样、怎么显示」
 * - 打点采集在 [StartupTimer]
 * - 弹窗展示在 MainActivity
 *
 * 这样拆开是为了：想改显示格式只动这里，想加采集点只动 StartupTimer，
 * 不会像以前那样所有启动逻辑挤在一个文件里越改越乱。
 *
 * 【时间基准】
 * 所有时间点都是 SystemClock.uptimeMillis() 的绝对值，彼此相减才有意义。
 * 不要用 elapsedRealtime()（含深度睡眠），基准不同会算出负值。
 */
object StartupTrace {

    /**
     * 采集点。ordinal 顺序 = 时间顺序，报告按相邻两点算耗时。
     *
     * 注意 ATTACH_BASE → APP_CREATE 这一段之间夹着 ContentProvider 的初始化
     * （androidx.startup 就在这里），它不在我们的代码里，但耗时算在这一段。
     */
    enum class Stage(val label: String) {
        PROCESS_START("进程起点"),
        ATTACH_BASE("→ App入口"),
        APP_CREATE("→ App.onCreate"),
        STEP_PLAYER("  · 播放器"),
        STEP_SONG("  · 歌曲库"),
        STEP_FILE("  · 文件库"),
        STEP_DOWNLOAD("  · 下载引擎"),
        STEP_UPDATE("  · 更新组件"),
        ACTIVITY_START("→ Activity.onCreate"),
        ACTIVITY_SUPER("  · super.onCreate"),
        ACTIVITY_INFLATE("  · 布局inflate"),
        ACTIVITY_SETUP("  · 装配界面"),
        ACTIVITY_FRAGMENT("  · 首屏Fragment"),
        FIRST_FRAME("→ 首帧")
    }

    /** 一段耗时 */
    data class Segment(val label: String, val ms: Long)

    /**
     * 一次启动的报告。
     *
     * [fromProcessMs] 从进程起点算，可能受「进程保活」影响而虚大：
     * 用户按 Home 退出后进程没死，再点图标时起点还是上一次的时间。
     * [fromAppMs] 从 App 入口算，反映本次启动真正花了多久，更可靠。
     * 两个都显示出来，用户一眼就能判断是「真慢」还是「起点错了」。
     */
    data class Report(
        val fromProcessMs: Long,
        val fromAppMs: Long,
        val segments: List<Segment>,
        val at: Long,
        /** 原始打点（相对进程起点的毫秒），用于核对是否有段没打上 */
        val raw: List<Pair<String, Long>> = emptyList()
    ) {
        /** 弹窗正文：每段一行，把最慢的一段标出来 */
        fun format(): String {
            val peak = segments.filter { it.ms > 0 }.maxByOrNull { it.ms }
            return buildString {
                appendLine("本次启动：${fmt(fromAppMs)}")
                appendLine("进程起点算起：${fmt(fromProcessMs)}")
                appendLine()
                appendLine("各段耗时：")
                segments.forEach { s ->
                    append("  ").append(s.label).append("  ")
                    if (s.ms < 0) {
                        append("未打上")
                    } else {
                        append(fmt(s.ms))
                        if (s === peak && s.ms >= 1000) append("   ← 最慢")
                    }
                    appendLine()
                }
                // 有段没打上时给个明确标记，避免「0 相减」再制造假数字，也方便核对
                val missing = raw.filter { it.second < 0 }
                if (missing.isNotEmpty()) {
                    appendLine()
                    appendLine("未打上的点：${missing.joinToString { it.first }}")
                }
                appendLine()
                appendLine("注：若「进程起点 → App入口」特别大，")
                appendLine("多半是进程没被杀死、起点记成了上一次的时间。")
                appendLine("这种情况看「本次启动」那一行更准。")
                appendLine()
                append("记录时间：").append(at)
            }
        }
    }

    /**
     * 由时间点数组生成报告。
     * @param times times[i] 对应 Stage.values()[i] 的绝对 uptime（毫秒），0 表示没打上
     *
     * 【v1.0.8 关键修复】
     * 之前直接 `times[i] - times[i-1]`，一旦某个点没打上（值为 0），
     * 下一段就会变成「绝对 uptime - 0 = 开机时间」。开机 60 秒时就显示成 60 秒，
     * 制造出「布局 inflate 60 秒、首帧却只有 194ms」这种物理上不可能的数据。
     * 现在：没打上的点标记为 -1，相邻任何一端缺失就跳过该段，绝不拿 0 相减。
     */
    fun build(times: LongArray, at: Long): Report {
        val stages = Stage.values()
        val n = minOf(times.size, stages.size)

        // 把绝对 uptime 转成「相对进程起点」的毫秒；-1 表示没打上
        val base = times[0]
        val rel = LongArray(n) { i ->
            if (times[i] <= 0L) -1L
            else if (base > 0 && times[i] >= base) times[i] - base
            else -1L
        }

        val segs = ArrayList<Segment>()
        for (i in 1 until n) {
            val cost = if (rel[i] >= 0 && rel[i - 1] >= 0) rel[i] - rel[i - 1] else -1L
            segs += Segment(stages[i].label, cost)
        }
        // 没打上的段显示成「—」而不是 0 秒（0 秒会让人以为真的快）
        val display = segs.map { Segment(it.label, if (it.ms < 0) -1L else it.ms) }

        val first = rel[Stage.FIRST_FRAME.ordinal]
        val appStart = rel[Stage.ATTACH_BASE.ordinal]
        val raw = stages.take(n).mapIndexed { i, s -> s.label to rel[i] }

        return Report(
            fromProcessMs = maxOf(first, 0L),
            fromAppMs = if (appStart >= 0 && first >= appStart) first - appStart else 0L,
            segments = display,
            at = at,
            raw = raw
        )
    }

    private fun fmt(ms: Long): String =
        if (ms >= 1000) String.format(Locale.CHINA, "%.1f 秒", ms / 1000f)
        else "${ms} 毫秒"
}
