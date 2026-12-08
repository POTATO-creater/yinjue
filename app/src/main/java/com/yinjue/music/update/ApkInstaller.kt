package com.yinjue.music.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * 调起系统安装器。
 *
 * 为什么这么「绕」：
 * - 从 Android 8.0（API 26）起，装 APK 必须走 `REQUEST_INSTALL_PACKAGES` 权限，
 *   而且权限是**按应用单独开关**的，用户第一次装会看到系统的「允许安装未知应用」弹窗。
 *   我们能做的是：先判断有没有开，没开就把用户送到那个开关页面，别让点击「安装」毫无反应。
 * - 从 Android 7.0 起不能再用 `file://` 传 APK（FileUriExposedException），
 *   必须用 FileProvider 的 content:// 并显式授权。
 */
object ApkInstaller {

    private const val MIME_APK = "application/vnd.android.package-archive"

    /** 是否已经允许「安装未知应用」；API 26 以下默认允许 */
    fun canInstall(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    /** 跳到「安装未知应用」的开关页，直接定位到本 App */
    fun openInstallPermissionSettings(context: Context) {
        val intents = mutableListOf<Intent>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents += Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        }
        // 个别 ROM（尤其定制系统）没有上面那个页面，退回到「应用详情」
        intents += Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )

        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }

    /**
     * 调起安装器。
     * @return false 表示没调起来（通常是没开安装权限，或系统没有安装器）
     */
    fun install(context: Context, file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        if (!canInstall(context)) return false

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, MIME_APK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
