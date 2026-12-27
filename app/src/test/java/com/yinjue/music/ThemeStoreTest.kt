package com.yinjue.music

import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 五套配色的属性完整性 + 持久化回归 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ThemeStoreTest {

    @Test
    fun allThemesResolveDistinctSemanticColors() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val backgrounds = mutableSetOf<Int>()
        val accents = mutableSetOf<Int>()

        for (option in ThemeStore.options) {
            val themed = android.view.ContextThemeWrapper(ctx, option.style)
            val bg = ThemeColors.bg(themed)
            val accent = ThemeColors.accent(themed)
            val textPrimary = ThemeColors.textPrimary(themed)
            check(bg != 0) { "主题 ${option.label} 缺少 yinBg" }
            check(accent != 0) { "主题 ${option.label} 缺少 yinAccent" }
            check(textPrimary != 0) { "主题 ${option.label} 缺少 yinTextPrimary" }
            backgrounds += bg
            accents += accent
        }
        check(backgrounds.size == ThemeStore.options.size) { "五套主题底色有重复" }
        check(accents.size >= 4) { "五套主题强调色过于雷同" }
    }

    @Test
    fun selectionPersists() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        check(ThemeStore.current(ctx) == ThemeStore.DARK)
        ThemeStore.set(ctx, ThemeStore.GREEN)
        check(ThemeStore.current(ctx) == ThemeStore.GREEN)
        check(ThemeStore.themeStyle(ctx) == R.style.Theme_YinJue_Green)
        check(ThemeStore.launchStyle(ctx) == R.style.Theme_YinJue_Green_Launch)
        ThemeStore.set(ctx, ThemeStore.DARK)
    }
}
