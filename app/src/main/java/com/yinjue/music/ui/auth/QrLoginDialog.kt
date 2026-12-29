package com.yinjue.music.ui.auth

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.remote.NcmAuthApi
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.ThemeColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 网易云扫码登录弹窗。
 *
 * 用自建 API 的 /login/qr/key → /login/qr/create → /login/qr/check 三步流程；
 * 二维码有效期 2 分钟，成功后把 MUSIC_U cookie 持久化，弹窗自动关闭。
 */
object QrLoginDialog {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onLoggedIn: () -> Unit = {}
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val imageSize = (200 * density).toInt()

        val qr = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(imageSize, imageSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.auth_qr_desc)
        }
        val status = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTextColor(ThemeColors.textSecondary(context))
            setPadding(0, (12 * density).toInt(), 0, 0)
            text = context.getString(R.string.auth_qr_loading)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
            addView(qr)
            addView(status)
        }

        var pollJob: Job? = null
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auth_qr_title)
            .setMessage(R.string.auth_qr_tip)
            .setView(root)
            .setNeutralButton(R.string.auth_switch_login) { _, _ ->
                dialog.dismiss()
                LoginEntryDialog.show(context, owner, onLoggedIn)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        fun decodeQr(dataUri: String) {
            val b64 = dataUri.substringAfter("base64,", "")
            if (b64.isBlank()) return
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            qr.setImageBitmap(bitmap)
        }

        pollJob = owner.lifecycleScope.launch {
            val key = NcmAuthApi.qrKey(context)
            if (key == null) {
                status.text = context.getString(R.string.auth_qr_failed)
                return@launch
            }
            val img = NcmAuthApi.qrImage(context, key)
            if (img == null) {
                status.text = context.getString(R.string.auth_qr_failed)
                return@launch
            }
            decodeQr(img)
            status.text = context.getString(R.string.auth_qr_waiting)

            repeat(60) {
                if (!isActive) return@launch
                delay(2000)
                val r = NcmAuthApi.qrCheck(context, key)
                when {
                    r.success -> {
                        AuthCookieStore.save(context, r.cookie)
                        val name = NcmAuthApi.refreshProfile(context)
                        Toast.makeText(
                            context,
                            context.getString(R.string.auth_login_ok, name.ifBlank { "网易云用户" }),
                            Toast.LENGTH_SHORT
                        ).show()
                        dialog.dismiss()
                        onLoggedIn()
                        return@launch
                    }
                    r.code == 802 -> status.text = context.getString(R.string.auth_qr_confirmed)
                    r.expired -> {
                        status.text = context.getString(R.string.auth_qr_expired)
                        return@launch
                    }
                    r.code < 0 -> status.text = context.getString(R.string.auth_qr_failed)
                }
            }
            status.text = context.getString(R.string.auth_qr_expired)
        }

        dialog.setOnDismissListener { pollJob?.cancel() }
        dialog.show()
        // 弹窗宽一点，避免二维码被挤小
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.86).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}
