package com.yinjue.music.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.yinjue.music.BuildConfig
import com.yinjue.music.util.StartupTrace.WatchdogSnapshot
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 主线程 watchdog —— 抓 App 现有打点覆盖不到的那 60 秒。
 *
 * 【为什么需要它】
 * 现有打点有两个盲区：
 * 1. 进程起点 → App入口（zygote fork / 类加载 / ContentProvider / androidx.startup /
 *    备份恢复）。这一段在 attachBaseContext **之前**，App 的任何 mark() 都抓不到。
 * 2. 首帧之后。首帧只是「启动主题背景」先画出来，真正的列表内容随后才到；
 *    现有打点在首帧就停了，首帧后的阻塞完全看不见。
 *
 * 【原理】
 * 后台守护线程每 [HEARTBEAT_INTERVAL_MS] ms 用 Handler.post 往主线程投递一次心跳，
 * 只有主线程**真正执行**了这个 Runnable 才更新时间戳。主线程若在 2 秒内一次都没执行，
 * 说明被卡住（此时主线程自己在干什么，堆栈里一目了然）。
 *
 * 【铁律：诊断代码零副作用】
 * - 主线程只做一次 post（往消息队列插一个 Runnable），不读文件、不抓堆栈、不做 IO；
 * - 抓堆栈、拼文本、写文件全部在后台线程完成；
 * - 任何一步失败都 runCatching 吞掉，绝不因为诊断代码本身崩溃或卡住启动；
 * - attachBaseContext 就启动，不依赖任何 Application 单例已初始化（只用传入的 base Context）。
 *
 * 【生命周期】
 * start() → 每 500ms 心跳 → 首次卡顿抓一次堆栈落盘 → 首帧后 scheduleFinish() 再观察
 * [OBSERVATION_WINDOW_MS] 覆盖「首帧后阻塞」→ 窗口结束或 stop() 收尾，无常驻耗电。
 */
object MainThreadWatchdog {

    /** 落盘文件名，弹窗与 adb pull 都按这个名字读 */
    const val FILE_WATCHDOG = "watchdog.txt"

    internal const val HEARTBEAT_INTERVAL_MS = 500L
    internal const val STALL_THRESHOLD_MS = 2000L
    internal const val OBSERVATION_WINDOW_MS = 8000L

    private const val MAX_FILE_BYTES = 32 * 1024
    private const val MAX_KEY_THREADS = 8
    private const val MAX_FRAMES = 40

    /**
     * 时钟可注入，仅为了单元测试能确定性地推进时间（不依赖真实 sleep）。
     * 生产环境就是 SystemClock.uptimeMillis()。
     */
    @Volatile
    internal var nowUptime: () -> Long = {
        runCatching { SystemClock.uptimeMillis() }.getOrDefault(0L)
    }

    @Volatile private var running = false
    @Volatile private var lastHeartbeat = 0L
    @Volatile private var finishAt = Long.MAX_VALUE
    @Volatile private var captured = false
    @Volatile private var recovered = false
    @Volatile private var stallStartUptime = 0L
    @Volatile private var appContext: Context? = null
    @Volatile private var snapshot: WatchdogSnapshot? = null

    private var mainHandler: Handler? = null
    private var worker: Thread? = null
    private var onWindowEnd: (() -> Unit)? = null

    /**
     * 在 App.attachBaseContext 最早调用。此时只有 base Context 可用，别的都别依赖。
     *
     * 注意：这一刻 Application 对象还在构造中，`base.applicationContext` 在真机上
     * 可能为 null。取不到就直接用 base Context —— 它已经能访问 filesDir。
     */
    fun start(context: Context) {
        val appCtx = runCatching { context.applicationContext }.getOrNull() ?: context
        startInternal(appCtx, spawnWorker = true)
    }

