package com.yinjue.music

import com.yinjue.music.util.StartupTrace
import com.yinjue.music.util.StartupTrace.WatchdogSnapshot
import org.junit.Test

/**
 * 启动分段计算的回归测试。
 *
 * - v1.0.7 bug：某个打点没成功（值为 0）时，下一段「当前点 - 0 = 绝对 uptime」
 *   会显示成几十秒的假数字，制造「布局 inflate 60 秒、首帧却 194ms」的不可能数据。
 * - v1.0.10 bug：PROCESS_START（进程 fork 时刻）在进程保活时是上一次的旧时间，
 *   「进程起点 → App入口」这段会虚高成 60 秒，弹窗反复误报。当时选择了「整段删掉」。
 * - v1.0.11 修正：段放回来（标注清楚含义 + 用绝对 uptime 算），同时保留
 *   App入口→首帧口径作为「本次耗时」，并加上 watchdog 结论与版本名。
 */
class StartupTraceTest {

    private val n = StartupTrace.Stage.values().size

    /** 按 Stage 顺序构造时间点；ATTACH_BASE 之后每段 +100ms */
    private fun points(vararg values: Long): LongArray {
        val arr = LongArray(n)
        values.forEachIndexed { i, v -> if (i < n) arr[i] = v }
        val appEntryOrdinal = StartupTrace.Stage.ATTACH_BASE.ordinal
        val appEntry = arr[appEntryOrdinal].takeIf { it > 0 } ?: 1000L
        for (i in 0 until n) {
            if (arr[i] == 0L) arr[i] = appEntry + (i - appEntryOrdinal) * 100L
        }
        return arr
    }

    @Test
    fun zeroPointDoesNotProduceHugeSegment() {
        // 模拟：super.onCreate 没打上（值为 0），其余点正常（开机 60 秒 = 60000ms 起）
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.ACTIVITY_SUPER.ordinal] = 0L

        val report = StartupTrace.build(arr, 0L)
        val superSeg = report.segments.first {
            it.label == StartupTrace.Stage.ACTIVITY_SUPER.label
        }
        val inflateSeg = report.segments.first {
            it.label == StartupTrace.Stage.ACTIVITY_INFLATE.label
        }

