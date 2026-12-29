package com.yinjue.music

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import com.yinjue.music.util.ThemeStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 布局冒烟测试。
 *
 * 用**真实主题 + 最低支持版本（API 27）**去 inflate 每个布局。
 * 布局里引用了不存在的 attr、dimen，或者用了高版本才有的控件属性，
 * 编译期都不报错，真机上就是「一进页面就崩」。这个测试专门抓这类问题。
 *
 * v1.0.15 起五套主题都要过一遍，确保每套的 ?attr/yin* 都定义齐全。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class LayoutTest {

    private fun themed(style: Int = R.style.Theme_YinJue) = ContextThemeWrapper(
        RuntimeEnvironment.getApplication(),
        style
    )

    private val layoutNames = listOf(
        "activity_main", "view_mini_player", "fragment_search",
        "fragment_discover", "fragment_podcast", "fragment_music_hub",
        "fragment_download", "fragment_library", "fragment_mine", "activity_player", "activity_playlist",
        "activity_ncm_browser", "activity_comment", "activity_online_hub",
        "item_ncm_hit", "item_comment", "item_online_entry",
        "item_song", "item_download", "item_library", "item_lyric",
        "item_podcast_category", "item_podcast_radio"
    )

    @Test
    fun inflateAllLayouts() {
        inflateWithTheme(R.style.Theme_YinJue)
    }

    @Test
    fun inflateAllLayoutsInEveryTheme() {
        for (option in ThemeStore.options) {
            inflateWithTheme(option.style)
        }
    }

    private fun inflateWithTheme(style: Int) {
        val ctx = themed(style)
        val inflater = LayoutInflater.from(ctx)
        for (name in layoutNames) {
            val id = ctx.resources.getIdentifier(name, "layout", ctx.packageName)
            check(id != 0) { "布局缺失: $name" }
            inflater.inflate(id, null, false)
        }
    }
}
