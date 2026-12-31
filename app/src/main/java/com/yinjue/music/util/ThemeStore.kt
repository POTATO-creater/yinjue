package com.yinjue.music.util

import android.content.Context
import com.yinjue.music.R

/**
 * 配色主题的持久化与映射。
 *
 * 六套主题共用同一套语义色 attr：布局只引用 ?attr/yin*，
 * 切换时只要给 Activity setTheme 再 recreate()，所有界面同步换色。
 *
 * 其中三套带风格开关（ThemeStore.styleOf）：
 * - 黑胶夜听（DARK / vinyl）：暗红光晕 + 黑胶纹理 + 呼吸光效
 * - 清透日间（LIGHT / paper）：纸白底 + 墨黑字 + 杂志大标题
 * - 沉浸动态（IMMERSIVE / immersive）：状态栏透明，背景跟随封面取色流动
 * 另三套（蓝/绿/绯红）是经典配色（classic），只换色不加额外动效。
 *
 * 选择存在 SharedPreferences，重启后仍然保持；默认黑胶夜听。
 */
object ThemeStore {

    private const val PREFS = "yinjue_theme"
    private const val KEY_ID = "theme_id"

    const val DARK = "dark"
    const val LIGHT = "light"
    const val IMMERSIVE = "immersive"
    const val BLUE = "blue"
    const val GREEN = "green"
    const val RED = "red"

    /** 与 attrs.xml 里 yinStyle 枚举一致 */
    const val STYLE_VINYL = 0
    const val STYLE_PAPER = 1
    const val STYLE_IMMERSIVE = 2
    const val STYLE_CLASSIC = 3

    data class Option(
        val id: String,
        val label: String,
        val desc: String,
        val style: Int,
        val launchStyle: Int
    )

    /** 顺序即「我的 → 配色」弹窗里的展示顺序：三套主风格在前 */
    val options: List<Option> = listOf(
        Option(
            DARK, "黑胶夜听 · 暗",
            "深炭黑底 · 暗红光晕 · 黑胶纹理与呼吸光效",
            R.style.Theme_YinJue, R.style.Theme_YinJue_Launch
        ),
        Option(
            LIGHT, "清透日间 · 纸白",
            "暖白纸感 · 墨黑文字 · 朱红点缀 · 杂志排印",
            R.style.Theme_YinJue_Light, R.style.Theme_YinJue_Light_Launch
        ),
        Option(
            IMMERSIVE, "沉浸动态 · 封面流色",
            "背景与光晕跟随封面取色流动，状态栏透明融入",
            R.style.Theme_YinJue_Immersive, R.style.Theme_YinJue_Immersive_Launch
        ),
        Option(
            BLUE, "蓝色 · 深海",
            "冷调深海蓝 · 沉稳耐看",
            R.style.Theme_YinJue_Blue, R.style.Theme_YinJue_Blue_Launch
        ),
        Option(
            GREEN, "绿色 · 松林",
            "松林绿 · 安静护眼",
            R.style.Theme_YinJue_Green, R.style.Theme_YinJue_Green_Launch
        ),
        Option(
            RED, "红色 · 绯红",
            "绯红氛围 · 呼应歌词页",
            R.style.Theme_YinJue_Red, R.style.Theme_YinJue_Red_Launch
        )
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

    // ---------------- 风格判定（布局已经 setTheme 后调用） ----------------

    fun styleOf(context: Context): Int =
        ThemeColors.resolve(context, R.attr.yinStyle, STYLE_CLASSIC)

    fun isVinyl(context: Context): Boolean = styleOf(context) == STYLE_VINYL

    fun isPaper(context: Context): Boolean = styleOf(context) == STYLE_PAPER

    fun isImmersive(context: Context): Boolean = styleOf(context) == STYLE_IMMERSIVE
}
