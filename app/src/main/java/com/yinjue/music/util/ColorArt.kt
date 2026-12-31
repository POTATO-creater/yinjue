package com.yinjue.music.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.graphics.ColorUtils

/**
 * 封面取色与光晕/渐变绘制工具。
 *
 * 播放页（v1.0.15）和主界面沉浸背景（v1.0.27）共用同一套算法：
 * 取 16x16 缩略图里偏饱和的像素求平均，再和主题底色按比例混合，
 * 既有封面的氛围，又不会把文字压得看不清。
 */
object ColorArt {

    /** 从封面取主色；整张图都很灰时返回 null，由调用方回退到主题强调色 */
    fun averageColor(bitmap: Bitmap): Int? = runCatching {
        val small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val c = small.getPixel(x, y)
                val rr = Color.red(c)
                val gg = Color.green(c)
                val bb = Color.blue(c)
                if (maxOf(rr, gg, bb) - minOf(rr, gg, bb) > 18 && maxOf(rr, gg, bb) > 40) {
                    r += rr
                    g += gg
                    b += bb
                    count++
                }
            }
        }
        if (count > 0) Color.rgb(r / count, g / count, b / count) else null
    }.getOrNull()

    fun blend(from: Int, to: Int, ratio: Float): Int = ColorUtils.blendARGB(from, to, ratio)

    fun withAlpha(color: Int, alpha: Int): Int =
        ColorUtils.setAlphaComponent(color, alpha.coerceIn(0, 255))

    /** 由封面主色 + 主题底色混出上下两段柔和渐变 */
    fun ambient(base: Int, bg: Int, topMix: Float, bottomMix: Float): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend(base, bg, topMix), blend(base, bg, bottomMix))
        )

    /** 给 View 铺一层径向光晕（中心浓、边缘透明） */
    fun applyRadialGlow(view: View, color: Int, radiusPx: Float) {
        val d = runCatching {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(
                    withAlpha(color, 0xCC),
                    withAlpha(color, 0x55),
                    Color.TRANSPARENT
                )
                gradientRadius = radiusPx
            }
        }.getOrNull() ?: return
        view.background = d
    }
}
