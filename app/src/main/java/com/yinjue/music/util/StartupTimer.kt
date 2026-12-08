package com.yinjue.music.util

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.yinjue.music.BuildConfig

/**
 * 冷启动耗时打点。
 *
 * 为什么用 `Process.getStartUptimeMillis()` 而不是自己在 Application 里记 t0：
 * 进程起点才是「用户点图标」的真实时间点。从 Application.onCreate 开始算
 * 会漏掉 zygote fork、类加载、ContentProvider 初始化的耗时，而这几段
 * 在低端机上恰恰占大头。
 *
 * 只记录两个数字，不做任何分析：
 * - app：进程起点 → Application.onCreate 结束
 * - total：进程起点 → 首帧绘制前
 *
 * 结果写进 SharedPreferences（apply 异步写，不阻塞启动），
 * 供下次启动时展示，方便在没有 adb 的情况下定位「启动慢」。
 */
object StartupTimer {

    private const val TAG = "YinjueStartup"
    private const val PREFS = "yinjue_startup"
    private const val KEY_LAST = "last_startup"

    private var processStart = 0L
    private var appDone = 0L
    private var reported = false

    /** 在 Application.onCreate 最开始调用 */
    fun markAppStart() {
        processStart = runCatching { Process.getStartUptimeMillis() }.getOrDefault(0L)
        if (processStart <= 0L) {
            // 极少数 ROM 拿不到，退回当前时间（结果会偏小，但仍然可用）
            processStart = SystemClock.uptimeMillis()
        }
    }

    /** 在 Application.onCreate 结束时调用 */
    fun markAppDone() {
        appDone = SystemClock.uptimeMillis()
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Application.onCreate 耗时 ${appDone - processStart}ms")
        }
    }

    /**
     * 首帧绘制前调用，只生效一次。返回本次冷启动总耗时（毫秒）。
     * 顺便把结果落盘，供下次启动时读取。
     */
    fun markFirstFrame(context: Context): Long {
        if (reported) return -1
        reported = true

        val total = SystemClock.uptimeMillis() - processStart
        val app = if (appDone > 0) appDone - processStart else 0L

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "首帧完成：冷启动 ${total}ms（Application 占 ${app}ms）")
        }

        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST, "$total|$app|${System.currentTimeMillis()}")
                .apply()
        }
        return total
    }

    /** 上一次冷启动记录；没有则返回 null */
    fun lastStartup(context: Context): StartupRecord? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST, null) ?: return null
        val parts = raw.split('|')
        if (parts.size < 3) return null
        StartupRecord(parts[0].toLong(), parts[1].toLong(), parts[2].toLong())
    }.getOrNull()

    data class StartupRecord(val totalMs: Long, val appMs: Long, val at: Long) {
        val totalSec: String
            get() = String.format(java.util.Locale.CHINA, "%.1f", totalMs / 1000f)
    }
}
