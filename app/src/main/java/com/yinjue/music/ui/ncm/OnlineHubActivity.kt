package com.yinjue.music.ui.ncm

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.yinjue.music.R
import com.yinjue.music.data.remote.NcmUserApi
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.databinding.ActivityOnlineHubBinding
import com.yinjue.music.databinding.ItemOnlineEntryBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.auth.LoginEntryDialog
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.ThemeStore
import kotlinx.coroutines.launch

/**
 * 网易云在线功能入口页：集中放置需要自建 API 的在线能力，
 * 避免在「我的」页无限堆行。第二、三步的新功能都在此追加入口。
 */
class OnlineHubActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnlineHubBinding
    private val adapter = EntryAdapter { onEntryClick(it) }

    private data class Entry(
        val id: String,
        val titleRes: Int,
        val subRes: Int,
        val iconRes: Int,
        val needLogin: Boolean = false
    )

    private val entries = listOf(
        Entry("daily", R.string.online_daily, R.string.online_daily_sub, R.drawable.ic_recommend),
        Entry("fm", R.string.online_fm, R.string.online_fm_sub, R.drawable.ic_play),
        Entry("liked", R.string.online_liked, R.string.online_liked_sub, R.drawable.ic_heart, true),
        Entry("user_playlists", R.string.online_user_playlists, R.string.online_user_playlists_sub, R.drawable.ic_playlist, true),
        Entry("rank", R.string.online_rank, R.string.online_rank_sub, R.drawable.ic_sort),
        Entry("similar", R.string.online_similar, R.string.online_similar_sub, R.drawable.ic_music),
        Entry("recent", R.string.online_recent, R.string.online_recent_sub, R.drawable.ic_storage, true),
        Entry("user_record", R.string.online_user_record, R.string.online_user_record_sub, R.drawable.ic_update, true),
        Entry("highquality", R.string.online_highquality, R.string.online_highquality_sub, R.drawable.ic_folder),
        Entry("new_albums", R.string.online_new_albums, R.string.online_new_albums_sub, R.drawable.ic_download)
    )

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        runCatching { setTheme(ThemeStore.themeStyle(newBase)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeStore.themeStyle(this))
        super.onCreate(savedInstanceState)
        binding = ActivityOnlineHubBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.rvEntries.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        binding.rvEntries.adapter = adapter
        adapter.submit(entries)
        binding.btnBack.setOnClickListener { finish() }
        refreshAccount()
        binding.tvAccount.setOnClickListener {
            if (AuthCookieStore.isLoggedIn(this)) {
                Toast.makeText(this, getString(R.string.auth_logged_in, AuthCookieStore.nickname(this)), Toast.LENGTH_SHORT).show()
            } else {
                LoginEntryDialog.show(this, this) { refreshAccount() }
            }
        }
    }

    private fun refreshAccount() {
        binding.tvAccount.text = if (AuthCookieStore.isLoggedIn(this)) {
            AuthCookieStore.nickname(this).ifBlank { getString(R.string.auth_logged_in) }
        } else {
            getString(R.string.auth_login)
        }
    }

    private fun onEntryClick(entry: Entry) {
        if (entry.needLogin && !AuthCookieStore.isLoggedIn(this)) {
            Toast.makeText(this, R.string.online_need_login, Toast.LENGTH_SHORT).show()
            LoginEntryDialog.show(this, this) { refreshAccount() }
            return
        }
        when (entry.id) {
            "fm" -> startPersonalFm()
            "daily" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_DAILY, getString(R.string.online_daily))
            "liked" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_LIKED, getString(R.string.online_liked))
            "user_playlists" -> NcmBrowserActivity.open(
                this, NcmBrowseRepository.KIND_USER_PLAYLISTS, getString(R.string.online_user_playlists)
            )
            "rank" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_RANK, getString(R.string.online_rank))
            "similar" -> {
                val id = com.yinjue.music.player.PlayerHolder.current.value?.id.orEmpty()
                if (id.isBlank()) {
                    Toast.makeText(this, R.string.online_play_first, Toast.LENGTH_SHORT).show()
                } else {
                    NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_SIMILAR, getString(R.string.online_similar), id = id)
                }
            }
            "recent" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_RECENT, getString(R.string.online_recent))
            "user_record" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_USER_RECORD, getString(R.string.online_user_record))
            "highquality" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_HIGHQUALITY, getString(R.string.online_highquality))
            "new_albums" -> NcmBrowserActivity.open(this, NcmBrowseRepository.KIND_NEW_ALBUMS, getString(R.string.online_new_albums))
        }
    }

    /** 私人 FM：一次取若干首组成队列，连续播放 */
    private fun startPersonalFm() {
        binding.tvHint.text = getString(R.string.online_fm_loading)
        lifecycleScope.launch {
            val queue = ArrayList<com.yinjue.music.data.model.Song>()
            repeat(5) {
                runCatching { NcmUserApi.personalFm(this@OnlineHubActivity) }
                    .getOrDefault(emptyList())
                    .let { queue.addAll(it) }
            }
            binding.tvHint.text = getString(R.string.online_hub_tip)
            val unique = queue.distinctBy { it.id }
            if (unique.isEmpty()) {
                Toast.makeText(this@OnlineHubActivity, R.string.online_load_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            PlayerHolder.playQueue(unique, 0)
            startActivity(Intent(this@OnlineHubActivity, PlayerActivity::class.java))
        }
    }

    private class EntryAdapter(
        private val onClick: (Entry) -> Unit
    ) : RecyclerView.Adapter<EntryAdapter.VH>() {

        private var items: List<Entry> = emptyList()

        fun submit(list: List<Entry>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemOnlineEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        override fun getItemCount(): Int = items.size

        inner class VH(private val b: ItemOnlineEntryBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(e: Entry) {
                b.ivIcon.setImageResource(e.iconRes)
                b.tvTitle.setText(e.titleRes)
                b.tvSub.setText(e.subRes)
                b.root.setOnClickListener { onClick(e) }
            }
        }
    }
}
