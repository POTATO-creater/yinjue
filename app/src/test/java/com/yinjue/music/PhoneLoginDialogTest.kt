package com.yinjue.music

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.yinjue.music.ui.auth.PhoneLoginDialog
import com.yinjue.music.ui.ncm.OnlineHubActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** 手机号表单必须有清晰标签，且「获取验证码」紧跟手机号输入框，避免填错栏 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class PhoneLoginDialogTest {

    private fun collectTexts(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is TextView) out.add(view.text.toString())
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) out.addAll(collectTexts(view.getChildAt(i)))
        }
        return out
    }

    private fun findByHint(view: View, hint: String): EditText? {
        if (view is EditText && view.hint.toString() == hint) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findByHint(view.getChildAt(i), hint)?.let { return it }
            }
        }
        return null
    }

    private fun findSendButton(view: View, label: String): Button? {
        if (view is Button && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findSendButton(view.getChildAt(i), label)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun phoneFormHasLabelsAndSendButtonNextToPhoneInput() {
        val activity = Robolectric.buildActivity(OnlineHubActivity::class.java).setup().get()
        PhoneLoginDialog.show(activity, activity)
        val dialog = ShadowAlertDialog.getLatestDialog() as? AlertDialog
        assertNotNull(dialog)
        val decor = dialog!!.window!!.decorView
        val texts = collectTexts(decor)
        assertTrue("缺少手机号标签", activity.getString(R.string.auth_phone_hint) in texts)
        assertTrue("缺少验证码标签", activity.getString(R.string.auth_captcha_hint) in texts)

        val etPhone = findByHint(decor, activity.getString(R.string.auth_phone_placeholder))
        val etCaptcha = findByHint(decor, activity.getString(R.string.auth_captcha_placeholder))
        val btnSend = findSendButton(decor, activity.getString(R.string.auth_send_captcha))
        assertNotNull(etPhone)
        assertNotNull(etCaptcha)
        assertNotNull(btnSend)
        assertEquals("获取验证码应与手机号同一行", etPhone!!.parent, btnSend!!.parent)
        assertTrue("验证码应单独一行", etCaptcha!!.parent != btnSend.parent)
        dialog.dismiss()
    }
}
