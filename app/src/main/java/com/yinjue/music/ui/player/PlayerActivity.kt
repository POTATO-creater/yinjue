package com.yinjue.music.ui.player

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil.Coil
import coil.request.ImageRequest
import com.yinjue.music.R
import com.yinjue.music.data.local.SongStore
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.BackupMusicParser
import com.yinjue.music.data.remote.NcmClient
import com.yinjue.music.data.remote.NcmCommentApi
import com.yinjue.music.data.remote.NcmLyricApi
import com.yinjue.music.data.remote.NcmTrackApi
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.ActivityPlayerBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.comment.CommentActivity
import com.yinjue.music.util.ColorArt
import com.yinjue.music.util.CrashHandler
import com.yinjue.music.util.Format
import com.yinjue.music.util.LyricLine
import com.yinjue.music.util.LyricParser
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * 播放页（v1.0.15 重做）。
 *
 * 两层主视觉共享一套进度/控制：
 * - 唱片层：唱针压在旋转黑胶 + 圆形封面之上，背景随封面主色渐变；
 * - 歌词层：全屏大字高亮歌词。
 * 点封面/背景进歌词；歌词页点某一句歌词跳到该句的时间（不切页），
 * 点空白处（或右上角按钮）回唱片。
 *
 * 封面 bug 修复要点：布局里曾给 iv_cover 加了 app:tint，
 * 导致 Coil 加载的网络封面被整体染成纯灰褐色，看起来像「加载不出来」。
 * 现在有封面分支显式清空 imageTintList，只有无封面占位图标才染色。
 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private val lyricAdapter = LyricAdapter { line -> safe { seekToLyric(line) } }

    private var lyricLines: List<LyricLine> = emptyList()
    private var boundSong: Song? = null
    private var suppressSeek = false
    private var isLyricView = false

    /** 风格（v1.0.27）：黑胶夜听 / 清透日间 / 沉浸动态 / 经典 */
    private var displayStyle = ThemeStore.STYLE_CLASSIC
    private var ambientBase = 0
    private var ambientAnim: ValueAnimator? = null
    private var glowBreath: ValueAnimator? = null

    /**
     * 唱片旋转动画。
     *
     * 部分定制 ROM 上 ObjectAnimator 绑定 View.ROTATION 会抛异常，
     * 这里做成「拿到就用、拿不到就静默跳过」，旋转只是锦上添花，
     * 绝不能因为动画初始化失败把整个播放页带崩。
     */
    private val spinAnimator: ObjectAnimator? by lazy {
        runCatching {
            ObjectAnimator.ofFloat(binding.vinyl, View.ROTATION, 0f, 360f).apply {
                duration = 24000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
            }
        }.getOrNull()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashHandler.markStage("播放页: setTheme")
        runCatching { setTheme(ThemeStore.themeStyle(this)) }
        super.onCreate(savedInstanceState)
        CrashHandler.markStage("播放页: inflate")
        // 真机极端情况下（内存紧张 / 资源异常）inflate 可能失败：
        // 兜住并安全退出，绝不弹「应用已停止」。
        binding = runCatching { ActivityPlayerBinding.inflate(layoutInflater) }.getOrNull()
            ?: run {
                Toast.makeText(this, R.string.now_playing, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
        setContentView(binding.root)
        CrashHandler.markStage("播放页: 绑定控件")

        runCatching {
            binding.rvLyric.layoutManager = LinearLayoutManager(this)
            binding.rvLyric.adapter = lyricAdapter
            binding.rvLyric.setOnClickListener { showCover() }

            binding.btnBack.setOnClickListener { finish() }
            binding.btnToggle.setOnClickListener { safe { PlayerHolder.toggle() } }
            binding.btnPrev.setOnClickListener { safe { PlayerHolder.previous() } }
            binding.btnNext.setOnClickListener { safe { PlayerHolder.next() } }
            binding.btnFavorite.setOnClickListener { safe { toggleFavorite() } }
            binding.btnDownload.setOnClickListener {
                safe {
                    boundSong?.let { song ->
                        val added = DownloadEngine.enqueue(song)
                        Toast.makeText(
                            this,
                            if (added) R.string.added_to_queue else R.string.already_downloaded,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            binding.btnComment.setOnClickListener {
                safe {
                    boundSong?.let { song ->
                        if (song.id.isNotBlank()) {
                            CommentActivity.open(this, NcmCommentApi.Target.MUSIC, song.id, song.title)
                        }
                    }
                }
            }
            binding.btnChorus.setOnClickListener { safe { jumpChorus() } }
            binding.btnToggleView.setOnClickListener {
                safe { if (isLyricView) showCover() else showLyric() }
            }
            binding.coverLayer.setOnClickListener { safe { showLyric() } }
            binding.lyricLayer.setOnClickListener { safe { showCover() } }
        }

        CrashHandler.markStage("播放页: 尺寸与动画")
        safe { setupVinylSize() }
        safe { setupTonearmPivot() }
        safe { setupCircleCover() }
        safe { setupStyleDecor() }
        safe { setupSeekBar() }
        CrashHandler.markStage("播放页: 观察状态")
        safe { observe() }
        CrashHandler.markStage("播放页: 就绪")
    }

    /** 播放页内部所有非关键操作统一兜底：出错只记日志，不升级成「应用已停止」 */
    private inline fun safe(block: () -> Unit) {
        runCatching(block).onFailure { CrashHandler.markStage("播放页异常: ${it.javaClass.simpleName}") }
    }

    /** 按可用空间把黑胶设为正方形，封面取唱片直径的 62% */
    private fun setupVinylSize() {
        binding.stage.doOnLayout {
            safe {
                val d = resources.displayMetrics.density
                val size = min(
                    binding.stage.width - (48 * d).toInt(),
                    binding.stage.height - (84 * d).toInt()
                ).coerceAtLeast((180 * d).toInt())

                binding.vinyl.layoutParams = binding.vinyl.layoutParams.apply {
                    width = size
                    height = size
                }
                binding.vGlow.layoutParams = binding.vGlow.layoutParams.apply {
                    width = (size * 1.45f).toInt()
                    height = (size * 1.45f).toInt()
                }
                binding.ivCover.layoutParams = binding.ivCover.layoutParams.apply {
                    width = (size * 0.62f).toInt()
                    height = (size * 0.62f).toInt()
                }
            }
        }
    }

    /**
     * 按主题风格装饰播放页（v1.0.27）：
     * - 黑胶夜听：唱片后方暗红呼吸光晕；
     * - 沉浸动态：唱片后方光晕跟随封面取色，背景渐变更浓；
     * - 清透日间：不铺光晕、不用浓背景，保持纸白干净；
     * - 经典配色：不铺光晕，保留原有封面渐变。
     */
    private fun setupStyleDecor() {
        displayStyle = ThemeStore.styleOf(this)
        when (displayStyle) {
            ThemeStore.STYLE_VINYL, ThemeStore.STYLE_IMMERSIVE -> {
                binding.vGlow.visibility = View.VISIBLE
                setGlowColor(ThemeColors.resolve(this, R.attr.yinGlow))
            }
            else -> {
                binding.vGlow.visibility = View.GONE
                glowBreath?.cancel()
            }
        }
    }

    private fun setGlowColor(color: Int) {
        val radius = resources.displayMetrics.density * 150f
        ColorArt.applyRadialGlow(binding.vGlow, color, radius)
    }

    private fun startGlowBreath() {
        if (binding.vGlow.visibility != View.VISIBLE) return
        runCatching {
            glowBreath?.cancel()
            glowBreath = ValueAnimator.ofFloat(0.55f, 1f, 0.55f).apply {
                duration = 3400L
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    /** 唱针绕顶部支点旋转，而不是绕自身中心 */
    private fun setupTonearmPivot() {
        binding.ivTonearm.doOnLayout {
            safe {
                binding.ivTonearm.pivotX = it.width * 0.67f
                binding.ivTonearm.pivotY = it.height * 0.09f
                updateTonearm(PlayerHolder.isPlaying.value)
            }
        }
    }

    /**
     * 圆形裁切封面（API 21+，无需额外图片变换库）。
     *
     * 关键守卫：View 尚未完成布局时 width/height 可能为 0，
     * 部分机型上 Outline.setOval(0,0,0,0) 会抛 IllegalArgumentException，
     * 这正是「一进播放页就崩」的高发点。尺寸为 0 时直接 setEmpty()，
     * 等下一次布局再给出真正的圆形轮廓。
     */
    private fun setupCircleCover() {
        binding.ivCover.clipToOutline = true
        binding.ivCover.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val w = view.width
                val h = view.height
                if (w <= 0 || h <= 0) {
                    outline.setEmpty()
                    return
                }
                runCatching { outline.setOval(0, 0, w, h) }
                    .onFailure { outline.setEmpty() }
            }
        }
    }

    private fun setupSeekBar() {
        binding.sbProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val duration = PlayerHolder.duration.value
                if (duration > 0) {
                    binding.tvPosition.text = Format.duration(duration * progress / 1000)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                suppressSeek = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                val duration = PlayerHolder.duration.value
                if (duration > 0 && sb != null) {
                    PlayerHolder.seekTo(duration * sb.progress / 1000)
                }
                suppressSeek = false
            }
        })
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlayerHolder.current.collect { song ->
                        safe {
                            if (song?.key != boundSong?.key) bindSong(song)
                        }
                    }
                }
                launch {
                    PlayerHolder.isPlaying.collect { playing ->
                        safe {
                            binding.ivToggle.setImageResource(
                                if (playing) R.drawable.ic_pause else R.drawable.ic_play
                            )
                            updateTonearm(playing)
                            val anim = spinAnimator
                            if (playing && !isLyricView) {
                                if (anim != null) {
                                    if (!anim.isStarted) anim.start() else anim.resume()
                                }
                            } else {
                                anim?.pause()
                            }
                        }
                    }
                }
                launch {
                    PlayerHolder.duration.collect { duration ->
                        safe {
                            binding.tvDuration.text = Format.duration(duration)
                            binding.sbProgress.max = 1000
                        }
                    }
                }
                launch {
                    PlayerHolder.position.collect { position ->
                        safe {
                            val duration = PlayerHolder.duration.value
                            if (!suppressSeek) {
                                val p = if (duration > 0) {
                                    (position * 1000 / duration).toInt()
                                } else 0
                                binding.sbProgress.progress = p.coerceIn(0, 1000)
                                binding.tvPosition.text = Format.duration(position)
                            }
                            highlightLyric(position)
                        }
                    }
                }
            }
        }
    }

    private fun updateTonearm(playing: Boolean) {
        binding.ivTonearm.animate()
            .rotation(if (playing) -12f else -40f)
            .setDuration(320L)
            .start()
    }

    private fun startSpin() {
        val anim = spinAnimator ?: return
        runCatching {
            if (!anim.isStarted) anim.start() else anim.resume()
        }
        startGlowBreath()
    }

    private fun pauseSpin() {
        runCatching { spinAnimator?.pause() }
        runCatching {
            glowBreath?.cancel()
            if (binding.vGlow.visibility == View.VISIBLE) binding.vGlow.alpha = 0.8f
        }
    }

    // ---------------- 唱片 / 歌词切换 ----------------

    private fun showLyric() {
        if (isLyricView) return
        isLyricView = true
        binding.coverLayer.visibility = View.GONE
        binding.lyricLayer.visibility = View.VISIBLE
        binding.songInfoBar.visibility = View.GONE
        binding.btnToggleView.setImageResource(R.drawable.ic_music)
        pauseSpin()
        if (lyricLines.isNotEmpty()) {
            binding.rvLyric.scrollToPosition(
                LyricParser.indexAt(lyricLines, PlayerHolder.position.value).coerceAtLeast(0)
            )
        }
    }

    private fun showCover() {
        if (!isLyricView) return
        isLyricView = false
        binding.lyricLayer.visibility = View.GONE
        binding.coverLayer.visibility = View.VISIBLE
        binding.songInfoBar.visibility = View.VISIBLE
        binding.btnToggleView.setImageResource(R.drawable.ic_lyric)
        if (PlayerHolder.isPlaying.value) startSpin()
    }

    // ---------------- 歌曲绑定 ----------------

    private fun bindSong(song: Song?) {
        boundSong = song
        if (song == null) {
            binding.tvTitle.text = getString(R.string.unknown_song)
            binding.tvArtist.text = getString(R.string.unknown_artist)
            binding.tvSongTitle.text = getString(R.string.unknown_song)
            binding.tvSongArtist.text = getString(R.string.unknown_artist)
            showCoverPlaceholder()
            return
        }

        binding.tvTitle.text = song.displayTitle
        binding.tvArtist.text = song.displayAuthor
        binding.tvSongTitle.text = song.displayTitle
        binding.tvSongArtist.text = song.displayAuthor
        updateFavoriteIcon(song)
        loadCover(song)
        loadLyric(song)
    }

    private fun showCoverPlaceholder() {
        binding.ivCover.imageTintList = ThemeColors.stateList(this, R.attr.yinTextDim)
        binding.ivCover.setImageResource(R.drawable.ic_music)
        binding.vAmbient.background = null
        ambientBase = 0
        ambientAnim?.cancel()
        if (displayStyle == ThemeStore.STYLE_VINYL || displayStyle == ThemeStore.STYLE_IMMERSIVE) {
            setGlowColor(ThemeColors.resolve(this, R.attr.yinGlow))
        }
    }

    /** 封面加载：显式清除 tint，并从图片取主色做背景渐变 */
    private fun loadCover(song: Song) {
        safe {
            binding.ivCover.imageTintList = null
            val pic = song.pic
            if (pic.isBlank()) {
                showCoverPlaceholder()
                return
            }

            lifecycleScope.launch {
                safe {
                    val request = ImageRequest.Builder(this@PlayerActivity)
                        .data(pic)
                        .size(512)
                        .build()
                    val drawable = runCatching {
                        Coil.imageLoader(this@PlayerActivity).execute(request).drawable
                    }.getOrNull()
                    // 加载期间可能已经切歌或页面已销毁，回来要校验
                    if (boundSong?.key != song.key || isFinishing || isDestroyed) return@safe

                    if (drawable != null) {
                        binding.ivCover.setImageDrawable(drawable)
                        binding.ivCover.alpha = 0f
                        binding.ivCover.animate().alpha(1f).setDuration(200L).start()
                        (drawable as? BitmapDrawable)?.bitmap?.let { applyAmbient(it) }
                    } else {
                        showCoverPlaceholder()
                    }
                }
            }
        }
    }

    /**
     * 从封面采样偏饱和的像素求平均色，再按当前风格混成背景渐变/光晕（v1.0.27）：
     * - 黑胶夜听：背景渐变压暗，唱片背后固定暗红光晕；
     * - 清透日间：不铺渐变，保持纸白底；
     * - 沉浸动态：背景渐变更浓并平滑过渡，光晕跟随封面取色；
     * - 经典配色：与旧版一致的柔和渐变。
     */
    private fun applyAmbient(bitmap: Bitmap) {
        safe {
            val base = ColorArt.averageColor(bitmap) ?: ThemeColors.accent(this)
            when (displayStyle) {
                ThemeStore.STYLE_PAPER -> binding.vAmbient.background = null
                ThemeStore.STYLE_IMMERSIVE -> {
                    setGlowColor(base)
                    animateAmbient(base, 0.40f, 0.86f)
                }
                ThemeStore.STYLE_VINYL -> {
                    setGlowColor(ThemeColors.resolve(this, R.attr.yinGlow))
                    animateAmbient(base, 0.66f, 0.92f)
                }
                else -> binding.vAmbient.background =
                    ColorArt.ambient(base, ThemeColors.bg(this), 0.62f, 0.90f)
            }
        }
    }

    /** 背景渐变从上一首的主色平滑过渡到当前封面的主色 */
    private fun animateAmbient(target: Int, topMix: Float, bottomMix: Float) {
        val bg = ThemeColors.bg(this)
        val from = if (ambientBase == 0) target else ambientBase
        ambientAnim?.cancel()
        if (from == target) {
            ambientBase = target
            binding.vAmbient.background = ColorArt.ambient(target, bg, topMix, bottomMix)
            return
        }
        ambientAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 620L
            addUpdateListener { anim ->
                ambientBase = ColorArt.blend(from, target, anim.animatedValue as Float)
                binding.vAmbient.background = ColorArt.ambient(ambientBase, bg, topMix, bottomMix)
            }
            start()
        }
    }

    private fun loadLyric(song: Song) {
        safe {
            lyricLines = emptyList()
            lyricAdapter.submit(emptyList())
            binding.tvNoLyric.visibility = View.GONE

            lifecycleScope.launch {
                safe {
                    val original: String?
                    val translation: String?
                    if (NcmClient.isBackup(this@PlayerActivity) && BackupMusicParser.isLyricRef(song.lrc)) {
                        val bundle = NcmLyricApi.lyric(this@PlayerActivity, BackupMusicParser.idFromLyricRef(song.lrc))
                        original = bundle.original
                        translation = bundle.translation
                    } else {
                        original = runCatching { MusicRepository.lyricText(song) }.getOrNull()
                        translation = null
                    }
                    // 加载期间可能已经切歌或页面已销毁，回来要校验
                    if (boundSong?.key != song.key || isFinishing || isDestroyed) return@safe

                    val parsed = LyricParser.mergeTranslation(LyricParser.parse(original), translation)
                    lyricLines = parsed
                    lyricAdapter.submit(parsed)
                    binding.tvNoLyric.visibility = if (parsed.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    /** 副歌一键跳转：取 /song/chorus 的副歌起点并切到歌词页 */
    private fun jumpChorus() {
        val song = boundSong ?: return
        lifecycleScope.launch {
            val start = runCatching { NcmTrackApi.chorusStart(this@PlayerActivity, song.id) }.getOrNull()
            if (start == null || start <= 0) {
                Toast.makeText(this@PlayerActivity, R.string.chorus_none, Toast.LENGTH_SHORT).show()
                return@launch
            }
            showLyric()
            PlayerHolder.seekTo(start)
            val index = LyricParser.indexAt(lyricLines, start)
            if (index >= 0) {
                lyricAdapter.setCurrent(index)
                binding.rvLyric.smoothScrollToPosition(index)
            }
            Toast.makeText(this@PlayerActivity, R.string.chorus_jumped, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 点击某一句歌词：跳到该句的时间，并停留在歌词页。
     * 立即高亮目标行，不必等 500ms 的进度轮询跟上，点击反馈更干脆。
     */
    private fun seekToLyric(line: LyricLine) {
        val index = lyricLines.indexOf(line)
        PlayerHolder.seekTo(line.timeMs)
        if (index >= 0) {
            lyricAdapter.setCurrent(index)
            binding.rvLyric.smoothScrollToPosition(index)
        }
    }

    private fun highlightLyric(position: Long) {
        if (lyricLines.isEmpty()) return
        val index = LyricParser.indexAt(lyricLines, position)
        if (index == lyricAdapter.currentIndex()) return
        lyricAdapter.setCurrent(index)
        if (index >= 0 && isLyricView) {
            binding.rvLyric.smoothScrollToPosition(index)
        }
    }

    private fun toggleFavorite() {
        val song = boundSong ?: return
        val added = SongStore.toggleFavorite(song)
        updateFavoriteIcon(song)
        Toast.makeText(
            this,
            if (added) R.string.favorited else R.string.unfavorited,
            Toast.LENGTH_SHORT
        ).show()
        // 登录态下同步红心到网易云账号（失败不影响本地收藏）
        if (song.id.isNotBlank() && NcmClient.isBackup(this) && com.yinjue.music.util.AuthCookieStore.isLoggedIn(this)) {
            lifecycleScope.launch {
                runCatching { com.yinjue.music.data.remote.NcmUserApi.like(this@PlayerActivity, song.id, added) }
            }
        }
    }

    private fun updateFavoriteIcon(song: Song) {
        val fav = SongStore.isFavorite(song)
        binding.btnFavorite.imageTintList = ThemeColors.stateList(
            this,
            if (fav) R.attr.yinAccent else R.attr.yinTextSecondary
        )
    }

    override fun onDestroy() {
        pauseSpin()
        runCatching { spinAnimator?.cancel() }
        runCatching { ambientAnim?.cancel() }
        runCatching { glowBreath?.cancel() }
        super.onDestroy()
    }
}
