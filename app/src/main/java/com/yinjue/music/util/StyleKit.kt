package com.yinjue.music.util

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/**
 * 页面大标题的排版工具。
 *
 * 两套主题统一走「衬线 + 加粗 + 微字距」的杂志风：墨略小（26sp），纸略大（27sp），
 * 和 10sp 的眉标拉开层次。所有调用都做了兜底，异常不影响页面展示。
 */
object StyleKit {

    fun applyHero(tv: TextView) {
        runCatching {
            val ctx: Context = tv.context
            val size = if (ThemeStore.styleOf(ctx) == ThemeStore.STYLE_PAPER) 27f else 26f
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            tv.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            tv.letterSpacing = 0.02f
        }
    }
}
