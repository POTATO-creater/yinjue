package com.yinjue.music

import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.ui.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 启动冒烟测试。
 *
 * 这类测试不验证业务逻辑，只回答一个问题：**App 能不能打开**。
 * v1.0.0 的「装上就闪退」就是因为启动期去连播放服务，而普通编译发现不了。
 *
 * 跑法：./gradlew :app:testDebugUnitTest
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27, 34])   // 27 = Android 8.1（目标最低版本），34 = 当前主流
class StartupTest {

    @Test
    fun applicationOnCreate() {
        val app = ApplicationProvider.getApplicationContext<App>()
        check(app.packageName.isNotBlank())
    }

    @Test
    fun mainActivityStartsAndFinishes() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        check(!activity.isFinishing) { "MainActivity 启动后立即结束了" }
        controller.pause().stop().destroy()
    }

    @Test
    fun switchAllTabs() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        // 依次点所有 Tab，确保懒加载的 Fragment 都能正常创建
        for (tab in listOf(
            MainActivity.TAB_DOWNLOAD,
            MainActivity.TAB_LIBRARY,
            MainActivity.TAB_MINE,
            MainActivity.TAB_SEARCH
        )) {
            val nav = activity.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(
                R.id.bottom_nav
            )
            val id = when (tab) {
                MainActivity.TAB_DOWNLOAD -> R.id.nav_download
                MainActivity.TAB_LIBRARY -> R.id.nav_library
                MainActivity.TAB_MINE -> R.id.nav_mine
                else -> R.id.nav_search
            }
            nav.selectedItemId = id
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        controller.pause().stop().destroy()
    }
}
