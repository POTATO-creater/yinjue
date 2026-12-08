package com.yinjue.music.download

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yinjue.music.App
import com.yinjue.music.R
import com.yinjue.music.data.model.DownloadState
import com.yinjue.music.data.model.DownloadTask
import com.yinjue.music.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 下载保活服务。
 *
 * 它自己不下载，只做两件事：
 * 1. 用前台服务把进程权重抬高，避免锁屏/切后台时下载被系统杀掉；
 * 2. 把下载进度显示在通知栏上。
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        startAsForeground(buildNotification(emptyList()))
        observeTasks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 如果已经没活了，直接停
        if (DownloadEngine.activeCount() == 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun observeTasks() {
        scope.launch {
            DownloadEngine.tasks.collectLatest { tasks ->
                val active = tasks.filter {
                    it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
                }
                if (active.isEmpty()) {
                    stopSelf()
                    return@collectLatest
                }
                val notif = buildNotification(tasks)
                // Android 13+ 通知权限由用户决定，没给就别调 notify：
                // lint 会拦，真机上没权限时调用也会抛 SecurityException。
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        this@DownloadService,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching {
                        NotificationManagerCompat.from(this@DownloadService)
                            .notify(NOTI_ID, notif)
                    }
                }
            }
        }
    }

    private fun startAsForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTI_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTI_ID, notification)
            }
        } catch (e: Exception) {
            // 权限被拒或系统限制时，不 crash
        }
    }

    private fun buildNotification(tasks: List<DownloadTask>): Notification {
        val active = tasks.filter {
            it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
        }
        val current = active.firstOrNull { it.state == DownloadState.DOWNLOADING }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_DOWNLOAD)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = current?.let { "正在下载 ${it.song.displayTitle}" }
            ?: "正在下载"
        val content = when {
            current != null && current.total > 0 -> {
                val done = current.downloaded / 1024 / 1024
                val all = current.total / 1024 / 1024
                "$done MB / $all MB · ${active.size} 项排队"
            }
            else -> "${active.size} 项任务"
        }

        val builder = NotificationCompat.Builder(this, App.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (current != null && current.total > 0) {
            builder.setProgress(100, current.progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    companion object {
        private const val NOTI_ID = 1001

        fun start(ctx: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, DownloadService::class.java)
                )
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, DownloadService::class.java)) }
        }
    }
}
