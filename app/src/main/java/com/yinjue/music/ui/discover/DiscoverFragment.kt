package com.yinjue.music.ui.discover

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.yinjue.music.R
import com.yinjue.music.data.model.Song
import com.yinjue.music.databinding.FragmentDiscoverBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.search.SearchUiState
import com.yinjue.music.ui.search.SearchViewModel
import com.yinjue.music.ui.search.SongAdapter
import kotlinx.coroutines.launch

/**
 * 发现页 = 推荐 + 搜索合并（原「发现」与「推荐」两个 Tab 合一）。
 *
 * 打开就是推荐列表（每日推荐 + 新歌），顶部搜索框输入后在同一列表显示搜索结果，
 * 点清除回到推荐。两个 ViewModel 各管各的状态，界面只负责切换显示哪个列表。
 */
class DiscoverFragment : Fragment() {

    private var _binding: FragmentDiscoverBinding? = null
    private val binding get() = _binding!!

    private val recommendVm: DiscoverViewModel by viewModels()
    private val searchVm: SearchViewModel by viewModels()
    private lateinit var adapter: SongAdapter

    /** true = 正在看搜索结果；false = 推荐列表 */
    private var searching = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDiscoverBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = SongAdapter(
            onPlay = { song -> playSong(song) },
            onDownload = { song -> downloadSong(song) }
        )
        binding.rvDiscover.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDiscover.adapter = adapter

        binding.btnRefresh.setOnClickListener {
            if (searching) doSearch() else recommendVm.load(MODE_RECOMMEND)
        }
        binding.btnSearch.setOnClickListener { doSearch() }
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
        binding.btnClearSearch.setOnClickListener { clearSearch() }

        observeState()

        if (!recommendVm.state.value.loaded) recommendVm.load(MODE_RECOMMEND)
    }

    private fun doSearch() {
        val kw = binding.etSearch.text?.toString().orEmpty()
        if (kw.isBlank()) {
            Toast.makeText(requireContext(), R.string.search_empty, Toast.LENGTH_SHORT).show()
            return
        }
        searching = true
        hideKeyboard()
        binding.etSearch.clearFocus()
        binding.btnClearSearch.visibility = View.VISIBLE
        binding.tvTitle.text = getString(R.string.tab_search)
        binding.btnRefresh.contentDescription = getString(R.string.action_resume_all)
        searchVm.search(kw)
    }

    private fun clearSearch() {
        searching = false
        binding.etSearch.setText("")
        binding.btnClearSearch.visibility = View.GONE
        binding.tvTitle.text = getString(R.string.discover_recommend)
        binding.tvSubtitle.text = getString(R.string.discover_recommend_tip)
        binding.btnRefresh.contentDescription = getString(R.string.discover_refresh)
        renderRecommend(recommendVm.state.value)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    recommendVm.state.collect { state ->
                        if (!searching) renderRecommend(state)
                    }
                }
                launch {
                    searchVm.state.collect { state ->
                        if (searching) renderSearch(state)
                    }
                }
            }
        }
    }

    private fun renderRecommend(state: DiscoverUiState) {
        binding.pbDiscover.visibility = if (state.loading) View.VISIBLE else View.GONE
        adapter.submitList(state.songs)
        binding.tvSubtitle.text = getString(R.string.discover_recommend_tip)
        val showEmpty = !state.loading && state.loaded && state.songs.isEmpty()
        showEmpty(showEmpty, R.string.discover_empty)
    }

    private fun renderSearch(state: SearchUiState) {
        binding.pbDiscover.visibility = if (state.loading) View.VISIBLE else View.GONE
        adapter.submitList(state.songs)
        binding.tvSubtitle.text = getString(R.string.hint_search)
        val showEmpty = !state.loading && state.songs.isEmpty()
        val msg = when {
            state.failed -> R.string.search_failed
            state.searched -> R.string.search_no_result
            else -> R.string.search_empty
        }
        showEmpty(showEmpty, msg)
    }

    private fun showEmpty(show: Boolean, msgRes: Int) {
        binding.emptyContainer.visibility = if (show) View.VISIBLE else View.GONE
        binding.rvDiscover.visibility = if (show) View.INVISIBLE else View.VISIBLE
        if (show) binding.tvEmpty.text = getString(msgRes)
    }

    private fun currentList(): List<Song> =
        if (searching) searchVm.state.value.songs else recommendVm.state.value.songs

    private fun playSong(song: Song) {
        val list = currentList()
        val index = list.indexOfFirst { it.key == song.key }.coerceAtLeast(0)
        PlayerHolder.playQueue(list, index)
        startActivity(Intent(requireContext(), PlayerActivity::class.java))
    }

    private fun downloadSong(song: Song) {
        val added = DownloadEngine.enqueue(song)
        Toast.makeText(
            requireContext(),
            if (added) R.string.added_to_queue else R.string.already_downloaded,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun hideKeyboard() {
        val imm = requireContext()
            .getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvDiscover.adapter = null
        _binding = null
    }

    companion object {
        // 保留常量供 DiscoverViewModel.load(mode) 使用；本页固定推荐模式
        const val MODE_RECOMMEND = 0
        const val MODE_PODCAST = 1
    }
}
