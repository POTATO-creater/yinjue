package com.yinjue.music.ui.auth

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R

/**
 * 网易云登录方式统一入口。
 *
 * 扫码登录依赖网易云 App 确认，偶尔会被它的客户端风控拦截；
 * 这里同时提供手机号验证码与 Cookie 导入两条兜底路，三条路共用同一份登录态。
 */
object LoginEntryDialog {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onLoggedIn: () -> Unit = {}
    ) {
        val items = arrayOf(
            context.getString(R.string.auth_entry_phone),
            context.getString(R.string.auth_entry_qr),
            context.getString(R.string.auth_entry_cookie)
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auth_entry_title)
            .setMessage(R.string.auth_entry_desc)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> PhoneLoginDialog.show(context, owner, onLoggedIn)
                    1 -> QrLoginDialog.show(context, owner, onLoggedIn)
                    else -> CookieImportDialog.show(context, owner, onLoggedIn)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
