package com.yinjue.music.util

import android.content.Context
import com.yinjue.music.R

/**
 * 配色主题的持久化与映射。
 *
 * 五套主题全是「语义色值不同、结构完全一致」：布局只引用 ?attr/yin*，
 * 切换时只要给 Activity setTheme 再 recreate()，所有界面同步换色。
 *
 * 选择存在 SharedPreferences，重启后仍然保持；默认暗色（暖炭）。
 */
object ThemeStore {

    private const val PREFS = "yinjue_theme"
    private const val KEY_ID = "theme_id"

    const val DARK = "dark"
    const val LIGHT = "light"
    const val BLUE = "blue"
    const val GREEN = "green"
    const val RED = "red"

    data class Option(
        val id: String,
        val label: String,
        val style: Int,
        val launchStyle: Int
    )

    /** 顺序即「我的 → 配色」弹窗里的展示顺序 */
    val options: List<Option> = listOf(
        Option(DARK, "暗色 · 暖炭", R.style.Theme_YinJue, R.style.Theme_YinJue_Launch),
        Option(LIGHT, "明亮 · 暖白", R.style.Theme_YinJue_Light, R.style.Theme_YinJue_Light_Launch),
        Option(BLUE, "蓝色 · 深海", R.style.Theme_YinJue_Blue, R.style.Theme_YinJue_Blue_Launch),
        Option(GREEN, "绿色 · 松林", R.style.Theme_YinJue_Green, R.style.Theme_YinJue_Green_Launch),
        Option(RED, "红色 · 绯红", R.style.Theme_YinJue_Red, R.style.Theme_YinJue_Red_Launch)
    )

    fun current(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ID, DARK) ?: DARK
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
}
