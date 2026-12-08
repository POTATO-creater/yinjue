package com.yinjue.music.ui.player

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.local.SongStore
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.ActivityPlayerBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.util.Format
import com.yinjue.music.util.LyricLine
import com.yinjue.music.util.LyricParser
import kotlinx.coroutines.launch

/** 播放页：封面 + 歌词 + 进度 + 控制 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private val lyricAdapter = LyricAdapter()

    private var lyricLines: List<LyricLine> = emptyList()
    private var boundSong: Song? = null
    private var suppressSeek = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.rvLyric.layoutManager = LinearLayoutManager(this)
        binding.rvLyric.adapter = lyricAdapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnToggle.setOnClickListener { PlayerHolder.toggle() }
        binding.btnPrev.setOnClickListener { PlayerHolder.previous() }
        binding.btnNext.setOnClickListener { PlayerHolder.next() }
        binding.btnFavorite.setOnClickListener { toggleFavorite() }

        setupSeekBar()
        observe()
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

    private fun bindSong(song: Song?) {
        boundSong = song
        if (song == null) {
            binding.tvTitle.text = getString(R.string.unknown_song)
            binding.tvArtist.text = getString(R.string.unknown_artist)
            return
        }

        binding.tvTitle.text = song.displayTitle
        binding.tvArtist.text = song.displayAuthor
        updateFavoriteIcon(song)

        if (song.pic.isNotBlank()) {
            binding.ivCover.setPadding(0, 0, 0, 0)
            binding.ivCover.load(song.pic) {
                crossfade(200)
                placeholder(R.drawable.bg_cover)
                error(R.drawable.bg_cover)
            }
        } else {
            val pad = (28 * resources.displayMetrics.density).toInt()
            binding.ivCover.setPadding(pad, pad, pad, pad)
            binding.ivCover.setImageResource(R.drawable.ic_music)
            binding.ivCover.imageTintList = ColorStateList.valueOf(0xFF6B625B.toInt())
        }

        loadLyric(song)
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
        if (index >= 0) {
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
        binding.btnFavorite.imageTintList = ColorStateList.valueOf(
            if (fav) 0xFFD8493C.toInt() else 0xFF9C928A.toInt()
        )
    }
}
