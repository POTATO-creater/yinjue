package com.yinjue.music.ui.auth

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.remote.NcmAuthApi
import com.yinjue.music.data.remote.NcmPhoneAuthApi
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.ThemeColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 手机号 + 短信验证码登录，扫码被网易云 App 风控拦截时的兜底方式。
 *
 * 表单带明确字段标签，「获取验证码」紧跟手机号一行，避免把号码填进验证码框；
 * 不做本地格式校验，只判空，服务端提示原样展示。
 */
object PhoneLoginDialog {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onLoggedIn: () -> Unit = {}
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val gap = (10 * density).toInt()
        val small = (5 * density).toInt()

        fun label(text: String): TextView = TextView(context).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(ThemeColors.textSecondary(context))
        }

        fun input(hint: String, phone: Boolean = false): EditText = EditText(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            this.hint = hint
            textSize = 15f
            inputType = if (phone) InputType.TYPE_CLASS_PHONE else InputType.TYPE_CLASS_NUMBER
            setTextColor(ThemeColors.textPrimary(context))
            setHintTextColor(ThemeColors.textSecondary(context))
            background = GradientDrawable().apply {
                setColor(ThemeColors.surface2(context))
                setStroke((2 * density).toInt(), ThemeColors.line(context))
                cornerRadius = 8 * density
            }
            setPadding((12 * density).toInt(), (11 * density).toInt(), (12 * density).toInt(), (11 * density).toInt())
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }

        val etPhone = input(context.getString(R.string.auth_phone_placeholder), phone = true)
        val etCaptcha = input(context.getString(R.string.auth_captcha_placeholder))
        val btnSend = Button(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            text = context.getString(R.string.auth_send_captcha)
            textSize = 12f
            minWidth = 0
            minHeight = 0
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
        }
        val phoneRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(etPhone)
            addView(btnSend)
        }
        val tvStatus = TextView(context).apply {
            textSize = 12f
            setTextColor(ThemeColors.textSecondary(context))
            setPadding(0, gap, 0, 0)
            text = context.getString(R.string.auth_phone_tip)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, pad / 2)
            addView(label(context.getString(R.string.auth_phone_hint)))
            addView(phoneRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = small })
            addView(label(context.getString(R.string.auth_captcha_hint)), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = gap })
            addView(etCaptcha, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = small })
            addView(tvStatus)
        }

        /** 只做归一化与判空，不拦截格式；服务端错误原样展示 */
        fun readPhone(): String? {
            val phone = NcmPhoneAuthApi.normalizePhone(etPhone.text.toString())
            if (phone.isEmpty()) {
                tvStatus.text = context.getString(R.string.auth_phone_invalid)
                return null
            }
            return phone
        }

        var countdownJob: Job? = null
        var loginJob: Job? = null

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auth_phone_title)
            .setMessage(R.string.auth_phone_desc)
            .setView(root)
            .setPositiveButton(R.string.auth_login, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        btnSend.setOnClickListener {
            val phone = readPhone() ?: return@setOnClickListener
            countdownJob?.cancel()
            countdownJob = owner.lifecycleScope.launch {
                tvStatus.text = context.getString(R.string.auth_sending_captcha)
                btnSend.isEnabled = false
                val result = runCatching { NcmPhoneAuthApi.sendCaptcha(context, phone) }
                    .getOrElse { Result.failure(it) }
                result.onSuccess {
                    tvStatus.text = context.getString(R.string.auth_captcha_sent)
                    for (sec in 60 downTo 1) {
                        if (!isActive) return@launch
                        btnSend.text = context.getString(R.string.auth_resend_in, sec)
                        delay(1000)
                    }
                    btnSend.isEnabled = true
                    btnSend.text = context.getString(R.string.auth_send_captcha)
                }.onFailure { e ->
                    btnSend.isEnabled = true
                    tvStatus.text = e.message ?: context.getString(R.string.auth_qr_failed)
                }
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val phone = readPhone() ?: return@setOnClickListener
                    val captcha = etCaptcha.text.toString().trim()
                    if (captcha.isEmpty()) {
                        tvStatus.text = context.getString(R.string.auth_captcha_invalid)
                        return@setOnClickListener
                    }
                    loginJob?.cancel()
                    loginJob = owner.lifecycleScope.launch {
                        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled = false
                        tvStatus.text = context.getString(R.string.auth_logging_in)
                        val result = runCatching { NcmPhoneAuthApi.loginByCaptcha(context, phone, captcha) }
                            .getOrElse { Result.failure(it) }
                        result.onSuccess { cookie ->
                            AuthCookieStore.save(context, cookie)
                            val name = NcmAuthApi.refreshProfile(context)
                            Toast.makeText(
                                context,
                                context.getString(R.string.auth_login_ok, name.ifBlank { "网易云用户" }),
                                Toast.LENGTH_SHORT
                            ).show()
                            dialog.dismiss()
                            onLoggedIn()
                        }.onFailure { e ->
                            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            tvStatus.text = e.message ?: context.getString(R.string.auth_qr_failed)
                        }
                    }
                }
        }

        dialog.setOnDismissListener {
            countdownJob?.cancel()
            loginJob?.cancel()
        }
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.90).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
