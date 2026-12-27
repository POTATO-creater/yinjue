package com.yinjue.music

import androidx.test.core.app.ApplicationProvider
import com.yinjue.music.ui.MainActivity
import com.yinjue.music.ui.player.PlayerActivity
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
    fun playerActivityStartsWithoutSong() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val activity = controller.get()
        check(!activity.isFinishing) { "PlayerActivity 启动后立即结束了" }
        controller.pause().stop().destroy()
    }

    @Test
    fun switchAllTabs() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        // 依次点所有 Tab，确保懒加载的 Fragment 都能正常创建。
        // 底部导航用 TabLayout，position 与 TAB_* 常量一一对应。
        val nav = activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.bottom_nav)
        for (tab in listOf(
            MainActivity.TAB_SEARCH,   // 发现（推荐+搜索）
            MainActivity.TAB_PODCAST,  // 播客
            MainActivity.TAB_LIBRARY,  // 音乐库（下载+本地）
            MainActivity.TAB_MINE
        )) {
            nav.getTabAt(tab)?.select()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        controller.pause().stop().destroy()
    }
}
