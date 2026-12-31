package com.yinjue.music

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.yinjue.music.ui.ncm.OnlineHubActivity
import com.yinjue.music.ui.theme.ThemeChooserDialog
import com.yinjue.music.util.ThemeStore
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/**
 * 配色 / 风格弹窗必须真实渲染出全部六项（含名称与说明），
 * 防止再出现 setSingleChoiceItems 在某些机型上列表空白的问题。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ThemeChooserDialogTest {

    private fun collectTexts(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is TextView) out.add(view.text.toString())
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) out.addAll(collectTexts(view.getChildAt(i)))
        }
        return out
    }

    @Test
    fun chooserRendersAllStylesWithDescriptions() {
        val activity = Robolectric.buildActivity(OnlineHubActivity::class.java).setup().get()
        ThemeChooserDialog.show(activity) {}
        val dialog = ShadowAlertDialog.getLatestDialog() as? AlertDialog
        assertNotNull(dialog)
        val texts = collectTexts(dialog!!.window!!.decorView)
        ThemeStore.options.forEach { option ->
            assertTrue("缺少风格名称: ${option.label}", option.label in texts)
            assertTrue("缺少风格说明: ${option.desc}", option.desc in texts)
        }
        dialog.dismiss()
    }
}
