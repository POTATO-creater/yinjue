package com.yinjue.music

import com.yinjue.music.util.StartupTrace
import org.junit.Test

/**
 * 启动分段计算的回归测试。
 *
 * - v1.0.7 bug：某个打点没成功（值为 0）时，下一段「当前点 - 0 = 绝对 uptime」
 *   会显示成几十秒的假数字，制造「布局 inflate 60 秒、首帧却 194ms」的不可能数据。
 * - v1.0.10 bug：PROCESS_START（进程 fork 时刻）在进程保活时是上一次的旧时间，
 *   「进程起点 → App入口」这段会虚高成 60 秒，弹窗反复误报。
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
        val arr = points(1000L, 1000L) // PROCESS_START / ATTACH_BASE 都在 1000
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
    fun staleProcessStartDoesNotProduce60Seconds() {
        // 核心回归：进程保活场景——PROCESS_START 是 59 秒前的旧时刻，
        // 其余点都是「本次」的正常时间（从 60000ms 起，几百毫秒内完成）。
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.PROCESS_START.ordinal] = 1000L // 旧的进程 fork 时刻

        val report = StartupTrace.build(arr, 0L)
        val text = report.format()

        // 本次启动（App入口→首帧）应该只是几百毫秒，绝不能被旧的 59 秒污染
        check(report.fromAppMs in 1..2000) {
            "本次启动被旧的进程起点污染：${report.fromAppMs}ms"
        }
        check(!text.contains("59.0 秒") && !text.contains("60.0 秒")) {
            "弹窗文本仍显示虚高的进程起点耗时：$text"
        }
        // 分段里也不该再有那段虚高跨度
        val appEntrySeg = report.segments.firstOrNull {
            it.label == StartupTrace.Stage.ATTACH_BASE.label
        }
        check(appEntrySeg == null) { "「进程起点→App入口」虚高段未被剔除" }
    }
}
