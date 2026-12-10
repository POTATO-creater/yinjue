package com.yinjue.music.util

import com.yinjue.music.BuildConfig
import java.util.Locale

/**
 * 启动分段报告：把一串时间点变成人能看懂的文字。
 *
 * 【职责边界】
 * - 本文件只管「数据长什么样、怎么显示」
 * - 打点采集在 [StartupTimer]
 * - 弹窗展示在 MainActivity
 *
 * 【时间基准】
 * 所有时间点都是 SystemClock.uptimeMillis() 的绝对值，彼此相减才有意义。
 * 段与段之间用的是「绝对 uptime 的原始差值」，不是相对某个基准再相减，
 * 从数学上杜绝「0 相减造出绝对 uptime 假数字」和负跨度污染。
 *
 * 【v1.0.11 关键变化：把进程起点段放回来】
 * v1.0.10 因为保活导致 60 秒误报，把 PROCESS_START→ATTACH_BASE 整段从报告里删了。
 * 这等于把真凶藏了起来：用户报的「布局 inflate 60 秒、首帧 194ms」本身就自相矛盾，
 * 说明 60 秒根本不在我们打点覆盖的区间里——最可能就在被删掉的那段
 * （zygote fork / 类加载 / ContentProvider / androidx.startup / 备份恢复）。
 * 现在两段都显示：
 * - 「本次启动（App入口→首帧）」：v1.0.10 口径，判断本次到底慢不慢；
 * - 「进程起点→App入口（含系统fork/类加载/ContentProvider）」：原始跨度，专门用来找真凶。
 */
object StartupTrace {

    /** 进程起点段的显示标签，明确说明这一段包含哪些系统阶段 */
    const val PROCESS_SEGMENT_LABEL = "进程起点→App入口（含系统fork/类加载/ContentProvider）"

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
     * watchdog 的一次结论。独立数据类，避免 StartupTrace 反向依赖 MainThreadWatchdog。
     * [stackSummary] 很长，展示时统一走 [stackSummaryTruncated] 截断。
     */
    data class WatchdogSnapshot(
        val detected: Boolean = false,
        val stallMs: Long = 0L,
        val stage: String = "",
        val stackSummary: String = "",
        val recovered: Boolean = false,
        val recoveredMs: Long = 0L,
        val at: Long = 0L
    ) {
        companion object {
            /** 弹窗里堆栈摘要最多显示的字符数，超出截断 */
            const val MAX_STACK_CHARS = 1600
        }

        fun stackSummaryTruncated(maxChars: Int = MAX_STACK_CHARS): String {
            val s = stackSummary
            return if (s.length <= maxChars) s
            else s.take(maxChars) + "\n…（堆栈已截断，完整内容见 filesDir/watchdog.txt）"
        }
    }

    /**
     * 一次启动的报告。
     *
     * [fromProcessMs] 保留字段兼容旧调用，值等同本次真实耗时。
     * [fromAppMs] 从 App 入口算，反映本次启动真正花了多久，是判断「慢不慢」的依据。
     * [processSegMs] 进程起点→App入口的原始跨度（绝对 uptime 相减），-1 表示没打上。
     * [watchdog] 主线程 watchdog 结论，可能为 null（未启动 / 未抓到卡顿）。
     */
    data class Report(
        val fromProcessMs: Long,
        val fromAppMs: Long,
        val segments: List<Segment>,
        val at: Long,
        /** 原始打点（相对 App 入口的毫秒），用于核对是否有段没打上 */
        val raw: List<Pair<String, Long>> = emptyList(),
        val processSegMs: Long = -1L,
        val watchdog: WatchdogSnapshot? = null,
        val versionName: String = BuildConfig.VERSION_NAME,
        val versionCode: Int = BuildConfig.VERSION_CODE
    ) {
        /** 弹窗正文：版本 + 完整时间线 + watchdog 结论；每段一行，最慢一段标出来 */
        fun format(): String {
            val peak = segments.filter { it.ms > 0 }.maxByOrNull { it.ms }
            return buildString {
                appendLine("音掘 v$versionName（versionCode $versionCode）")
                appendLine("本次启动（App入口→首帧）：${fmt(fromAppMs)}")
                appendLine()
                appendLine("【全程原始口径】（判断本次慢不慢请只看上面一行）")
                appendLine("  $PROCESS_SEGMENT_LABEL：${fmtRaw(processSegMs)}")
                appendLine("  App入口→首帧：${fmt(fromAppMs)}")
                if (processSegMs > 0 && processSegMs > fromAppMs) {
                    appendLine("  注：进程起点段明显偏大——可能是保活留下的旧起点，")
                    appendLine("      也可能是系统阶段真的卡住。看下面 watchdog 堆栈可区分。")
                }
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
                appendLine()
                appendLine("口径：只计本次从 App 入口到首帧的耗时作为「本次耗时」；")
                appendLine("进程起点段是原始值，专门用来抓系统阶段的阻塞，两者不要混为一谈。")
                appendLine()
                append("记录时间：").appendLine(at)

                // watchdog 结论放最后，堆栈摘要可截断
                appendLine("---------- 主线程 watchdog ----------")
                val w = watchdog
                if (w?.detected == true) {
                    appendLine("是否检测到主线程卡顿：是")
                    appendLine(
                        "卡顿时长：${fmt(w.stallMs)}" +
                            if (w.recovered) "（已恢复，共 ${fmt(w.recoveredMs)}）"
                            else "（观察窗口内未恢复）"
                    )
                    appendLine("卡顿阶段：${w.stage.ifBlank { "未知" }}")
                    appendLine("堆栈摘要：")
                    appendLine(w.stackSummaryTruncated())
                } else {
                    appendLine(
                        "是否检测到主线程卡顿：否" +
                            if (w == null) "（watchdog 未产生结论）" else ""
                    )
                }
            }
        }

        private fun fmtRaw(ms: Long): String = if (ms < 0) "未打上" else fmt(ms)
    }

