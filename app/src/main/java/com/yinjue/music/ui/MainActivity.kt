package com.yinjue.music.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.yinjue.music.BuildConfig
import com.yinjue.music.R
import com.yinjue.music.databinding.ActivityMainBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.discover.DiscoverFragment
import com.yinjue.music.ui.download.DownloadFragment
import com.yinjue.music.ui.library.LibraryFragment
import com.yinjue.music.ui.mine.MineFragment
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.search.SearchFragment
import com.yinjue.music.util.CrashHandler
import com.yinjue.music.util.MainThreadWatchdog
import com.yinjue.music.util.StartupTimer
import com.yinjue.music.util.StartupTrace
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 主界面：底部三 Tab + 迷你播放条。
 *
 * 三个 Tab 的 Fragment 是「用到才创建」（懒加载）：
 * - 启动时只建默认 Tab，其余等第一次点过去再建。
 * - 已经建好的用 show/hide 切换，不会丢搜索结果和滚动位置。
 *
 * 早期版本在启动时把三个 Fragment 一次性 add 进来，等于冷启动就把
 * 下载页的存储扫描、本地库的目录扫描全跑一遍，既慢又放大崩溃面。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var currentTab = TAB_SEARCH
    private var syncingNav = false

    /** 崩溃 / 自愈 / 启动慢弹窗一次只弹一个，避免窗口叠在一起 */
    private var diagnosticDialogShown = false

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate 之前：清单里给 MainActivity 挂的是 Theme.YinJue.Launch
        // （只有 windowBackground 不同），这里切回正常主题，否则整个界面都停在启动页样式。
        setTheme(R.style.Theme_YinJue)

        CrashHandler.markStage("MainActivity.super.onCreate")
        StartupTimer.mark(StartupTrace.Stage.ACTIVITY_START)
        super.onCreate(savedInstanceState)
        StartupTimer.mark(StartupTrace.Stage.ACTIVITY_SUPER)

        // 幂等：只保存 context，不会在这里连播放服务
        CrashHandler.markStage("MainActivity 初始化播放器")
        runCatching { PlayerHolder.init(this) }

        CrashHandler.markStage("MainActivity inflate 布局")
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        StartupTimer.mark(StartupTrace.Stage.ACTIVITY_INFLATE)

        CrashHandler.markStage("MainActivity 装配界面")
        setupBottomNav()
        setupMiniPlayer()
        observePlayer()
        StartupTimer.mark(StartupTrace.Stage.ACTIVITY_SETUP)

        val startTab = savedInstanceState?.getInt(KEY_TAB, TAB_SEARCH)
            ?: intent.getIntExtra(EXTRA_OPEN_TAB, TAB_SEARCH)
        CrashHandler.markStage("MainActivity 首屏 Fragment")
        switchTab(startTab)
        StartupTimer.mark(StartupTrace.Stage.ACTIVITY_FRAGMENT)

        askNotificationPermission()
        recordFirstFrame()
    }

    /**
     * 记录首帧时间点。
     *
     * 用 addOnPreDrawListener 而不是 onResume：onResume 时画面还没画出来，
     * 拿它当「用户看到界面」的时间点会低估。这里在第一次真正绘制前触发一次就摘掉监听。
     *
     * 注意：**这个回调在「布局/绘制遍历」中间**，只能改自己内存里的变量，
     * 绝对不能弹 Dialog、不能 requestLayout、不能碰别的 View。
     * 1.0.3 在这里直接弹「启动慢」的对话框，等于在一帧画到一半时插一个新的窗口，
     * 表现就是「启动页一闪，然后闪退」。所有弹窗统一 post 到这一帧画完之后。
     */
    private fun recordFirstFrame() {
        binding.root.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    binding.root.viewTreeObserver.removeOnPreDrawListener(this)
                    val total = runCatching {
                        StartupTimer.markFirstFrame(this@MainActivity)
                    }.getOrDefault(-1L)

                    CrashHandler.markStage("首帧完成")
                    // 这一帧已经结束，安全
                    binding.root.post { afterFirstFrame(total) }
                    return true
                }
            }
        )
    }

    /** 首帧之后统一处理弹窗，一次只弹一个，避免叠在一起 */
    private fun afterFirstFrame(totalMs: Long) {
        if (isFinishing || isDestroyed) return

        // 能走到这里说明启动成功，把「连续崩溃」计数清零
        runCatching { CrashHandler.resetStreak(this) }

        val handled = when {
            showLastCrashIfAny() -> true
            showHealNoteIfAny() -> true
            else -> false
        }
        if (handled) diagnosticDialogShown = true

        // 首帧前就慢：立刻弹。报告里已含 watchdog 在 attachBaseContext 之后抓到的结论。
        if (!handled && totalMs >= SLOW_START_MS) {
            diagnosticDialogShown = true
            showSlowStartupIfAny(totalMs)
        }

        // 首帧后再观察 8 秒。首帧只是启动主题背景先画出来，真正的界面内容可能随后才到；
        // 这段阻塞现有打点完全看不见，只能靠 watchdog。窗口结束时补一次弹窗。
        runCatching {
            MainThreadWatchdog.scheduleFinish {
                if (diagnosticDialogShown) return@scheduleFinish
                val w = runCatching { MainThreadWatchdog.snapshot() }.getOrNull()
                if (w?.detected == true) {
                    diagnosticDialogShown = true
                    showSlowStartupIfAny(totalMs)
                }
            }
        }
    }

    /**
     * 弹启动慢诊断：版本 + 完整时间线（含进程起点段）+ watchdog 结论 + 堆栈摘要。
     *
     * 用户可以直接选中复制或截图，不必连电脑抓 logcat。
     * 只读内存里的本次报告，不读落盘旧报告——旧版本曾把「进程起点算起 60 秒」
     * 写进落盘文本，读回来会再次误导。
     */
    private fun showSlowStartupIfAny(totalMs: Long) {
        val watchdog = runCatching { MainThreadWatchdog.snapshot() }.getOrNull()
        // 首帧快的场景，卡顿发生在首帧之后：此时也要弹，让用户看到 watchdog 结论
        if (totalMs < SLOW_START_MS && watchdog?.detected != true) return

        val cached = runCatching { StartupTimer.currentReport() }.getOrNull()
        // 首帧后才抓到的卡顿，缓存报告里的 watchdog 还是旧值，用最新结论刷新一下再显示。
        val fresh = if (cached != null && watchdog?.detected == true &&
            cached.watchdog?.detected != true
        ) cached.copy(watchdog = watchdog) else cached

        val body = runCatching { fresh?.format() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: buildString {
                appendLine("音掘 v${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）")
                append(
                    getString(
                        R.string.startup_slow_body,
                        String.format(Locale.CHINA, "%.1f", totalMs / 1000f)
                    )
                )
            }

        showTextDialog(title = getString(R.string.startup_slow_title), body = body)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_TAB, currentTab)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { switchTab(it.getIntExtra(EXTRA_OPEN_TAB, TAB_SEARCH)) }
    }

    // ---------------- Tab 切换 ----------------

    /**
     * 底部 6 个页签用 TabLayout 动态添加。
     * position 与 TAB_* 常量一一对应（见 TAB_ORDER），省去 id 映射。
     */
    private fun setupBottomNav() {
        TAB_ICONS.indices.forEach { i ->
            binding.bottomNav.addTab(
                binding.bottomNav.newTab()
                    .setIcon(TAB_ICONS[i])
                    .setText(getString(TAB_LABELS[i]))
            )
        }
        binding.bottomNav.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (!syncingNav) switchTab(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    /**
     * 切 Tab 只有三种情况：重复点当前 Tab（直接返回）、已建过（show/hide）、没建过（新建）。
     * 用 commitNow 而不是 commit，避免快速连点同一个 Tab 时重复 add 同一个 tag 导致崩溃。
     */
    private fun switchTab(tab: Int) {
        val tag = tagOf(tab)
        val fm = supportFragmentManager

        val target = fm.findFragmentByTag(tag)
        if (target != null && tab == currentTab && target.isVisible) {
            syncNavSelection(tab)
            return
        }
        currentTab = tab

        val tx = fm.beginTransaction()
        for (t in ALL_TAGS) {
            if (t == tag) continue
            fm.findFragmentByTag(t)?.let { tx.hide(it) }
        }

        if (target == null) {
            tx.add(R.id.fragment_container, createFragment(tab), tag)
        } else {
            tx.show(target)
        }
        tx.commitNow()

        syncNavSelection(tab)
    }

    private fun syncNavSelection(tab: Int) {
        val target = binding.bottomNav.getTabAt(tab) ?: return
        if (binding.bottomNav.selectedTabPosition != tab) {
            syncingNav = true
            target.select()
            syncingNav = false
        }
    }

    private fun createFragment(tab: Int): Fragment = when (tab) {
        TAB_RECOMMEND -> DiscoverFragment.newInstance(DiscoverFragment.MODE_RECOMMEND)
        TAB_PODCAST -> DiscoverFragment.newInstance(DiscoverFragment.MODE_PODCAST)
        TAB_DOWNLOAD -> DownloadFragment()
        TAB_LIBRARY -> LibraryFragment()
        TAB_MINE -> MineFragment()
        else -> SearchFragment()
    }

    private fun tagOf(tab: Int): String = when (tab) {
        TAB_RECOMMEND -> TAG_RECOMMEND
        TAB_PODCAST -> TAG_PODCAST
        TAB_DOWNLOAD -> TAG_DOWNLOAD
        TAB_LIBRARY -> TAG_LIBRARY
        TAB_MINE -> TAG_MINE
        else -> TAG_SEARCH
    }

    // ---------------- 迷你播放条 ----------------

    private fun setupMiniPlayer() {
        val mini = binding.miniPlayer
        mini.miniRoot.setOnClickListener {
            if (PlayerHolder.current.value != null) {
                startActivity(Intent(this, PlayerActivity::class.java))
            }
        }
        mini.miniToggle.setOnClickListener { PlayerHolder.toggle() }
        mini.miniNext.setOnClickListener { PlayerHolder.next() }
    }

    private fun observePlayer() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlayerHolder.current.collect { song ->
                        val mini = binding.miniPlayer
                        if (song == null) {
                            mini.miniRoot.visibility = View.GONE
                        } else {
                            mini.miniRoot.visibility = View.VISIBLE
                            mini.miniTitle.text = song.displayTitle
                            mini.miniArtist.text = song.displayAuthor
                            if (song.pic.isNotBlank()) {
                                mini.miniCover.setPadding(0, 0, 0, 0)
                                mini.miniCover.load(song.pic) {
                                    crossfade(180)
                                    placeholder(R.drawable.bg_cover)
                                    error(R.drawable.bg_cover)
                                }
                            } else {
                                val pad = (10 * resources.displayMetrics.density).toInt()
                                mini.miniCover.setPadding(pad, pad, pad, pad)
                                mini.miniCover.setImageResource(R.drawable.ic_music)
                            }
                        }
                    }
                }
                launch {
                    PlayerHolder.isPlaying.collect { playing ->
                        binding.miniPlayer.miniToggle.setImageResource(
                            if (playing) R.drawable.ic_pause else R.drawable.ic_play
                        )
                    }
                }
                launch {
                    PlayerHolder.position.collect { pos ->
                        val total = PlayerHolder.duration.value
                        val scale = if (total > 0) (pos * 1000 / total).toInt() else 0
                        binding.miniPlayer.miniProgress.progress = scale.coerceIn(0, 1000)
                    }
                }
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // ---------------- 崩溃自检 ----------------

    /**
     * 上次如果崩过，直接把堆栈展示出来，并提供「复制」。
     * 手机上不需要连电脑、不需要会 adb，截图或粘贴就能反馈问题。
     *
     * @return 是否弹了窗口（一次只弹一个，调用方据此决定要不要继续弹别的）
     */
    private fun showLastCrashIfAny(): Boolean {
        val crash = CrashHandler.lastCrash(this) ?: return false
        CrashHandler.clear(this)
        showTextDialog(getString(R.string.crash_title), crash)
        return true
    }

    /** 上次连续崩溃触发了自愈清理，告诉用户数据被重置过 */
    private fun showHealNoteIfAny(): Boolean {
        val note = (application as? com.yinjue.music.App)?.healNote ?: return false
        // 只提示一次
        (application as? com.yinjue.music.App)?.clearHealNote()
        showTextDialog(
            getString(R.string.heal_title),
            getString(R.string.heal_body, note)
        )
        return true
    }

    /** 等宽字体的可选中文本弹窗，崩溃堆栈和启动耗时共用 */
    private fun showTextDialog(title: String, body: String) {
        if (isFinishing || isDestroyed) return

        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val tv = TextView(this).apply {
            text = body
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this).apply {
            addView(tv)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (340 * density).toInt()
            )
        }

        runCatching {
            MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(R.string.crash_copy) { _, _ ->
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("info", body))
                    Toast.makeText(this, R.string.crash_copied, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.crash_close, null)
                .show()
        }
    }

    companion object {
        const val TAB_SEARCH = 0
        const val TAB_RECOMMEND = 1
        const val TAB_PODCAST = 2
        const val TAB_DOWNLOAD = 3
        const val TAB_LIBRARY = 4
        const val TAB_MINE = 5
        const val EXTRA_OPEN_TAB = "open_tab"

        private const val KEY_TAB = "cur_tab"

        /** 冷启动超过这个时间就弹提示，正常情况到不了 */
        private const val SLOW_START_MS = 3500L

        private const val TAG_SEARCH = "f_search"
        private const val TAG_RECOMMEND = "f_recommend"
        private const val TAG_PODCAST = "f_podcast"
        private const val TAG_DOWNLOAD = "f_download"
        private const val TAG_LIBRARY = "f_library"
        private const val TAG_MINE = "f_mine"

        private val ALL_TAGS = listOf(
            TAG_SEARCH, TAG_RECOMMEND, TAG_PODCAST, TAG_DOWNLOAD, TAG_LIBRARY, TAG_MINE
        )

        /** 页签图标与标题，下标即 position，与 TAB_* 常量一一对应 */
        private val TAB_ICONS = intArrayOf(
            R.drawable.ic_search, R.drawable.ic_recommend, R.drawable.ic_podcast,
            R.drawable.ic_download, R.drawable.ic_folder, R.drawable.ic_mine
        )
        private val TAB_LABELS = intArrayOf(
            R.string.tab_search, R.string.tab_recommend, R.string.tab_podcast,
            R.string.tab_download, R.string.tab_library, R.string.tab_mine
        )
    }
}
