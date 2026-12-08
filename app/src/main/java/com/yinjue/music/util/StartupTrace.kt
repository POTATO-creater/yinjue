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
        val at: Long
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
                    append("  ").append(s.label).append("  ").append(fmt(s.ms))
                    if (s === peak && s.ms >= 1000) append("   ← 最慢")
                    appendLine()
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
     * @param times times[i] 对应 Stage.values()[i] 的绝对 uptime（毫秒）
     */
    fun build(times: LongArray, at: Long): Report {
        val stages = Stage.values()
        val segs = ArrayList<Segment>()
        for (i in 1 until minOf(times.size, stages.size)) {
            val cost = times[i] - times[i - 1]
            segs += Segment(stages[i].label, if (cost > 0) cost else 0L)
        }
        val base = times[0]
        val first = times[Stage.FIRST_FRAME.ordinal]
        val appStart = times[Stage.ATTACH_BASE.ordinal]
        return Report(
            fromProcessMs = (first - base).coerceAtLeast(0),
            fromAppMs = if (appStart in 1..first) first - appStart else 0L,
            segments = segs,
            at = at
        )
    }

    private fun fmt(ms: Long): String =
        if (ms >= 1000) String.format(Locale.CHINA, "%.1f 秒", ms / 1000f)
        else "${ms} 毫秒"
}
