package com.yinjue.music.ui.ncm

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.yinjue.music.R
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.remote.NcmTrackApi
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.databinding.ActivityNcmBrowserBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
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
            "playlist" -> open(this, NcmBrowseRepository.KIND_PLAYLIST, title = hit.title, id = hit.id)
            else -> open(this, hit.kind, title = hit.title, id = hit.id)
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
