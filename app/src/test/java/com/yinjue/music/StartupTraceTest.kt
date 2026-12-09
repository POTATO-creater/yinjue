package com.yinjue.music

import com.yinjue.music.util.StartupTrace
import org.junit.Test

/**
 * 启动分段计算的回归测试。
 *
 * 锁死 v1.0.7 那个 bug：某个打点没成功（值为 0）时，
 * 下一段「当前点 - 0 = 绝对 uptime」会显示成几十秒的假数字，
 * 制造出「布局 inflate 60 秒、首帧却 194ms」这种不可能的数据。
 */
class StartupTraceTest {

    private fun points(vararg values: Long): LongArray {
        // 按 Stage 顺序填满，没给的用 0（表示没打上）
        val n = StartupTrace.Stage.values().size
        val arr = LongArray(n)
        values.forEachIndexed { i, v -> if (i < n) arr[i] = v }
        // 默认所有点都打上，值为递增的 uptime；base=1000
        for (i in 0 until n) if (i >= values.size) arr[i] = 1000L + i * 100L
        return arr
    }

    @Test
    fun zeroPointDoesNotProduceHugeSegment() {
        // 模拟：super.onCreate 没打上（值为 0），其余点正常（开机 60 秒 = 60000ms 起）
        val n = StartupTrace.Stage.values().size
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.ACTIVITY_SUPER.ordinal] = 0L  // 没打上

        val report = StartupTrace.build(arr, 0L)
        val superSeg = report.segments.first {
            it.label == StartupTrace.Stage.ACTIVITY_SUPER.label
        }
        val inflateSeg = report.segments.first {
            it.label == StartupTrace.Stage.ACTIVITY_INFLATE.label
        }

        // 没打上的点本身、以及依赖它的段，都必须是 -1（显示「未打上」），
        // 绝不能是 60000 这种绝对 uptime
        check(superSeg.ms < 0) { "未打上的段被算成了 ${superSeg.ms}ms" }
        check(inflateSeg.ms < 0) { "依赖缺失点的段被算成了 ${inflateSeg.ms}ms（假数字！）" }
    }

    @Test
    fun normalPointsProduceCorrectSegments() {
        // 所有点正常：每段都应是 100ms
        val arr = points(1000L) // 只有第一个显式给，其余按 +100 递增
        val report = StartupTrace.build(arr, 0L)
        check(report.segments.all { it.ms == 100L }) {
            "正常段耗时不对：${report.segments.map { it.ms }}"
        }
    }

    @Test
    fun formattedTextMarksMissingPoints() {
        val n = StartupTrace.Stage.values().size
        val arr = LongArray(n) { 60000L + it * 100L }
        arr[StartupTrace.Stage.ACTIVITY_SUPER.ordinal] = 0L

        val text = StartupTrace.build(arr, 0L).format()
        check(text.contains("未打上")) { "格式文本没有标出未打上的点" }
        check(!text.contains("60.0 秒")) { "格式文本里仍有假的 60 秒" }
    }
}
