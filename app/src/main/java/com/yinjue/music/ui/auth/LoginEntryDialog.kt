package com.yinjue.music.ui.auth

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.util.ThemeColors

/**
 * 网易云登录方式统一入口。
 *
 * 用自定义按钮行而不是 setItems：某些设备/主题下 setItems 的列表不会渲染，
 * 会导致弹窗只剩标题和「取消」，用户看不到任何登录方式。
 * 扫码、手机号验证码、Cookie 导入三条路共用同一份登录态。
 */
object LoginEntryDialog {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onLoggedIn: () -> Unit = {}
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val gap = (8 * density).toInt()

        val entries = listOf(
            Entry(
                context.getString(R.string.auth_entry_phone),
                context.getString(R.string.auth_entry_phone_sub),
                recommended = true
            ),
            Entry(
                context.getString(R.string.auth_entry_qr),
                context.getString(R.string.auth_entry_qr_sub),
                recommended = false
            ),
            Entry(
                context.getString(R.string.auth_entry_cookie),
                context.getString(R.string.auth_entry_cookie_sub),
                recommended = false
            )
        )

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, gap)
        }

        lateinit var dialog: androidx.appcompat.app.AlertDialog
        entries.forEachIndexed { index, entry ->
            val title = TextView(context).apply {
                text = entry.title
                textSize = 14.5f
                setTextColor(ThemeColors.textPrimary(context))
            }
            val sub = TextView(context).apply {
                text = entry.subtitle
                textSize = 11.5f
                setTextColor(ThemeColors.textSecondary(context))
                setPadding(0, (3 * density).toInt(), 0, 0)
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(ThemeColors.surface2(context))
                    setStroke(
                        (1 * density).toInt(),
                        if (entry.recommended) ThemeColors.accent(context) else ThemeColors.line(context)
                    )
                    cornerRadius = 10 * density
                }
                setPadding((14 * density).toInt(), (11 * density).toInt(), (14 * density).toInt(), (11 * density).toInt())
                addView(title)
                addView(sub)
                setOnClickListener {
                    dialog.dismiss()
                    when (index) {
                        0 -> PhoneLoginDialog.show(context, owner, onLoggedIn)
                        1 -> QrLoginDialog.show(context, owner, onLoggedIn)
                        else -> CookieImportDialog.show(context, owner, onLoggedIn)
                    }
                }
            }
            root.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = gap }
            )
        }

        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auth_entry_title)
            .setView(root)
            .setNegativeButton(R.string.action_cancel, null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.88).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private data class Entry(val title: String, val subtitle: String, val recommended: Boolean)
}
