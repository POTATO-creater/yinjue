package com.yinjue.music.ui

import android.Manifest
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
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
import coil.Coil
import coil.load
import coil.request.ImageRequest
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.yinjue.music.BuildConfig
import com.yinjue.music.R
import com.yinjue.music.data.model.Song
import com.yinjue.music.databinding.ActivityMainBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.discover.DiscoverFragment
import com.yinjue.music.ui.library.MusicHubFragment
import com.yinjue.music.ui.mine.MineFragment
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.podcast.PodcastFragment
import com.yinjue.music.util.ColorArt
import com.yinjue.music.util.CrashHandler
import com.yinjue.music.util.MainThreadWatchdog
import com.yinjue.music.util.StartupTimer
import com.yinjue.music.util.StartupTrace
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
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

    /** 主界面氛围层（v1.0.27）：当前风格 + 封面取色缓存 + 过渡/呼吸动画 */
    private var ambientStyle = ThemeStore.STYLE_CLASSIC
    private var ambientPic = ""
    private var ambientBase = 0
    private var ambientAnim: ValueAnimator? = null
    private var ambientBreath: ValueAnimator? = null

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // 冷启动窗口背景按用户保存的配色来，避免明亮/蓝/绿/红主题下第一帧闪暗色。
        // 这里只 setTheme，不做任何耗时操作（见地图指引第 10 节）。
        runCatching { setTheme(ThemeStore.launchStyle(newBase)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate 之前：清单里给 MainActivity 挂的是启动主题，
        // 这里切回用户所选配色的正常主题，否则整个界面都停在启动页样式。
        setTheme(ThemeStore.themeStyle(this))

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
        setupAmbient()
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
     * 底部 4 个页签用 TabLayout 动态添加。
     * position 与 TAB_* 常量一一对应，省去 id 映射。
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
        TAB_PODCAST -> PodcastFragment()
        TAB_LIBRARY -> MusicHubFragment()
        TAB_MINE -> MineFragment()
        else -> DiscoverFragment()
    }

    private fun tagOf(tab: Int): String = when (tab) {
        TAB_PODCAST -> TAG_PODCAST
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

    // ---------------- 主界面氛围层（v1.0.27） ----------------

    /**
     * 按当前风格铺设 v_main_ambient：
     * - 黑胶夜听：顶部一层暗红光晕，轻微呼吸；
     * - 沉浸动态：先铺主题光晕，随后跟随当前歌曲封面取色渐变过渡；
     * - 清透日间 / 经典配色：隐藏，保持干净的纯色底。
     */
    private fun setupAmbient() {
        runCatching {
            ambientStyle = ThemeStore.styleOf(this)
            binding.vMainAmbient.visibility = View.VISIBLE
            when (ambientStyle) {
                ThemeStore.STYLE_VINYL -> {
                    val glow = ThemeColors.resolve(this, R.attr.yinGlow)
                    binding.vMainAmbient.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(ColorArt.withAlpha(glow, 0x8C), Color.TRANSPARENT)
                    )
                }
                ThemeStore.STYLE_IMMERSIVE -> {
                    ambientBase = ThemeColors.resolve(this, R.attr.yinGlow)
                    applyAmbientColor(ambientBase)
                }
                else -> binding.vMainAmbient.visibility = View.GONE
            }
        }
    }

    /** 只在播放中才让氛围层呼吸：暂停时停在最亮，省电也避免无意义刷新 */
    private fun updateAmbientBreath(playing: Boolean) {
        runCatching {
            if (ambientStyle != ThemeStore.STYLE_VINYL && ambientStyle != ThemeStore.STYLE_IMMERSIVE) return
            if (playing) {
                val min = if (ambientStyle == ThemeStore.STYLE_VINYL) 0.55f else 0.78f
                startAmbientBreath(min)
            } else {
                ambientBreath?.cancel()
                ambientBreath = null
                binding.vMainAmbient.alpha = 1f
            }
        }
    }

    /** 缓慢明暗呼吸，让光晕/渐变有「流动」感 */
    private fun startAmbientBreath(minAlpha: Float) {
        runCatching {
            ambientBreath?.cancel()
            binding.vMainAmbient.alpha = 1f
            ambientBreath = ValueAnimator.ofFloat(1f, minAlpha, 1f).apply {
                duration = 5200L
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    private fun applyAmbientColor(base: Int) {
        val bg = ThemeColors.resolve(this, R.attr.yinBg)
        binding.vMainAmbient.background = ColorArt.ambient(base, bg, 0.42f, 0.86f)
    }

    /** 沉浸动态：跟着当前歌曲封面取色，700ms 平滑过渡到新颜色 */
    private fun updateAmbientFor(song: Song?) {
        if (ambientStyle != ThemeStore.STYLE_IMMERSIVE) return
        val pic = song?.pic.orEmpty()
        if (pic.isBlank() || pic == ambientPic) return
        ambientPic = pic
        lifecycleScope.launch {
            runCatching {
                val request = ImageRequest.Builder(this@MainActivity)
                    .data(pic)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val drawable = Coil.imageLoader(this@MainActivity).execute(request).drawable
                val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return@runCatching
                if (isFinishing || isDestroyed) return@runCatching
                val color = ColorArt.averageColor(bitmap) ?: return@runCatching
                animateAmbientTo(color)
            }
        }
    }

    private fun animateAmbientTo(target: Int) {
        if (ambientStyle != ThemeStore.STYLE_IMMERSIVE) return
        val from = ambientBase
        if (from == target) return
        ambientAnim?.cancel()
        ambientAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700L
            addUpdateListener { anim ->
                ambientBase = ColorArt.blend(from, target, anim.animatedValue as Float)
                applyAmbientColor(ambientBase)
            }
            start()
        }
    }

    override fun onDestroy() {
        runCatching {
            ambientAnim?.cancel()
            ambientBreath?.cancel()
        }
        super.onDestroy()
    }

    private fun observePlayer() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlayerHolder.current.collect { song ->
                        updateAmbientFor(song)
                        val mini = binding.miniPlayer
                        if (song == null) {
                            mini.miniRoot.visibility = View.GONE
                        } else {
                            mini.miniRoot.visibility = View.VISIBLE
                            mini.miniTitle.text = song.displayTitle
                            mini.miniArtist.text = song.displayAuthor
                            if (song.pic.isNotBlank()) {
                                mini.miniCover.imageTintList = null
                                mini.miniCover.setPadding(0, 0, 0, 0)
                                mini.miniCover.load(song.pic) {
                                    crossfade(180)
                                    placeholder(R.drawable.bg_cover)
                                    error(R.drawable.bg_cover)
                                }
                            } else {
                                val pad = (10 * resources.displayMetrics.density).toInt()
                                mini.miniCover.setPadding(pad, pad, pad, pad)
                                mini.miniCover.imageTintList =
                                    ThemeColors.stateList(this@MainActivity, R.attr.yinTextDim)
                                mini.miniCover.setImageResource(R.drawable.ic_music)
                            }
                        }
                    }
                }
                launch {
                    PlayerHolder.isPlaying.collect { playing ->
                        updateAmbientBreath(playing)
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
            setTextColor(ThemeColors.textSecondary(context))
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
        // 4 个 Tab：发现(推荐+搜索) / 播客 / 音乐库(下载+本地) / 我的
        const val TAB_SEARCH = 0
        const val TAB_PODCAST = 1
        const val TAB_LIBRARY = 2
        const val TAB_MINE = 3
        const val EXTRA_OPEN_TAB = "open_tab"

        private const val KEY_TAB = "cur_tab"

        /** 冷启动超过这个时间就弹提示，正常情况到不了 */
        private const val SLOW_START_MS = 3500L

        private const val TAG_SEARCH = "f_search"
        private const val TAG_PODCAST = "f_podcast"
        private const val TAG_LIBRARY = "f_library"
        private const val TAG_MINE = "f_mine"

        private val ALL_TAGS = listOf(TAG_SEARCH, TAG_PODCAST, TAG_LIBRARY, TAG_MINE)

        /** 页签图标与标题，下标即 position，与 TAB_* 常量一一对应 */
        private val TAB_ICONS = intArrayOf(
            R.drawable.ic_search, R.drawable.ic_podcast,
            R.drawable.ic_folder, R.drawable.ic_mine
        )
        private val TAB_LABELS = intArrayOf(
            R.string.tab_search, R.string.tab_podcast,
            R.string.tab_music_hub, R.string.tab_mine
        )
    }
}
