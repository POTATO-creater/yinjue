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
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.ActivityPlayerBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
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
 * - 唱片层：唱针 + 旋转黑胶 + 圆形封面，背景随封面主色渐变；
 * - 歌词层：全屏大字高亮歌词。
 * 点封面/背景进歌词，点歌词（或右上角按钮）回唱片。
 *
 * 封面 bug 修复要点：布局里曾给 iv_cover 加了 app:tint，
 * 导致 Coil 加载的网络封面被整体染成纯灰褐色，看起来像「加载不出来」。
 * 现在有封面分支显式清空 imageTintList，只有无封面占位图标才染色。
 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private val lyricAdapter = LyricAdapter { showCover() }

    private var lyricLines: List<LyricLine> = emptyList()
    private var boundSong: Song? = null
    private var suppressSeek = false
    private var isLyricView = false

    private val spinAnimator by lazy {
        ObjectAnimator.ofFloat(binding.vinyl, View.ROTATION, 0f, 360f).apply {
            duration = 24000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeStore.themeStyle(this))
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.rvLyric.layoutManager = LinearLayoutManager(this)
        binding.rvLyric.adapter = lyricAdapter
        binding.rvLyric.setOnClickListener { showCover() }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnToggle.setOnClickListener { PlayerHolder.toggle() }
        binding.btnPrev.setOnClickListener { PlayerHolder.previous() }
        binding.btnNext.setOnClickListener { PlayerHolder.next() }
        binding.btnFavorite.setOnClickListener { toggleFavorite() }
        binding.btnDownload.setOnClickListener {
            boundSong?.let { song ->
                val added = DownloadEngine.enqueue(song)
                Toast.makeText(
                    this,
                    if (added) R.string.added_to_queue else R.string.already_downloaded,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        binding.btnToggleView.setOnClickListener {
            if (isLyricView) showCover() else showLyric()
        }
        binding.coverLayer.setOnClickListener { showLyric() }
        binding.lyricLayer.setOnClickListener { showCover() }

        setupVinylSize()
        setupTonearmPivot()
        setupCircleCover()
        setupSeekBar()
        observe()
    }

    /** 按可用空间把黑胶设为正方形，封面取唱片直径的 62% */
    private fun setupVinylSize() {
        binding.stage.doOnLayout {
            val d = resources.displayMetrics.density
            val size = min(
                binding.stage.width - (48 * d).toInt(),
                binding.stage.height - (84 * d).toInt()
            ).coerceAtLeast((180 * d).toInt())

            binding.vinyl.layoutParams = binding.vinyl.layoutParams.apply {
                width = size
                height = size
            }
            binding.ivCover.layoutParams = binding.ivCover.layoutParams.apply {
                width = (size * 0.62f).toInt()
                height = (size * 0.62f).toInt()
            }
        }
    }

    /** 唱针绕顶部支点旋转，而不是绕自身中心 */
    private fun setupTonearmPivot() {
        binding.ivTonearm.doOnLayout {
            binding.ivTonearm.pivotX = it.width * 0.67f
            binding.ivTonearm.pivotY = it.height * 0.09f
            updateTonearm(PlayerHolder.isPlaying.value)
        }
    }

    /** 圆形裁切封面（API 21+，无需额外图片变换库） */
    private fun setupCircleCover() {
        binding.ivCover.clipToOutline = true
        binding.ivCover.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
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
                        if (song?.key != boundSong?.key) bindSong(song)
                    }
                }
                launch {
                    PlayerHolder.isPlaying.collect { playing ->
                        binding.ivToggle.setImageResource(
                            if (playing) R.drawable.ic_pause else R.drawable.ic_play
                        )
                        updateTonearm(playing)
                        if (playing && !isLyricView) {
                            if (!spinAnimator.isStarted) spinAnimator.start() else spinAnimator.resume()
                        } else {
                            spinAnimator.pause()
                        }
                    }
                }
                launch {
                    PlayerHolder.duration.collect { duration ->
                        binding.tvDuration.text = Format.duration(duration)
                        binding.sbProgress.max = 1000
                    }
                }
                launch {
                    PlayerHolder.position.collect { position ->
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

    private fun updateTonearm(playing: Boolean) {
        binding.ivTonearm.animate()
            .rotation(if (playing) -12f else -40f)
            .setDuration(320L)
            .start()
    }

    // ---------------- 唱片 / 歌词切换 ----------------

    private fun showLyric() {
        if (isLyricView) return
        isLyricView = true
        binding.coverLayer.visibility = View.GONE
        binding.lyricLayer.visibility = View.VISIBLE
        binding.songInfoBar.visibility = View.GONE
        binding.btnToggleView.setImageResource(R.drawable.ic_music)
        spinAnimator.pause()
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
        if (PlayerHolder.isPlaying.value) {
            if (!spinAnimator.isStarted) spinAnimator.start() else spinAnimator.resume()
        }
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
    }

    /** 封面加载：显式清除 tint，并从图片取主色做背景渐变 */
    private fun loadCover(song: Song) {
        binding.ivCover.imageTintList = null
        val pic = song.pic
        if (pic.isBlank()) {
            showCoverPlaceholder()
            return
        }

        lifecycleScope.launch {
            val request = ImageRequest.Builder(this@PlayerActivity)
                .data(pic)
                .size(512)
                .build()
            val drawable = runCatching { Coil.imageLoader(this@PlayerActivity).execute(request).drawable }
                .getOrNull()
            // 加载期间可能已经切歌，回来要校验
            if (boundSong?.key != song.key) return@launch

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

    /**
     * 从封面采样偏饱和的像素求平均色，再和主题底色混合成柔和渐变。
     * 这样背景有封面的氛围，又不会盖过白色/深色文字；主题切换时兜底色也跟着换。
     */
    private fun applyAmbient(bitmap: Bitmap) {
        val small = runCatching {
            Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        }.getOrNull() ?: return
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val c = small.getPixel(x, y)
                val rr = Color.red(c)
                val gg = Color.green(c)
                val bb = Color.blue(c)
                if (maxOf(rr, gg, bb) - minOf(rr, gg, bb) > 18 && maxOf(rr, gg, bb) > 40) {
                    r += rr
                    g += gg
                    b += bb
                    count++
                }
            }
        }
        val base = if (count > 0) Color.rgb(r / count, g / count, b / count) else ThemeColors.accent(this)
        val bg = ThemeColors.bg(this)
        binding.vAmbient.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                ColorUtils.blendARGB(base, bg, 0.62f),
                ColorUtils.blendARGB(base, bg, 0.90f)
            )
        )
    }

    private fun loadLyric(song: Song) {
        lyricLines = emptyList()
        lyricAdapter.submit(emptyList())
        binding.tvNoLyric.visibility = View.GONE

        lifecycleScope.launch {
            val text = runCatching { MusicRepository.lyricText(song) }.getOrNull()
            // 加载期间可能已经切歌，回来要校验
            if (boundSong?.key != song.key) return@launch

            val parsed = LyricParser.parse(text)
            lyricLines = parsed
            lyricAdapter.submit(parsed)
            binding.tvNoLyric.visibility = if (parsed.isEmpty()) View.VISIBLE else View.GONE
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
    }

    private fun updateFavoriteIcon(song: Song) {
        val fav = SongStore.isFavorite(song)
        binding.btnFavorite.imageTintList = ThemeColors.stateList(
            this,
            if (fav) R.attr.yinAccent else R.attr.yinTextSecondary
        )
    }

    override fun onDestroy() {
        runCatching { spinAnimator.cancel() }
        super.onDestroy()
    }
}
