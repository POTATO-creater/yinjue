package com.yinjue.music.util

import android.content.Context
import com.yinjue.music.R

/**
 * 配色主题的持久化与映射（v1.0.31 重做为两套）。
 *
 * 两套主题共用同一套语义色 attr：布局只引用 ?attr/yin*，
 * 切换时只要给 Activity setTheme 再 recreate()，所有界面同步换色。
 * - 墨 · 暗（DARK / STYLE_INK）：近黑底 + 暖白字 + 朱砂强调
 * - 纸 · 亮（LIGHT / STYLE_PAPER）：纸白底 + 墨黑字 + 朱红强调
 *
 * 旧版本存下的 blue / green / red / immersive 会自动回落到「墨」。
 */
object ThemeStore {

    private const val PREFS = "yinjue_theme"
    private const val KEY_ID = "theme_id"

    const val DARK = "dark"
    const val LIGHT = "light"

    /** 与 attrs.xml 里 yinStyle 枚举一致 */
    const val STYLE_INK = 0
    const val STYLE_PAPER = 1

    data class Option(
        val id: String,
        val label: String,
        val desc: String,
        val style: Int,
        val launchStyle: Int
    )

    val options: List<Option> = listOf(
        Option(
            DARK, "墨 · 暗",
            "近黑底 · 暖白字 · 朱砂点缀 · 衬线标题",
            R.style.Theme_YinJue, R.style.Theme_YinJue_Launch
        ),
        Option(
            LIGHT, "纸 · 亮",
            "纸白底 · 墨黑字 · 朱红点缀 · 衬线标题",
            R.style.Theme_YinJue_Light, R.style.Theme_YinJue_Light_Launch
        )
    )

    fun current(context: Context): String = runCatching {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ID, DARK) ?: DARK
        if (options.any { it.id == id }) id else DARK
    }.getOrDefault(DARK)

    fun set(context: Context, id: String) {
        if (options.none { it.id == id }) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_ID, id).apply()
        }
    }

    fun optionOf(id: String): Option = options.firstOrNull { it.id == id } ?: options.first()

    fun themeStyle(context: Context): Int = optionOf(current(context)).style

    fun launchStyle(context: Context): Int = optionOf(current(context)).launchStyle

    fun labelOf(context: Context): String = optionOf(current(context)).label

    fun isLight(context: Context): Boolean = current(context) == LIGHT

    // ---------------- 风格判定（布局已经 setTheme 后调用） ----------------

    fun styleOf(context: Context): Int =
        ThemeColors.resolve(context, R.attr.yinStyle, STYLE_INK)

    fun isInk(context: Context): Boolean = styleOf(context) == STYLE_INK

    fun isPaper(context: Context): Boolean = styleOf(context) == STYLE_PAPER
}
