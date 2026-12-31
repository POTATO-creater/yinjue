package com.yinjue.music.util

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/**
 * 三套界面风格的轻量排版工具。
 *
 * 色值已经由 ?attr/yin* 统一处理，这里只负责「色值表达不了的差异」：
 * - 清透日间（paper）：大标题改成衬线大字 + 更宽的标题字距，像杂志/唱片内页；
 * - 黑胶夜听（vinyl）：标题略放大、加字距，强化海报感；
 * - 沉浸动态（immersive）：标题放大但不抢戏；
 * - 经典配色（classic）：保持布局原始字号。
 *
 * 所有调用都做了兜底，任何异常都不应影响页面展示。
 */
object StyleKit {

    fun applyHero(tv: TextView) {
        runCatching {
            val ctx: Context = tv.context
            when (ThemeStore.styleOf(ctx)) {
                ThemeStore.STYLE_PAPER -> {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    tv.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    tv.letterSpacing = 0.02f
                }
                ThemeStore.STYLE_VINYL -> {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                    tv.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    tv.letterSpacing = 0.04f
                }
                ThemeStore.STYLE_IMMERSIVE -> {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                    tv.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    tv.letterSpacing = 0.01f
                }
            }
        }
    }
}
