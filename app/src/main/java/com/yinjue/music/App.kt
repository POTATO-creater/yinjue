package com.yinjue.music

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.PlaylistStore
import com.yinjue.music.data.local.SongStore
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.update.UpdateManager
import com.yinjue.music.util.CrashHandler
import com.yinjue.music.util.MainThreadWatchdog
import com.yinjue.music.util.StartupTimer
import com.yinjue.music.util.StartupTrace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 全局入口。
 *
 * 冷启动原则：**主线程只做内存操作，不碰磁盘、不做 IPC**。
 *
 * 1.0.1 及之前这里同步做了四件事，都是启动慢的元凶：
 * - `SongStore` 读 SharedPreferences（磁盘 IO + XML 解析）
 * - `FileStore` 调 getExternalFilesDir（跨进程查存储状态，SD 卡慢时几百毫秒）
 *   再读一次 .index.json（磁盘 IO）
 * - `createNotificationChannels`（两次 binder 调用）
 *
 * 现在这些都挪到了后台线程 / 首帧之后。用户看到的是
 * 「界面立刻出来，列表随后填满」，而不是「黑屏等几秒」。
 *
 * 1.0.4 起每个初始化步骤都单独兜住异常：
 * 任何一项失败都只是「这个功能不可用」，不会变成「点开就闪退」。
 */
class App : Application() {

    /** 自愈提示：上次连续崩溃被清理了数据时，这里会有文字，交给界面展示 */
    @Volatile
    var healNote: String? = null
        private set

    /** 界面展示过之后就清掉，避免每次回到首页都弹一遍 */
    fun clearHealNote() {
        healNote = null
    }

    /**
     * 比 ContentProvider 更早的入口。
     *
     * Android 启动顺序是：
     *   attachBaseContext → ContentProvider.onCreate → Application.onCreate
     *
     * androidx.startup 的 InitializationProvider 就夹在中间。它要反射实例化
     * 各个 Initializer，一旦这一步出问题，崩在 Application.onCreate **之前**，
     * 那时 CrashHandler 还没装，用户只会看到「点开就退」，什么线索都没有。
     * 所以把 handler 提前到这里装。
     */
    override fun attachBaseContext(base: Context?) {
        // 比 ContentProvider 还早：watchdog 在这一刻就跑起来，才能覆盖
        // 类加载 / ContentProvider / androidx.startup 这些 App 打点抓不到的区间。
        // 它自己起后台线程，这里只做一次初始化，不碰 IO、不依赖任何 Application 单例。
        if (base != null) runCatching { MainThreadWatchdog.start(base) }

        // 最早的可打点位置，比 ContentProvider 还早
        StartupTimer.markAttachBase()
        super.attachBaseContext(base)
        base?.let {
            CrashHandler.install(it)
            CrashHandler.markStage("attachBaseContext")
        }
    }

    override fun onCreate() {
        super.onCreate()

        // 第一步就要装好，否则后面任何一行崩了都留不下痕迹
        CrashHandler.install(this)
        CrashHandler.markStage("App.onCreate 开始")

        StartupTimer.markAppStart()
        instance = this

        // 每一步都独立兜底。初始化失败 = 该功能不可用，绝不连累启动。
        // 每个组件后打一个点，release 包首帧弹窗会列出各段耗时，定位卡在哪。
        step("PlayerHolder") { PlayerHolder.init(this) }
        StartupTimer.mark(StartupTrace.Stage.STEP_PLAYER)
        step("SongStore") { SongStore.init(this) }
        step("PlaylistStore") { PlaylistStore.init(this) }
        StartupTimer.mark(StartupTrace.Stage.STEP_SONG)
        step("FileStore") { FileStore.init(this) }
        StartupTimer.mark(StartupTrace.Stage.STEP_FILE)
        step("DownloadEngine") { DownloadEngine.init(this) }
        StartupTimer.mark(StartupTrace.Stage.STEP_DOWNLOAD)
        step("UpdateManager") { UpdateManager.init(this) }
        StartupTimer.mark(StartupTrace.Stage.STEP_UPDATE)

        // 自愈：连续两次启动都崩过，就判定本地元数据坏了，清掉再试。
        // 放后台线程，因为要碰外部存储目录。（音乐文件不动）
        CrashHandler.markStage("启动自愈检查")
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            healNote = runCatching { CrashHandler.healIfNeeded(this@App) }.getOrNull()
        }

        // 通知渠道是 binder 调用，等主线程消息队列空下来（首帧之后）再做
        Handler(Looper.getMainLooper()).post { step("通知渠道") { createNotificationChannels() } }

        CrashHandler.markStage("App.onCreate 完成")
        StartupTimer.markAppDone()
    }

    /**
     * 包一层 runCatching，并把失败记进阶段日志。
     * 不打印堆栈到 logcat —— release 包里没人看，写了也是噪音；
     * 真出问题时崩溃日志里有阶段名，够定位。
     */
    private inline fun step(name: String, block: () -> Unit) {
        CrashHandler.markStage(name)
        runCatching(block)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return

        // 播放通知渠道（低打扰，不发声）
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PLAYBACK,
                getString(R.string.channel_playback),
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
        )

        // 下载进度渠道
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DOWNLOAD,
                getString(R.string.channel_download),
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
        )
    }

    companion object {
        const val CHANNEL_PLAYBACK = "playback"
        const val CHANNEL_DOWNLOAD = "download"

        lateinit var instance: App
            private set
    }
}
