package com.yinjue.music.util

import android.content.Context

/**
 * 播放音质档位持久化（备用源 /song/url/v1 的 level 参数）。
 *
 * 标准 / 极高 / 无损 / Hi-Res 四级；未登录或非会员时服务端可能回落低档，
 * 播放器拿到空链接会自动回退主源签名链接，不会导致播放失败。
 */
object AudioQualityStore {

    private const val PREFS = "yinjue_audio_quality"
    private const val KEY_LEVEL = "level"

    const val STANDARD = "standard"
    const val EXHIGH = "exhigh"
    const val LOSSLESS = "lossless"
    const val HIRES = "hires"

    data class Option(val id: String, val label: String, val summary: String)

    val options: List<Option> = listOf(
        Option(STANDARD, "标准", "128kbps · 省流量"),
        Option(EXHIGH, "极高", "320kbps · 默认推荐"),
        Option(LOSSLESS, "无损", "FLAC · 需会员"),
        Option(HIRES, "Hi-Res", "高解析 · 需会员")
    )

    fun current(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LEVEL, EXHIGH) ?: EXHIGH
    }.getOrDefault(EXHIGH)

    fun set(context: Context, level: String) {
        if (options.none { it.id == level }) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_LEVEL, level).apply()
        }
    }

    fun labelOf(context: Context): String =
        options.firstOrNull { it.id == current(context) }?.label ?: "极高"
}