    /**
     * 一次心跳+判定。后台循环调用，测试里也可直接驱动，保证结果可复现。
     *
     * @param now 当前 uptime（毫秒）
     * @param postHeartbeat 投递心跳的方式；默认走主线程 Handler。
     *   测试传 `{ it.run() }` 模拟「主线程活着」，传空实现模拟「主线程被卡住」。
     */
    internal fun tick(now: Long, postHeartbeat: ((Runnable) -> Unit)? = null) {
        runCatching {
            if (!running) return
            val poster = postHeartbeat ?: { r: Runnable -> mainHandler?.post(r) }

            // 只往主线程消息队列插一个 Runnable；主线程不执行，时间戳就不会动。
            poster(Runnable { runCatching { lastHeartbeat = nowUptime() } })

            // 1) 卡顿判定：只抓第一次，避免每 500ms 刷一次文件
            if (!captured && lastHeartbeat > 0L && now - lastHeartbeat >= STALL_THRESHOLD_MS) {
                captured = true
                stallStartUptime = lastHeartbeat
                onStallDetected(now)
            }

            // 2) 恢复判定：窗口内主线程又活过来了，把真实卡顿总时长补上
            if (captured && !recovered && lastHeartbeat > stallStartUptime) {
                recovered = true
                updateSnapshot(
                    stallMs = lastHeartbeat - stallStartUptime,
                    recovered = true,
                    recoveredMs = lastHeartbeat - stallStartUptime
                )
                persist()
            }

            // 3) 观察窗口结束（首帧后 8 秒），自动收尾并回调 MainActivity 补弹窗
            if (now >= finishAt) stopInternal(invokeCallback = true)
        }
    }

    /**
     * 首帧之后调用：再观察 [OBSERVATION_WINDOW_MS] 覆盖「首帧后阻塞」。
     * @param onEnd 窗口结束（主线程已恢复或到点）时在主线程回调，可用来补弹窗。
     */
    fun scheduleFinish(onEnd: (() -> Unit)? = null) {
        runCatching {
            onWindowEnd = onEnd
            finishAt = nowUptime() + OBSERVATION_WINDOW_MS
        }
    }

    /** 主动停止（测试或页面销毁时）。不触发 onWindowEnd 回调。 */
    fun stop() = stopInternal(invokeCallback = false)

    /** 本次 watchdog 结论；没有卡顿返回 null */
    fun snapshot(): WatchdogSnapshot? = snapshot

    /** 读落盘报告：adb 或下次启动时核对；弹窗不读它（禁止主线程 IO） */
    fun readReport(context: Context): String? = runCatching {
        val f = File(context.filesDir, FILE_WATCHDOG)
        if (f.exists() && f.length() > 0L) f.readText() else null
    }.getOrNull()

    internal fun isRunning(): Boolean = running

    // ---------------- 内部实现 ----------------

    internal fun startInternal(context: Context, spawnWorker: Boolean) {
        runCatching {
            stopInternal(invokeCallback = false)
            appContext = context
            lastHeartbeat = 0L
            finishAt = Long.MAX_VALUE
            captured = false
            recovered = false
            stallStartUptime = 0L
            snapshot = null
            // attachBaseContext 阶段 main looper 已就绪；拿不到就退化成「只写文件、不回调」
            mainHandler = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
            // 先播一次种子：这样从 attachBaseContext 起的阻塞（ContentProvider 等）
            // 也能在 2 秒后被发现，而不必等到主线程先成功跳过一次心跳。
            lastHeartbeat = nowUptime()
            running = true
            if (spawnWorker) {
                val t = Thread({ loop() }, "yinjue-watchdog").apply { isDaemon = true }
                worker = t
                t.start()
            }
        }
    }

    private fun loop() {
        try {
            while (running) {
                runCatching { tick(nowUptime()) }
                Thread.sleep(HEARTBEAT_INTERVAL_MS)
            }
        } catch (_: InterruptedException) {
            // stop()/窗口结束主动打断，正常退出
        } catch (_: Throwable) {
            // 诊断线程绝不能因为任何异常死掉后拖垮进程；真出问题也只是少一条诊断
        } finally {
            worker = null
        }
    }

