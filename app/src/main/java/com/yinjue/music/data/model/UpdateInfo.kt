package com.yinjue.music.data.model

/**
 * 一条「有新版本」的信息。
 *
 * 来自更新清单（一个静态 JSON），不是接口返回的，字段少而且必须容错：
 * 清单是人工维护的，写错一个字不能把 App 弄崩，所以所有字段都有默认值。
 */
data class UpdateInfo(
    /** 与 build.gradle.kts 的 versionCode 比较，大于当前才算有新版本 */
    val versionCode: Int = 0,
    val versionName: String = "",
    /** APK 直链，必须是 https，且指向一个能直接下载的文件 */
    val url: String = "",
    /** 字节数，用于显示「约 3.6 MB」和下载进度；填 0 就显示未知 */
    val size: Long = 0L,
    /** 更新说明，\n 换行 */
    val changelog: String = "",
    /** 强制更新：为 true 时「稍后」按钮不显示 */
    val force: Boolean = false,
    /** 允许的最低版本，低于它必须更新（暂未使用，留给以后做灰度） */
    val minVersionCode: Int = 0
) {
    fun sizeText(): String = when {
        size <= 0L -> "未知大小"
        size < 1024 * 1024 -> String.format(java.util.Locale.CHINA, "%.0f KB", size / 1024f)
        else -> String.format(java.util.Locale.CHINA, "%.1f MB", size / 1024f / 1024f)
    }
}
