package com.yinjue.music

import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.util.ColorArt
import com.yinjue.music.util.StyleKit
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 三套界面风格（黑胶夜听 / 清透日间 / 沉浸动态）的属性与排版回归 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class StyleThemeTest {

    @Test
    fun everyThemeDeclaresStyleAndGlow() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val expected = mapOf(
            ThemeStore.DARK to ThemeStore.STYLE_VINYL,
            ThemeStore.LIGHT to ThemeStore.STYLE_PAPER,
            ThemeStore.IMMERSIVE to ThemeStore.STYLE_IMMERSIVE,
            ThemeStore.BLUE to ThemeStore.STYLE_CLASSIC,
            ThemeStore.GREEN to ThemeStore.STYLE_CLASSIC,
            ThemeStore.RED to ThemeStore.STYLE_CLASSIC
        )
        for (option in ThemeStore.options) {
            val themed = ContextThemeWrapper(ctx, option.style)
            check(ThemeStore.styleOf(themed) == expected[option.id]) {
                "主题 ${option.label} 的 yinStyle 不对"
            }
            check(ThemeColors.resolve(themed, R.attr.yinGlow, 0) != 0) {
                "主题 ${option.label} 缺少 yinGlow"
            }
        }
    }

    @Test
    fun styleHelpersFollowSelection() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        try {
            ThemeStore.set(ctx, ThemeStore.IMMERSIVE)
            check(ThemeStore.themeStyle(ctx) == R.style.Theme_YinJue_Immersive)
            check(ThemeStore.launchStyle(ctx) == R.style.Theme_YinJue_Immersive_Launch)
            check(ThemeStore.optionOf(ThemeStore.IMMERSIVE).label.contains("沉浸"))
            check(ThemeStore.isImmersive(ContextThemeWrapper(ctx, ThemeStore.themeStyle(ctx))))

            ThemeStore.set(ctx, ThemeStore.LIGHT)
            check(ThemeStore.isPaper(ContextThemeWrapper(ctx, ThemeStore.themeStyle(ctx))))

            ThemeStore.set(ctx, ThemeStore.DARK)
            check(ThemeStore.isVinyl(ContextThemeWrapper(ctx, ThemeStore.themeStyle(ctx))))
        } finally {
            ThemeStore.set(ctx, ThemeStore.DARK)
        }
    }

    @Test
    fun heroTitleIsLargerOnPaperThanVinyl() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val paper = TextView(ContextThemeWrapper(ctx, R.style.Theme_YinJue_Light)).apply {
            textSize = 16f
            StyleKit.applyHero(this)
        }
        val vinyl = TextView(ContextThemeWrapper(ctx, R.style.Theme_YinJue)).apply {
            textSize = 16f
            StyleKit.applyHero(this)
        }
        check(paper.textSize > vinyl.textSize) { "纸白风格的大标题应明显大于黑胶夜听" }
        check(paper.textSize > 20f) { "纸白大标题字号未放大" }
    }

    @Test
    fun colorArtExtractsSaturatedColorAndBlends() {
        // 2x2 纯红图：应取到红色
        val red = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(220, 40, 40))
        }
        val sampled = ColorArt.averageColor(red)
        check(sampled != null && android.graphics.Color.red(sampled) > 150) { "封面取色失败" }
        // 纯灰图无饱和色，返回 null 交给主题强调色兜底
        val gray = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(128, 128, 128))
        }
        check(ColorArt.averageColor(gray) == null) { "纯灰封面不应取色" }
        // 混合结果位于两端之间
        val blended = ColorArt.blend(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0.5f)
        check(android.graphics.Color.red(blended) in 120..135) { "混色比例不正确" }
    }
}
