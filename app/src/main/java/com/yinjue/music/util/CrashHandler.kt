package com.yinjue.music.util

import android.content.Context
import com.yinjue.music.data.local.FileStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃自助诊断 + 启动自愈。
 *
 * 为什么需要它：
 * 手机端拿不到 adb 日志，一旦「打开就闪退」，用户和开发者都没有任何线索。
 * 这里做三件事：
 *
 * 1. **记阶段**：App.onCreate / MainActivity.onCreate 的每一步都打一个点。
 *    真崩的时候，堆栈只能告诉你崩在哪个方法，而阶段能告诉你「崩在第几步」。
 * 2. **记堆栈**：未捕获异常写进私有目录，下次启动直接弹出来，可一键复制。
 * 3. **自愈**：连续两次启动都崩，就判定是本地数据坏了，清掉索引/收藏/缓存再试一次。
 *    用户的音乐文件不动，只清「能让它崩」的元数据。
 *
 * 约束：崩溃处理器内部绝不能再抛异常，所有操作都用 runCatching 包住。
 */
object CrashHandler {

    private const val FILE_CRASH = "last_crash.txt"
    private const val FILE_STREAK = "crash_streak"
    private const val MAX_BYTES = 64 * 1024

    /** 连续崩溃达到这个次数就触发自愈，避免用户陷入「装了就打不开」的死循环 */
    private const val HEAL_THRESHOLD = 2

    private var installed = false

    /** 当前启动走到哪一步了，只存内存；崩溃时拼进日志 */
    @Volatile
    private var stage: String = "进程启动"

    fun install(context: Context) {
        if (installed) return
        installed = true

        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(appContext, thread, throwable) }
            // 交回系统默认处理，保证系统能正常弹出「应用已停止」
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 打一个阶段点，纯内存赋值，开销可以忽略 */
    fun markStage(name: String) {
        stage = name
    }

    fun currentStage(): String = stage

    /** 上一次崩溃信息；没有则返回 null */
    fun lastCrash(context: Context): String? = runCatching {
        val f = File(context.filesDir, FILE_CRASH)
        if (!f.exists() || f.length() == 0L) null else f.readText()
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_CRASH).delete() }
    }

    /** 连续崩溃次数 */
    fun crashStreak(context: Context): Int = runCatching {
        val f = File(context.filesDir, FILE_STREAK)
        if (!f.exists()) 0 else f.readText().trim().toIntOrNull() ?: 0
    }.getOrDefault(0)

    /** 启动成功（首帧画完）后清零 */
    fun resetStreak(context: Context) {
        runCatching { File(context.filesDir, FILE_STREAK).writeText("0") }
    }

    /**
     * 连续崩溃时清理「可疑数据」。
     *
     * 只清元数据，**不碰用户下载的音频和歌词**——那是用户的东西，不能因为一次崩溃就删。
     * 清完返回一句人话，让用户知道发生了什么。
     */
    fun healIfNeeded(context: Context): String? {
        val streak = crashStreak(context)
        if (streak < HEAL_THRESHOLD) return null

        val done = mutableListOf<String>()

        // 1. 本地索引（JSON 里的 Song 结构一旦解析失败就会让列表页崩）
        runCatching {
            val idx = File(FileStore.musicDir(), ".index.json")
            if (idx.exists() && idx.delete()) done += "本地索引"
        }

        // 2. 收藏 / 最近播放（SharedPreferences 里的 JSON）
        runCatching {
            if (context.deleteSharedPreferences("yinjue_songs")) done += "收藏与最近播放"
        }

        // 3. 封面图片缓存（磁盘上可能残留半张图）
        runCatching {
            File(context.cacheDir, "image_cache").takeIf { it.exists() }?.deleteRecursively()
        }

        // 4. 启动耗时记录
        runCatching {
            if (context.deleteSharedPreferences("yinjue_startup")) done += "启动记录"
        }

        // 清完把计数归零，给一次干净的重试机会
        resetStreak(context)
        clear(context)

        return if (done.isEmpty()) null else done.joinToString("、")
    }

    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val sw = StringWriter()
        PrintWriter(sw).use { throwable.printStackTrace(it) }

        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val device = runCatching {
            "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})" +
                " · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        }.getOrDefault("unknown")

        val text = buildString {
            appendLine("时间: $time")
            appendLine("设备: $device")
            appendLine("App : ${runCatching { context.packageName }.getOrDefault("?")} / " +
                "${runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrDefault("?")}")
            appendLine("阶段: $stage")
            appendLine("线程: ${thread.name}")
            appendLine("---------- 堆栈 ----------")
            append(sw.toString())
        }

        val f = File(context.filesDir, FILE_CRASH)
        f.writeText(if (text.length > MAX_BYTES) text.take(MAX_BYTES) else text)

        // 计数必须**同步**落盘：这一刻进程随时会死
        runCatching {
            val streakFile = File(context.filesDir, FILE_STREAK)
            val n = (streakFile.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0) + 1
            streakFile.writeText(n.coerceAtMost(99).toString())
        }
    }
}