        check(superSeg.ms < 0) { "未打上的段被算成了 ${superSeg.ms}ms" }
        check(inflateSeg.ms < 0) { "依赖缺失点的段被算成了 ${inflateSeg.ms}ms（假数字！）" }
    }

    @Test
    fun normalPointsProduceCorrectSegments() {
        val arr = points(1000L, 1000L) // PROCESS_START / ATTACH_BASE 都在 1000，进程段 0ms 不显示
        val report = StartupTrace.build(arr, 0L)
        check(report.segments.all { it.ms == 100L }) {
            "正常段耗时不对：${report.segments.map { it.ms }}"
        }
        check(report.fromAppMs == (n - 2) * 100L) {
            "本次启动总耗时不对：${report.fromAppMs}"
        }
    }

    @Test
    fun formattedTextMarksMissingPoints() {
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.ACTIVITY_SUPER.ordinal] = 0L

        val text = StartupTrace.build(arr, 0L).format()
        check(text.contains("未打上")) { "格式文本没有标出未打上的点" }
        check(!text.contains("进程起点算起")) { "格式文本仍显示误导性的「进程起点算起」" }
        check(!text.contains("60.0 秒")) { "格式文本里仍有假的 60 秒" }
    }

    @Test
    fun staleProcessStartDoesNotPolluteCurrentRun() {
        // 进程保活场景：PROCESS_START 是 59 秒前的旧时刻，其余点都是本次正常时间。
        // v1.0.11 契约：原始进程段照常显示（用户要看到真相），但「本次耗时」不能被污染。
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.PROCESS_START.ordinal] = 1000L

        val report = StartupTrace.build(arr, 0L)
        val text = report.format()

        check(report.fromAppMs in 1..2000) {
            "本次启动被旧的进程起点污染：${report.fromAppMs}ms"
        }
        check(!text.contains("本次启动（App入口→首帧）：59") &&
            !text.contains("本次启动（App入口→首帧）：60")) {
            "「本次耗时」被虚高的进程起点污染了：$text"
        }

        // 关键变化：进程起点段必须重新出现，且用绝对 uptime 算出真实的 59100ms
        check(report.processSegMs == 59100L) {
            "原始进程起点段算错：${report.processSegMs}ms"
        }
        check(text.contains(StartupTrace.PROCESS_SEGMENT_LABEL)) {
            "报告没有把进程起点段放回来：$text"
        }
        check(text.contains("59.1 秒")) { "原始进程段没有显示真实跨度：$text" }
    }

    @Test
    fun negativeProcessSpanIsReportedAsMissing() {
        // 打点乱序/时钟回拨：ATTACH_BASE 早于 PROCESS_START，绝不能算出负跨度
        val arr = points(1000L, 1000L)
        arr[StartupTrace.Stage.PROCESS_START.ordinal] = 61000L
        arr[StartupTrace.Stage.ATTACH_BASE.ordinal] = 60000L

        val report = StartupTrace.build(arr, 0L)
        val text = report.format()

        check(report.processSegMs < 0L) { "负跨度没被判为未打上：${report.processSegMs}" }
        check(text.contains("${StartupTrace.PROCESS_SEGMENT_LABEL}：未打上")) {
            "负跨度没有以「未打上」显示：$text"
        }
        check(!text.contains("${StartupTrace.PROCESS_SEGMENT_LABEL}：-")) {
            "负跨度污染了报告文本：$text"
        }
    }

    @Test
    fun reportContainsVersionNameAndCode() {
        val report = StartupTrace.build(points(1000L, 1000L), 0L)
        val text = report.format()
        check(report.versionName == BuildConfig.VERSION_NAME) { "报告版本名不对" }
        check(report.versionCode == BuildConfig.VERSION_CODE) { "报告 versionCode 不对" }
        check(text.contains(BuildConfig.VERSION_NAME)) { "报告文本没有版本名：$text" }
        check(text.contains(BuildConfig.VERSION_CODE.toString())) { "报告文本没有 versionCode：$text" }
    }

    @Test
    fun watchdogConclusionAndStackTruncationInReport() {
        val longStack = "Culprit.kt:block ".repeat(1000) // 约 17KB
        val w = WatchdogSnapshot(
            detected = true,
            stallMs = 45000L,
            stage = "ContentProvider.onCreate",
            stackSummary = longStack,
            recovered = true,
            recoveredMs = 46000L
        )
        val text = StartupTrace.build(points(1000L, 1000L), 0L, w).format()

        check(text.contains("是否检测到主线程卡顿：是")) { "报告缺 watchdog 结论：$text" }
        check(text.contains("45.0 秒")) { "报告缺卡顿时长：$text" }
        check(text.contains("ContentProvider.onCreate")) { "报告缺卡顿阶段：$text" }
        check(text.contains("已恢复")) { "报告缺恢复结论：$text" }
        check(text.contains("已截断")) { "超长堆栈摘要没有截断：$text" }
        check(text.length < longStack.length) { "堆栈摘要未生效，报告被撑爆" }
    }

    @Test
    fun shortStackIsNotTruncated() {
        val w = WatchdogSnapshot(
            detected = true,
            stallMs = 3000L,
            stackSummary = "at Culprit.block(Culprit.kt:12)"
        )
        val s = w.stackSummaryTruncated()
        check(s == "at Culprit.block(Culprit.kt:12)") { "短堆栈被误截断：$s" }
    }

    @Test
    fun noWatchdogSaysNoStall() {
        val text = StartupTrace.build(points(1000L, 1000L), 0L).format()
        check(text.contains("是否检测到主线程卡顿：否")) { "缺 watchdog 阴性结论：$text" }
    }
}
