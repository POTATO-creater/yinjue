package com.yinjue.music.ui.playlist

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.NcmCommentApi
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.ActivityPlaylistBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.comment.CommentActivity
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.search.SongAdapter
import com.yinjue.music.util.ThemeStore
import kotlinx.coroutines.launch

/**
 * 「我的歌单」详情页。
 *
 * 歌单曲目来自网易云，但播放/下载直接复用现有链路：
 * Song → AuthSigner 签名 → nxvav 播放/下载，与搜索页、发现页完全一致。
 */
class PlaylistActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlaylistBinding
    private val vm: PlaylistViewModel by lazy {
        ViewModelProvider(this)[PlaylistViewModel::class.java]
    }
    private lateinit var adapter: SongAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeStore.themeStyle(this))
        super.onCreate(savedInstanceState)
        binding = ActivityPlaylistBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = SongAdapter(
            onPlay = { song -> playSong(song) },
            onDownload = { song -> downloadSong(song) }
        )
        binding.rvPlaylist.layoutManager = LinearLayoutManager(this)
        binding.rvPlaylist.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnRefresh.setOnClickListener { vm.refresh() }
        binding.btnComment.setOnClickListener {
            vm.state.value.playlist?.let { p ->
                CommentActivity.open(this, NcmCommentApi.Target.PLAYLIST, p.id, getString(R.string.comment_title))
            }
        }
        binding.btnChange.setOnClickListener {
            PlaylistPicker.show(this, this) { vm.adopt(it) }
        }
        binding.btnClear.setOnClickListener { confirmClear() }

        observeState()
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.collect { render(it) }
                }
                launch {
                    vm.refreshResult.collect { ok ->
                        val msg = if (ok) {
                            getString(
                                R.string.playlist_refreshed,
                                vm.state.value.playlist?.songs?.size ?: 0
                            )
                        } else {
                            getString(R.string.playlist_refresh_failed)
                        }
                        Toast.makeText(this@PlaylistActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun render(state: PlaylistUiState) {
        val playlist = state.playlist
        binding.pbPlaylist.visibility = if (state.loading) View.VISIBLE else View.GONE
        binding.btnRefresh.isEnabled = !state.loading

        if (playlist == null) {
            binding.tvName.text = getString(R.string.mine_playlist_title)
            binding.tvCount.text = ""
            binding.ivCover.setImageDrawable(null)
            adapter.submitList(emptyList())
            showEmpty(true)
            return
        }

        binding.tvTitle.text = playlist.displayName
        binding.tvName.text = playlist.displayName
        binding.tvCount.text = getString(R.string.playlist_subtitle, playlist.songs.size)
        if (playlist.coverUrl.isNotBlank()) {
            binding.ivCover.load(playlist.coverUrl) {
                crossfade(150)
                placeholder(R.drawable.bg_cover)
                error(R.drawable.bg_cover)
            }
        } else {
            binding.ivCover.setImageDrawable(null)
        }

        adapter.submitList(playlist.songs)
        showEmpty(playlist.songs.isEmpty())
    }

    private fun showEmpty(show: Boolean) {
        binding.emptyContainer.visibility = if (show) View.VISIBLE else View.GONE
        binding.rvPlaylist.visibility = if (show) View.INVISIBLE else View.VISIBLE
    }

    private fun playSong(song: Song) {
        val list = vm.state.value.playlist?.songs.orEmpty()
        val index = list.indexOfFirst { it.key == song.key }.coerceAtLeast(0)
        PlayerHolder.playQueue(list, index)
        startActivity(Intent(this, PlayerActivity::class.java))
    }

    private fun downloadSong(song: Song) {
        val added = DownloadEngine.enqueue(song)
        Toast.makeText(
            this,
            if (added) R.string.added_to_queue else R.string.already_downloaded,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.playlist_clear)
            .setMessage(R.string.playlist_clear_confirm)
            .setPositiveButton(R.string.playlist_clear) { _, _ ->
                MusicRepository.clearMyPlaylist()
                Toast.makeText(this, R.string.playlist_cleared, Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    override fun onDestroy() {
        binding.rvPlaylist.adapter = null
        super.onDestroy()
    }
}
