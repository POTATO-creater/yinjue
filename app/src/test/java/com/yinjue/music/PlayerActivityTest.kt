package com.yinjue.music

import android.content.Context
import android.graphics.Outline
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.ThemeStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 播放页真机差异回归测试（v1.0.16）。
 *
 * v1.0.15 曾出现「一打开播放界面就应用已停止」，而基础启动测试全绿：
 * 说明问题藏在「启动之后的操作 / 特定主题 / 布局未完成时的轮廓计算」。
 * 这里把播放页在五套主题下完整跑一遍（启动 + 唱片/歌词切换 + 销毁），
 * 并单独验证圆形封面在 0 宽高时不会抛异常。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27, 34])
class PlayerActivityTest {

    @Test
    fun startAndToggleViewsInEveryTheme() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            for (option in ThemeStore.options) {
                ThemeStore.set(ctx, option.id)
                val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
                val activity = controller.get()
                check(!activity.isFinishing) { "播放页在主题 ${option.label} 下启动即结束" }

                // 唱片层 → 歌词层 → 唱片层，以及右上角切换按钮
                // 不点播放/暂停键：Robolectric 无法真正绑定 Media3 服务
                activity.findViewById<View>(R.id.cover_layer).performClick()
                activity.findViewById<View>(R.id.lyric_layer).performClick()
                activity.findViewById<View>(R.id.btn_toggle_view).performClick()

                controller.pause().stop().destroy()
            }
        } finally {
            ThemeStore.set(ctx, ThemeStore.DARK)
        }
    }

    @Test
    fun circleCoverOutlineHandlesZeroSize() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val activity = controller.get()
        val cover = activity.findViewById<View>(R.id.iv_cover)
        val provider = cover.outlineProvider
        check(provider != null) { "圆形封面缺少 outlineProvider" }

        // 模拟布局尚未完成时 width/height 均为 0 的情形：不得抛异常
        val zeroSized = View(activity)
        provider!!.getOutline(zeroSized, Outline())

        controller.pause().stop().destroy()
    }
}
