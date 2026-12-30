package com.yinjue.music

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.yinjue.music.ui.auth.LoginEntryDialog
import com.yinjue.music.ui.ncm.OnlineHubActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** 登录方式入口弹窗必须真实渲染出三个可点按钮，而不是只显示标题与取消 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class LoginEntryDialogTest {

    private fun collectTexts(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is TextView) out.add(view.text.toString())
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) out.addAll(collectTexts(view.getChildAt(i)))
        }
        return out
    }

    @Test
    fun loginEntryDialogRendersThreeOptions() {
        val activity = Robolectric.buildActivity(OnlineHubActivity::class.java).setup().get()
        LoginEntryDialog.show(activity, activity)
        val dialog = ShadowAlertDialog.getLatestDialog() as? AlertDialog
        assertNotNull(dialog)
        val texts = collectTexts(dialog!!.window!!.decorView)
        val expected = listOf(
            activity.getString(R.string.auth_entry_phone),
            activity.getString(R.string.auth_entry_phone_sub),
            activity.getString(R.string.auth_entry_qr),
            activity.getString(R.string.auth_entry_qr_sub),
            activity.getString(R.string.auth_entry_cookie),
            activity.getString(R.string.auth_entry_cookie_sub)
        )
        expected.forEach { assertTrue("缺少登录选项文案: $it", it in texts) }
        dialog.dismiss()
    }
}
