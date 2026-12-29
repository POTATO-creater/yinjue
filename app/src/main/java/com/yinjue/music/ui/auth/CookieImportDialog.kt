package com.yinjue.music.ui.auth

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.remote.NcmPhoneAuthApi
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.ThemeColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 手动导入 MUSIC_U Cookie：扫码和验证码都不可用时的终极兜底 */
object CookieImportDialog {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onLoggedIn: () -> Unit = {}
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val gap = (10 * density).toInt()

        val etCookie = EditText(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (110 * density).toInt()
            )
            hint = context.getString(R.string.auth_cookie_hint)
            textSize = 13f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(ThemeColors.textPrimary(context))
            setHintTextColor(ThemeColors.textDim(context))
            background = GradientDrawable().apply {
                setColor(ThemeColors.surface2(context))
                setStroke((1 * density).toInt(), ThemeColors.line(context))
                cornerRadius = 8 * density
            }
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val tvStatus = TextView(context).apply {
            textSize = 12f
            setTextColor(ThemeColors.textSecondary(context))
            setPadding(0, gap, 0, 0)
            text = context.getString(R.string.auth_cookie_tip)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, pad / 2)
            addView(etCookie)
            addView(tvStatus)
        }

        var job: Job? = null
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auth_cookie_title)
            .setMessage(R.string.auth_cookie_desc)
            .setView(root)
            .setPositiveButton(R.string.auth_cookie_import, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val cookie = NcmPhoneAuthApi.normalizeCookie(etCookie.text.toString())
                    if (cookie.isBlank()) {
                        tvStatus.text = context.getString(R.string.auth_cookie_invalid)
                        return@setOnClickListener
                    }
                    job?.cancel()
                    job = owner.lifecycleScope.launch {
                        val btn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                        btn.isEnabled = false
                        tvStatus.text = context.getString(R.string.auth_cookie_verifying)
                        val result = runCatching { NcmPhoneAuthApi.verifyCookie(context, cookie) }
                        val profile = result.getOrNull()
                        if (profile != null) {
                            AuthCookieStore.save(context, cookie, profile.first, profile.second)
                            Toast.makeText(
                                context,
                                context.getString(R.string.auth_login_ok, profile.first),
                                Toast.LENGTH_SHORT
                            ).show()
                            dialog.dismiss()
                            onLoggedIn()
                        } else {
                            btn.isEnabled = true
                            tvStatus.text = context.getString(R.string.auth_cookie_invalid)
                        }
                    }
                }
        }
        dialog.setOnDismissListener { job?.cancel() }
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.88).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}
