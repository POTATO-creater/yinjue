package com.yinjue.music.util

import android.content.Context

/**
 * 音乐数据源的持久化配置。
 *
 * 主源：api.nxvav.cn（HMAC 签名，稳定、覆盖广，默认）；
 * 备用源：自建 NeteaseCloudMusicApi（网易云原始接口，海外 IP 下部分歌曲可能无版权）。
 *
 * 备用源地址也持久化，因为自建服务域名可能变化，不必重新编译 APK。
 * 只影响「搜索 / 播放 / 歌词」，发现页、播客与歌单仍走各自原有接口。
 */
object ApiSourceStore {

    private const val PREFS = "yinjue_api_source"
    private const val KEY_SOURCE = "source"
    private const val KEY_BACKUP = "backup_base"

    const val PRIMARY = "primary"
    const val BACKUP = "backup"

    /** 部署在 altare.global 的自建 NeteaseCloudMusicApi v4.25.0 */
    const val DEFAULT_BACKUP_BASE = "https://t-x5hy5w5y.go.altare.global"

    data class Option(val id: String, val label: String, val summary: String)

    val options: List<Option> = listOf(
        Option(PRIMARY, "主源 · nxvav", "默认，覆盖广、含签名"),
        Option(BACKUP, "备用源 · 自建 API", "网易云原始接口，地址可在设置里改")
    )

    fun current(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SOURCE, PRIMARY) ?: PRIMARY
    }.getOrDefault(PRIMARY)

    fun set(context: Context, id: String) {
        if (options.none { it.id == id }) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SOURCE, id).apply()
        }
    }

    fun backupBase(context: Context): String = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BACKUP, "").orEmpty().trim().trimEnd('/')
        if (raw.startsWith("http")) raw else DEFAULT_BACKUP_BASE
    }.getOrDefault(DEFAULT_BACKUP_BASE)

    fun setBackupBase(context: Context, url: String) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_BACKUP, url.trim().trimEnd('/')).apply()
        }
    }

    fun labelOf(context: Context): String = optionOf(current(context)).label

    fun optionOf(id: String): Option = options.firstOrNull { it.id == id } ?: options.first()
}
