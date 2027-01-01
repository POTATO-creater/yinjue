package com.yinjue.music

import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 两套配色（墨 / 纸）的属性完整性 + 持久化回归 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ThemeStoreTest {

    @Test
    fun allThemesResolveDistinctSemanticColors() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val backgrounds = mutableSetOf<Int>()
        val accents = mutableSetOf<Int>()

        check(ThemeStore.options.size == 2) { "应只有墨 / 纸两套主题" }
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
        check(backgrounds.size == 2) { "两套主题底色有重复" }
        check(accents.size == 2) { "两套主题强调色过于雷同" }
    }

    @Test
    fun selectionPersists() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        ThemeStore.set(ctx, ThemeStore.DARK)
        check(ThemeStore.current(ctx) == ThemeStore.DARK)
        ThemeStore.set(ctx, ThemeStore.LIGHT)
        check(ThemeStore.current(ctx) == ThemeStore.LIGHT)
        check(ThemeStore.themeStyle(ctx) == R.style.Theme_YinJue_Light)
        check(ThemeStore.launchStyle(ctx) == R.style.Theme_YinJue_Light_Launch)
        ThemeStore.set(ctx, ThemeStore.DARK)
    }

    @Test
    fun legacyThemeIdFallsBackToInk() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        ctx.getSharedPreferences("yinjue_theme", 0).edit().putString("theme_id", "green").commit()
        check(ThemeStore.current(ctx) == ThemeStore.DARK) { "旧版配色应回落到墨" }
        ctx.getSharedPreferences("yinjue_theme", 0).edit().putString("theme_id", "dark").commit()
    }
}
