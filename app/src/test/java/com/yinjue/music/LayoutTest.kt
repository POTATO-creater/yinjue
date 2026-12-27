package com.yinjue.music

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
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
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class LayoutTest {

    private fun themed() = ContextThemeWrapper(
        RuntimeEnvironment.getApplication(),
        R.style.Theme_YinJue
    )

    @Test
    fun inflateAllLayouts() {
        val ctx = themed()
        val inflater = LayoutInflater.from(ctx)
        val names = listOf(
            "activity_main", "view_mini_player", "fragment_search",
            "fragment_discover", "fragment_podcast", "fragment_music_hub",
            "fragment_download", "fragment_library", "activity_player", "activity_playlist",
            "item_song", "item_download", "item_library",
            "item_podcast_category", "item_podcast_radio"
        )
        for (name in names) {
            val id = ctx.resources.getIdentifier(name, "layout", ctx.packageName)
            check(id != 0) { "布局缺失: $name" }
            inflater.inflate(id, null, false)
        }
    }
}
