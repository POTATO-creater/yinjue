package com.yinjue.music.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore

/**
 * 配色 / 风格选择弹窗（v1.0.27 重做）。
 *
 * 旧版用 setSingleChoiceItems，在部分机型上列表项渲染不出来（和登录弹窗同一个坑），
 * 这里改成自定义卡片行：左侧色块预览（底色 + 强调点），右侧名称 + 一句说明，
 * 选中项描边并显示对勾。六套主题全部列在这里，前三套就是三种主风格。
 */
object ThemeChooserDialog {

    fun show(context: Context, onSelected: () -> Unit) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val currentId = ThemeStore.current(context)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val scroll = ScrollView(context).apply {
            addView(container)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (420 * density).toInt()
            )
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.mine_theme_dialog_title)
            .setView(scroll)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        ThemeStore.options.forEach { option ->
            val themed = ContextThemeWrapper(context, option.style)
            val bg = ThemeColors.bg(themed)
            val surface = ThemeColors.surface(themed)
            val accent = ThemeColors.accent(themed)
            val line = ThemeColors.line(themed)
            val textPrimary = ThemeColors.textPrimary(themed)
            val textSecondary = ThemeColors.textSecondary(themed)
            val selected = option.id == currentId

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(11), dp(10), dp(11))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(surface)
                    setStroke(dp(if (selected) 1.5f.toInt().coerceAtLeast(1) else 1), if (selected) accent else line)
                }
                isClickable = true
                setOnClickListener {
                    ThemeStore.set(context, option.id)
                    dialog.dismiss()
                    onSelected()
                }
            }

            // 色块预览：外框底色 + 中间强调色圆点
            val swatch = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(bg)
                    setStroke(dp(1), line)
                }
            }
            swatch.addView(View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER).apply {
                    // 圆形强调点
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
            })
            row.addView(swatch)

            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(12)
                }
            }
            texts.addView(TextView(context).apply {
                text = option.label
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            })
            texts.addView(TextView(context).apply {
                text = option.desc
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(texts)

            if (selected) {
                row.addView(ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) }
                    setImageResource(R.drawable.ic_check)
                    setColorFilter(accent)
                })
            }

            container.addView(row)
        }

        dialog.show()
    }
}
