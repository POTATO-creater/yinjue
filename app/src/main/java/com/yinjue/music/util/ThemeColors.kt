package com.yinjue.music.util

import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import com.yinjue.music.R

/**
 * 从当前主题解析语义颜色。
 *
 * Adapter / 自定义 View 里偶尔需要拿具体色值（比如歌词高亮、收藏红心），
 * 不能直接写 @color 或 0xFFxxxxxx，否则换配色时不跟着变。
 * 统一通过这里按 ?attr/yin* 取，代码里就再没有「写死的颜色」。
 */
object ThemeColors {

    fun resolve(context: Context, attr: Int, fallback: Int = 0xFF888888.toInt()): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
    }

    fun stateList(context: Context, attr: Int): ColorStateList =
        ColorStateList.valueOf(resolve(context, attr))

    fun bg(c: Context) = resolve(c, R.attr.yinBg)
    fun surface(c: Context) = resolve(c, R.attr.yinSurface)
    fun surface2(c: Context) = resolve(c, R.attr.yinSurface2)
    fun line(c: Context) = resolve(c, R.attr.yinLine)
    fun textPrimary(c: Context) = resolve(c, R.attr.yinTextPrimary)
    fun textSecondary(c: Context) = resolve(c, R.attr.yinTextSecondary)
    fun textDim(c: Context) = resolve(c, R.attr.yinTextDim)
    fun accent(c: Context) = resolve(c, R.attr.yinAccent)
    fun orange(c: Context) = resolve(c, R.attr.yinOrange)
    fun green(c: Context) = resolve(c, R.attr.yinGreen, 0xFF6F9E6F.toInt())
    fun gold(c: Context) = resolve(c, R.attr.yinGold, 0xFFD9A75A.toInt())
    fun track(c: Context) = resolve(c, R.attr.yinTrack)
}
