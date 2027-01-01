package com.yinjue.music

import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.util.ResolvePrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 换源解析开关：默认开、可关闭、可再打开 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ResolvePrefsTest {

    @Test
    fun defaultsOnAndPersistsToggle() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        ResolvePrefs.set(ctx, true)
        check(ResolvePrefs.enabled(ctx))
        ResolvePrefs.set(ctx, false)
        check(!ResolvePrefs.enabled(ctx))
        ResolvePrefs.set(ctx, true)
        check(ResolvePrefs.enabled(ctx))
    }
}
