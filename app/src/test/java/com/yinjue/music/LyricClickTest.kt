package com.yinjue.music

import android.view.ViewGroup
import android.widget.FrameLayout
import com.yinjue.music.ui.player.LyricAdapter
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.LyricLine
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 播放页歌词点击与唱针层级回归测试（v1.0.17）。
 *
 * 两条用户反馈：
 * 1. 点歌词应跳到该句时间（而非退回唱片），点空白处才回唱片；
 * 2. 唱针不能被黑胶唱片挡住。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27, 34])
class LyricClickTest {

    @Test
    fun clickingLyricLineReportsThatLine() {
        val lines = listOf(
            LyricLine(0L, "第一句"),
            LyricLine(12345L, "第二句"),
            LyricLine(67890L, "第三句")
        )
        var clicked: LyricLine? = null
        val adapter = LyricAdapter { clicked = it }
        adapter.submit(lines)

        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val parent = FrameLayout(controller.get())
        val vh = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(vh, 1)
        vh.text.performClick()

        check(clicked == lines[1]) { "点击第 2 句应回调 timeMs=12345，实际 $clicked" }
        controller.pause().stop().destroy()
    }

    @Test
    fun lyricViewBlankAreaReturnsToCover() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val activity = controller.get()
        val coverLayer = activity.findViewById<FrameLayout>(R.id.cover_layer)
        val lyricLayer = activity.findViewById<FrameLayout>(R.id.lyric_layer)

        // 唱片层 → 歌词层 → 点空白回唱片层
        coverLayer.performClick()
        check(lyricLayer.visibility == android.view.View.VISIBLE) { "点唱片层应进入歌词层" }
        lyricLayer.performClick()
        check(coverLayer.visibility == android.view.View.VISIBLE) { "点歌词层空白应返回唱片层" }

        controller.pause().stop().destroy()
    }

    @Test
    fun tonearmIsDrawnAboveVinyl() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val activity = controller.get()
        val coverLayer = activity.findViewById<FrameLayout>(R.id.cover_layer)
        val vinyl = activity.findViewById<android.view.View>(R.id.vinyl)
        val tonearm = activity.findViewById<android.view.View>(R.id.iv_tonearm)

        val vinylIndex = (0 until coverLayer.childCount).first { coverLayer.getChildAt(it) === vinyl }
        val tonearmIndex = (0 until coverLayer.childCount).first { coverLayer.getChildAt(it) === tonearm }
        check(tonearmIndex > vinylIndex) { "唱针必须声明在唱片之后才能盖在唱片上" }
        check(tonearm.elevation > 0f) { "唱针应有 elevation 保险" }

        controller.pause().stop().destroy()
    }
}