    /**
     * 由时间点数组生成报告。
     * @param times times[i] 对应 Stage.values()[i] 的绝对 uptime（毫秒），0 表示没打上
     *
     * 【v1.0.8 修复】没打上的点标记为 -1，相邻任何一端缺失就跳过该段，
     * 绝不拿 0 相减制造「绝对 uptime」的假数字。
     *
     * 【v1.0.11 关键修复】进程起点段用**两个绝对 uptime 直接相减**算出，
     * 不再把它从报告里删掉；是否虚高交给用户结合 watchdog 堆栈判断，而不是替用户做决定。
     * 同时保留 v1.0.10 的「App入口→首帧」口径作为本次耗时，避免保活误报。
     */
    fun build(
        times: LongArray,
        at: Long,
        watchdog: WatchdogSnapshot? = null,
        versionName: String = BuildConfig.VERSION_NAME,
        versionCode: Int = BuildConfig.VERSION_CODE
    ): Report {
        val stages = Stage.values()
        val n = minOf(times.size, stages.size)

        // 进程起点段：绝对 uptime 直接相减。只有两个点都有效且顺序正确才算，
        // 否则 -1（显示「未打上」），既不制造负数也不制造假数字。
        val ps = times.getOrNull(Stage.PROCESS_START.ordinal) ?: 0L
        val ab = times.getOrNull(Stage.ATTACH_BASE.ordinal) ?: 0L
        val processSeg = if (ps > 0L && ab > 0L && ab >= ps) ab - ps else -1L

        // 本次耗时基准 = App 入口。相对值只用于「本次」各段，不参与进程起点段。
        val base = ab
        val rel = LongArray(n) { i ->
            val t = times[i]
            if (t <= 0L || base <= 0L || t < base) -1L else t - base
        }

        val segs = ArrayList<Segment>()
        // 把进程起点段放回报告（>0 才显示，0ms 无信息量且会干扰「最慢」判定）
        if (processSeg > 0L) segs += Segment(PROCESS_SEGMENT_LABEL, processSeg)
        // 从 APP_CREATE（下标 2）起算本次各段
        for (i in 2 until n) {
            val cost = if (rel[i] >= 0 && rel[i - 1] >= 0) rel[i] - rel[i - 1] else -1L
            segs += Segment(stages[i].label, cost)
        }
        val display = segs.map { Segment(it.label, if (it.ms < 0) -1L else it.ms) }

        val first = rel[Stage.FIRST_FRAME.ordinal]
        val fromApp = if (first >= 0) first else 0L
        val raw = stages.take(n).mapIndexed { i, s -> s.label to rel[i] }

        return Report(
            fromProcessMs = fromApp, // 保留字段兼容，值等同本次真实耗时
            fromAppMs = fromApp,
            segments = display,
            at = at,
            raw = raw,
            processSegMs = processSeg,
            watchdog = watchdog,
            versionName = versionName,
            versionCode = versionCode
        )
    }

    private fun fmt(ms: Long): String =
        if (ms >= 1000) String.format(Locale.CHINA, "%.1f 秒", ms / 1000f)
        else "${ms} 毫秒"
}