    private fun onStallDetected(now: Long) {
        val stage = runCatching { CrashHandler.currentStage() }.getOrDefault("未知阶段")
        snapshot = WatchdogSnapshot(
            detected = true,
            stallMs = now - stallStartUptime,
            stage = stage,
            stackSummary = captureStacks(),
            recovered = false,
            recoveredMs = 0L,
            at = System.currentTimeMillis()
        )
        persist()
    }

    private fun updateSnapshot(stallMs: Long, recovered: Boolean, recoveredMs: Long) {
        val old = snapshot ?: return
        snapshot = old.copy(
            stallMs = stallMs,
            recovered = recovered,
            recoveredMs = recoveredMs
        )
    }

    /** 抓主线程 + dalvik/system 关键线程堆栈。只在后台线程调用。 */
    internal fun captureStacks(): String = buildString {
        appendLine("==== main（主线程，真正卡住的地方）====")
        val mainThread = runCatching { Looper.getMainLooper().thread }.getOrNull()
        append(formatThread(mainThread))

        appendLine("==== 系统关键线程（GC / finalizer / JDWP 等）====")
        runCatching {
            var count = 0
            for ((thread, stack) in Thread.getAllStackTraces()) {
                if (count >= MAX_KEY_THREADS) break
                if (thread === mainThread || !isKeyThread(thread.name)) continue
                val state = runCatching { thread.state.name }.getOrDefault("?")
                appendLine("---- ${thread.name} ($state) ----")
                append(formatStack(stack))
                count++
            }
        }
    }

    private fun isKeyThread(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return n.contains("dalvik") || n.contains("renderthread") ||
            KEY_THREAD_HINTS.any { n.contains(it) }
    }

    private fun formatThread(thread: Thread?): String = buildString {
        if (thread == null) {
            appendLine("  (主线程取不到)")
            return@buildString
        }
        val state = runCatching { thread.state.name }.getOrDefault("?")
        appendLine("  ${thread.name} ($state)")
        append(formatStack(runCatching { thread.stackTrace }.getOrDefault(emptyArray())))
    }

    /** 限制帧数，避免深层递归把报告和文件撑爆 */
    internal fun formatStack(stack: Array<StackTraceElement>, maxFrames: Int = MAX_FRAMES): String =
        buildString {
            stack.take(maxFrames).forEach { appendLine("    at $it") }
            if (stack.size > maxFrames) appendLine("    ... 另有 ${stack.size - maxFrames} 帧省略")
        }

    /** 写 watchdog.txt。只在后台线程 / 测试线程调用；主线程绝不碰 IO。 */
    private fun persist() {
        val ctx = appContext ?: return
        val s = snapshot ?: return
        runCatching {
            val time = runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(s.at))
            }.getOrDefault(s.at.toString())

            val text = buildString {
                appendLine("时间: $time")
                appendLine("版本: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
                appendLine("阶段: ${s.stage}")
                appendLine("检测到主线程卡顿: 是")
                appendLine("卡顿时长: ${s.stallMs} ms")
                appendLine(
                    if (s.recovered) "已恢复: 是，卡顿共 ${s.recoveredMs} ms"
                    else "已恢复: 否 / 仍在观察窗口内"
                )
                appendLine("---------- 堆栈摘要 ----------")
                append(s.stackSummary)
            }
            val f = File(ctx.filesDir, FILE_WATCHDOG)
            f.writeText(if (text.length > MAX_FILE_BYTES) text.take(MAX_FILE_BYTES) else text)
        }
    }

    private fun stopInternal(invokeCallback: Boolean) {
        val cb = if (invokeCallback) onWindowEnd else null
        onWindowEnd = null
        running = false
        runCatching { worker?.interrupt() }
        worker = null
        val handler = mainHandler
        mainHandler = null
        appContext = null
        if (cb != null && handler != null) {
            runCatching { handler.post { runCatching { cb() } } }
        }
    }

    private val KEY_THREAD_HINTS = listOf(
        "referencehandler", "finalizer", "heaptask", "jdwp", "signal catcher", "adb"
    )
}
