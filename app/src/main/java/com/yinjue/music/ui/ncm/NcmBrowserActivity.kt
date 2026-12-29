package com.yinjue.music.ui.ncm

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.remote.NcmPlaylistApi
import com.yinjue.music.data.remote.NcmRankApi
import com.yinjue.music.data.remote.NcmTrackApi
import com.yinjue.music.data.remote.NcmUserApi
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.databinding.ActivityNcmBrowserBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.auth.LoginEntryDialog
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.ThemeStore
import kotlinx.coroutines.launch

/**
 * 通用内容浏览器：热搜、全类型搜索、专辑、歌手、歌单、榜单、相似歌曲等共用此页。
 * 点击歌曲直接播放，点击其它内容按 kind 继续深入浏览。
 */
class NcmBrowserActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNcmBrowserBinding
    private lateinit var adapter: NcmHitAdapter

    private var kind: String = NcmBrowseRepository.KIND_HOT
    private var query: String = ""
    private var itemId: String = ""
    private var searchType: Int = 1
    private var hits: List<NcmHit> = emptyList()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        runCatching { setTheme(ThemeStore.themeStyle(newBase)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeStore.themeStyle(this))
        super.onCreate(savedInstanceState)
        binding = ActivityNcmBrowserBinding.inflate(layoutInflater)
        setContentView(binding.root)

        kind = intent.getStringExtra(EXTRA_KIND) ?: NcmBrowseRepository.KIND_HOT
        query = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        itemId = intent.getStringExtra(EXTRA_ID).orEmpty()
        searchType = intent.getIntExtra(EXTRA_TYPE, 1)
        binding.tvTitle.text = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank {
            getString(R.string.ncm_browser_title)
        }

        adapter = NcmHitAdapter { onHitClick(it) }
        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        load()
        loadIntro()
    }

    /** 歌手 / 专辑页展示一段简介，其它列表隐藏 */
    private fun loadIntro() {
        if (itemId.isBlank() || (kind != NcmBrowseRepository.KIND_ARTIST && kind != NcmBrowseRepository.KIND_ALBUM)) {
            return
        }
        lifecycleScope.launch {
            val intro = runCatching {
                if (kind == NcmBrowseRepository.KIND_ARTIST) {
                    NcmRankApi.artistIntro(this@NcmBrowserActivity, itemId)
                } else {
                    NcmRankApi.albumIntro(this@NcmBrowserActivity, itemId)
                }
            }.getOrDefault("" to "")
            val text = intro.second.trim()
            if (text.isNotBlank()) {
                binding.tvIntro.text = text
                binding.tvIntro.visibility = View.VISIBLE
            }
        }
    }

    private fun load() {
        binding.pbLoading.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE
        lifecycleScope.launch {
            val list = runCatching {
                NcmBrowseRepository.browse(this@NcmBrowserActivity, kind, query, itemId, searchType)
            }.getOrDefault(emptyList())
            hits = list
            adapter.submit(list)
            binding.pbLoading.visibility = View.GONE
            binding.tvCount.text = getString(R.string.ncm_count, list.size)
            binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun onHitClick(hit: NcmHit) {
        when (hit.kind) {
            "song" -> playSong(hit.id)
            "hot_keyword" -> open(
                this, NcmBrowseRepository.KIND_SEARCH_TYPE,
                title = hit.title, query = hit.title, type = 1
            )
            "album" -> open(this, NcmBrowseRepository.KIND_ALBUM, title = hit.title, id = hit.id)
            "artist" -> open(this, NcmBrowseRepository.KIND_ARTIST, title = hit.title, id = hit.id)
            "playlist" -> showPlaylistMenu(hit)
            "rank_tracks" -> open(this, NcmBrowseRepository.KIND_RANK_TRACKS, title = hit.title, id = hit.id)
            "highquality_cat" -> open(this, NcmBrowseRepository.KIND_HIGHQUALITY_LIST, title = hit.title, id = hit.title)
            else -> open(this, hit.kind, title = hit.title, id = hit.id)
        }
    }

    /** 歌单点按菜单：设为我的歌单 / 收藏到网易云 / 仅查看曲目 */
    private fun showPlaylistMenu(hit: NcmHit) {
        val items = arrayOf(
            getString(R.string.online_set_my_playlist),
            getString(R.string.online_subscribe_playlist),
            getString(R.string.online_view_tracks)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(hit.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> adoptMyPlaylist(hit)
                    1 -> subscribePlaylist(hit)
                    else -> open(this, NcmBrowseRepository.KIND_PLAYLIST, title = hit.title, id = hit.id)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun adoptMyPlaylist(hit: NcmHit) {
        lifecycleScope.launch {
            val tracks = runCatching { NcmPlaylistApi.tracks(this@NcmBrowserActivity, hit.id) }
                .getOrDefault(emptyList())
            if (tracks.isEmpty()) {
                Toast.makeText(this@NcmBrowserActivity, R.string.playlist_network_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            MusicRepository.saveMyPlaylist(
                MyPlaylist(
                    id = hit.id,
                    name = hit.title,
                    trackCount = tracks.size,
                    coverUrl = hit.pic,
                    songs = tracks
                )
            )
            Toast.makeText(
                this@NcmBrowserActivity,
                getString(R.string.playlist_saved, hit.title, tracks.size),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun subscribePlaylist(hit: NcmHit) {
        if (!AuthCookieStore.isLoggedIn(this)) {
            Toast.makeText(this, R.string.online_need_login, Toast.LENGTH_SHORT).show()
            LoginEntryDialog.show(this, this)
            return
        }
        lifecycleScope.launch {
            val ok = runCatching { NcmUserApi.subscribePlaylist(this@NcmBrowserActivity, hit.id, true) }
                .getOrDefault(false)
            Toast.makeText(
                this@NcmBrowserActivity,
                if (ok) R.string.online_subscribed else R.string.online_subscribe_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun playSong(id: String) {
        lifecycleScope.launch {
            val song = runCatching { NcmTrackApi.song(this@NcmBrowserActivity, id) }.getOrNull()
            if (song == null) {
                Toast.makeText(this@NcmBrowserActivity, R.string.ncm_play_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            PlayerHolder.playQueue(listOf(song), 0)
            startActivity(Intent(this@NcmBrowserActivity, PlayerActivity::class.java))
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_TITLE = "title"
        const val EXTRA_QUERY = "query"
        const val EXTRA_ID = "id"
        const val EXTRA_TYPE = "type"

        fun open(
            context: Context,
            kind: String,
            title: String = "",
            query: String = "",
            id: String = "",
            type: Int = 1
        ) {
            context.startActivity(Intent(context, NcmBrowserActivity::class.java).apply {
                putExtra(EXTRA_KIND, kind)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_QUERY, query)
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TYPE, type)
            })
        }
    }
}
