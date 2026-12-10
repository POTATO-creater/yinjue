package com.yinjue.music.util

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.yinjue.music.BuildConfig
import com.yinjue.music.util.StartupTrace.Stage
import java.util.Locale

/**
 * 冷启动打点采集器。
 *
 * v1.0.7 起从「只记两个总数」升级为「分段采集」：
 * 以前弹窗只显示一个 60.4 秒，看不出卡在哪；现在每个阶段都记，
 * 弹窗直接列出各段耗时，一眼定位。
 *
 * 【起点为什么仍然用 Process.getStartUptimeMillis()】
 * 它才是「用户点图标」的真实时刻，能覆盖 zygote fork、类加载、ContentProvider。
 * 但它在进程被保活时会虚老，所以额外记一个「从 App 入口到首帧」的可靠值，
 * 两者都展示，避免误判（见 [StartupTrace.Report]）。
 *
 * 采集本身是纯内存数组赋值，零 IO，不阻塞启动。
 */
object StartupTimer {

    private const val TAG = "YinjueStartup"
    private const val PREFS = "yinjue_startup"
    private const val KEY_LAST = "last_startup"
    private const val KEY_TRACE = "last_trace"

    /** 各阶段时间点，下标 = Stage.ordinal，值是绝对 uptime（毫秒） */
    private val points = LongArray(Stage.values().size)

    private var reported = false

    /** 本次生成的报告，弹窗直接读它，避免读到上次遗留的旧数据 */
    @Volatile
    private var currentReport: StartupTrace.Report? = null

    /** 本次启动的分段报告；首帧之前为 null */
    fun currentReport(): StartupTrace.Report? = currentReport

    /** 在 Application.onCreate 最开始调用 */
    fun markAppStart() {
        val start = runCatching { Process.getStartUptimeMillis() }.getOrDefault(0L)
        points[Stage.PROCESS_START.ordinal] =
            if (start > 0) start else SystemClock.uptimeMillis()
        mark(Stage.APP_CREATE)
    }

    /** 在 attachBaseContext 调用（比 ContentProvider 更早） */
    fun markAttachBase() {
        mark(Stage.ATTACH_BASE)
    }

    /** 记录一个阶段点，纯内存赋值 */
    fun mark(stage: Stage) {
        if (stage.ordinal < points.size) {
            points[stage.ordinal] = SystemClock.uptimeMillis()
        }
    }

    /** 在 Application.onCreate 结束时调用（兼容旧接口） */
    fun markAppDone() {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "App.onCreate 阶段打点完成")
        }
    }

    /**
     * 首帧绘制前调用，只生效一次。返回本次冷启动总耗时（毫秒）。
     * 同时生成分段报告落盘，供下次启动在弹窗里展示。
     */
    fun markFirstFrame(context: Context): Long {
        if (reported) return -1
        reported = true

        mark(Stage.FIRST_FRAME)
        // 注入 watchdog 结论：首帧前卡住时，它已经在 attachBaseContext 之后抓到堆栈了。
        // 只是读一个 volatile 字段，主线程零 IO。
        val watchdog = runCatching { MainThreadWatchdog.snapshot() }.getOrNull()
        val report = StartupTrace.build(points, System.currentTimeMillis(), watchdog)
        currentReport = report
        // v1.0.10：改用本次真实耗时（App入口→首帧）作返回值与弹窗触发依据。
        // 进程保活时 fromProcessMs 会虚高到几十秒，绝不能拿它判断「慢不慢」。
        val total = report.fromAppMs

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "首帧：本次(App入口) ${total}ms")
        }

        // 这里在 onPreDraw 回调里（主线程、绘制遍历中间），绝不能做磁盘 IO。
        // 丢到后台线程写，落盘内容主要是给 adb / 下次启动核对，不参与本次弹窗。
        val appContext = context.applicationContext
        runCatching {
            Thread {
                runCatching {
                    appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_LAST, "$total|${report.fromAppMs}|${System.currentTimeMillis()}")
                        .putString(KEY_TRACE, report.format())
                        .apply()
                }
            }.apply { isDaemon = true; name = "yinjue-startup-persist" }.start()
        }
        return total
    }

    /** 上一次的分段报告文本；没有则返回 null */
    fun lastTrace(context: Context): String? = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TRACE, null)
    }.getOrNull()

    /** 上一次冷启动记录；没有则返回 null（兼容旧接口） */
    fun lastStartup(context: Context): StartupRecord? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST, null) ?: return null
        val parts = raw.split('|')
        if (parts.size < 3) return null
        StartupRecord(parts[0].toLong(), parts[1].toLong(), parts[2].toLong())
    }.getOrNull()

    data class StartupRecord(val totalMs: Long, val appMs: Long, val at: Long) {
        val totalSec: String
            get() = String.format(Locale.CHINA, "%.1f", totalMs / 1000f)
    }
}
