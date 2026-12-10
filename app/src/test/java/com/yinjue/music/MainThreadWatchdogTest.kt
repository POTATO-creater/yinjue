package com.yinjue.music

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.util.MainThreadWatchdog
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * watchdog 状态机的确定性测试。
 *
 * 不依赖真实线程 sleep，也不依赖系统时序：
 * - 注入假时钟 [MainThreadWatchdog.nowUptime]；
 * - 不启动后台线程（startInternal(spawnWorker = false)）；
 * - 用 [alive] / [blocked] 两个 poster 精确模拟「主线程执行了心跳」和「主线程卡住」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class MainThreadWatchdogTest {

    private lateinit var ctx: Context
    private var now = 1000L
    private var originalClock: (() -> Long)? = null

    /** 主线程活着：心跳 Runnable 立刻被执行 */
    private val alive: (Runnable) -> Unit = { it.run() }

    /** 主线程被卡住：心跳投递出去了但永远不被执行 */
    private val blocked: (Runnable) -> Unit = { }

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        originalClock = MainThreadWatchdog.nowUptime
        now = 1000L
        MainThreadWatchdog.nowUptime = { now }
        MainThreadWatchdog.startInternal(ctx, spawnWorker = false)
    }

    @After
    fun tearDown() {
        MainThreadWatchdog.stop()
        originalClock?.let { MainThreadWatchdog.nowUptime = it }
    }

    @Test
    fun heartbeatsArrivingMeansNoStall() {
        repeat(12) {
            now += MainThreadWatchdog.HEARTBEAT_INTERVAL_MS
            MainThreadWatchdog.tick(now, alive)
        }
        check(MainThreadWatchdog.snapshot() == null) { "心跳正常却误报卡顿" }
        check(MainThreadWatchdog.readReport(ctx) == null) { "没卡顿却写了 watchdog.txt" }
    }

    @Test
    fun stallIsCapturedOnceWithStackAndPersisted() {
        now = 1500L
        MainThreadWatchdog.tick(now, alive) // lastHeartbeat = 1500

        now = 4000L
        MainThreadWatchdog.tick(now, blocked) // 2500ms >= 2000ms 阈值

        val first = checkNotNull(MainThreadWatchdog.snapshot()) { "卡了 2.5 秒却没抓到" }
        check(first.detected) { "snapshot.detected 应为 true" }
        check(first.stallMs == 2500L) { "卡顿时长算错：${first.stallMs}" }
        check(first.stackSummary.contains("main")) { "没抓到主线程堆栈：${first.stackSummary}" }

        val file = checkNotNull(MainThreadWatchdog.readReport(ctx)) { "watchdog.txt 没有落盘" }
        check(file.contains("卡顿时长: 2500 ms")) { "落盘内容缺卡顿时长：$file" }
        check(file.contains("阶段:")) { "落盘内容缺 CrashHandler 阶段：$file" }
        check(file.countSubstring("检测到主线程卡顿: 是") == 1) { "落盘内容重复写入" }

        // 继续卡：只抓第一次，不刷屏
        now = 9000L
        MainThreadWatchdog.tick(now, blocked)
        val again = MainThreadWatchdog.snapshot()
        check(again?.stallMs == 2500L) { "重复抓取覆盖了首次结论：${again?.stallMs}" }
        check(MainThreadWatchdog.readReport(ctx)!!.countSubstring("检测到主线程卡顿: 是") == 1)
    }

    @Test
    fun recoveredWithinWindowRecordsRealDuration() {
        now = 1500L
        MainThreadWatchdog.tick(now, alive)
        now = 4000L
        MainThreadWatchdog.tick(now, blocked)
        check(MainThreadWatchdog.snapshot()?.stallMs == 2500L)

        // 主线程恢复：心跳终于被执行，时间戳推进到 61 秒
        now = 61000L
        MainThreadWatchdog.tick(now, alive)

        val s = MainThreadWatchdog.snapshot()!!
        check(s.recovered) { "窗口内恢复没有标记 recovered" }
        check(s.recoveredMs == 59500L) { "恢复后的真实卡顿时长度算错：${s.recoveredMs}" }
        check(MainThreadWatchdog.readReport(ctx)!!.contains("已恢复: 是，卡顿共 59500 ms"))
    }

    @Test
    fun scheduleFinishStopsAfterObservationWindow() {
        MainThreadWatchdog.scheduleFinish()
        check(MainThreadWatchdog.isRunning()) { "scheduleFinish 后不应立刻停止" }

        now += MainThreadWatchdog.OBSERVATION_WINDOW_MS + 1
        MainThreadWatchdog.tick(now, alive)

        check(!MainThreadWatchdog.isRunning()) { "观察窗口结束后没有 stop" }
    }

    @Test
    fun finishCallbackFiresOnMainThreadAndOnlyOnce() {
        var hits = 0
        MainThreadWatchdog.scheduleFinish { hits++ }

        now += MainThreadWatchdog.OBSERVATION_WINDOW_MS + 1
        MainThreadWatchdog.tick(now, alive)
        // 回调是 post 到主线程的，Robolectric 下需要手动跑一下主线程消息队列
        org.robolectric.shadows.ShadowLooper.runUiThreadTasks()

        check(hits == 1) { "窗口结束回调次数不对：$hits" }
    }

    @Test
    fun stackFramesAreCapped() {
        val stack = Array(120) { StackTraceElement("Culprit", "block", "Culprit.kt", it + 1) }
        val text = MainThreadWatchdog.formatStack(stack, 5)
        check(text.lines().count { it.contains("at Culprit") } == 5) { "堆栈帧没有限制：$text" }
        check(text.contains("另有 115 帧省略")) { "缺省略提示：$text" }
    }

    private fun String.countSubstring(part: String): Int =
        if (part.isEmpty()) 0 else split(part).size - 1
}
