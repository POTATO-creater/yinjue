package com.yinjue.music.ui.discover

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.yinjue.music.R
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.NcmClient
import com.yinjue.music.data.remote.NcmSearchApi
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.databinding.FragmentDiscoverBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.ncm.NcmBrowserActivity
import com.yinjue.music.ui.ncm.NcmHitAdapter
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.search.SearchUiState
import com.yinjue.music.ui.search.SearchViewModel
import com.yinjue.music.ui.search.SongAdapter
import com.yinjue.music.util.SearchHistoryStore
import com.yinjue.music.util.StyleKit
import com.yinjue.music.util.ThemeColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    private lateinit var panelAdapter: NcmHitAdapter

    /** true = 正在看搜索结果；false = 推荐列表 */
    private var searching = false

    /** 当前搜索类型：1 歌曲 / 10 专辑 / 100 歌手 / 1000 歌单 / 1009 播客 */
    private var searchType = 1
    private var panelJob: Job? = null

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
        StyleKit.applyHero(binding.tvTitle)

        adapter = SongAdapter(
            onPlay = { song -> playSong(song) },
            onDownload = { song -> downloadSong(song) }
        )
        binding.rvDiscover.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDiscover.adapter = adapter

        panelAdapter = NcmHitAdapter { hit -> closePanel(); doSearch(hit.title) }
        binding.rvPanel.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPanel.adapter = panelAdapter

        setupTypeChips()
        setupPanelListeners()
        binding.tvClearHistory.setOnClickListener {
            SearchHistoryStore.clear(requireContext())
            loadPanel("")
        }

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

    /** 搜索类型切换条：歌曲留在当前页，其余类型进通用浏览器 */
    private fun setupTypeChips() {
        val ctx = requireContext()
        val types = listOf(
            1 to R.string.ncm_type_song,
            10 to R.string.ncm_type_album,
            100 to R.string.ncm_type_artist,
            1000 to R.string.ncm_type_playlist,
            1009 to R.string.ncm_type_podcast
        )
        val density = resources.displayMetrics.density
        types.forEach { (type, labelRes) ->
            val tv = TextView(ctx).apply {
                text = getString(labelRes)
                textSize = 12f
                setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                setOnClickListener { selectType(type) }
            }
            binding.typeChips.addView(tv)
        }
        selectType(searchType)
    }

    private fun selectType(type: Int) {
        searchType = type
        val ctx = requireContext()
        for (i in 0 until binding.typeChips.childCount) {
            val v = binding.typeChips.getChildAt(i) as? TextView ?: continue
            val active = v.text == getString(typeLabel(type))
            v.setBackgroundResource(if (active) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            v.setTextColor(if (active) Color.WHITE else ThemeColors.textSecondary(ctx))
        }
        if (searching) {
            val kw = binding.etSearch.text?.toString().orEmpty()
            if (kw.isNotBlank()) performSearch(kw)
        }
    }

    private fun typeLabel(type: Int): Int = when (type) {
        10 -> R.string.ncm_type_album
        100 -> R.string.ncm_type_artist
        1000 -> R.string.ncm_type_playlist
        1009 -> R.string.ncm_type_podcast
        else -> R.string.ncm_type_song
    }

    private fun setupPanelListeners() {
        binding.etSearch.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) openPanel() else closePanel()
        }
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val kw = s?.toString().orEmpty()
                panelJob?.cancel()
                if (binding.rvPanel.visibility != View.VISIBLE) return
                panelJob = viewLifecycleOwner.lifecycleScope.launch {
                    delay(300)
                    if (!isAdded) return@launch
                    loadPanel(kw)
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun openPanel() {
        if (!NcmClient.isBackup(requireContext())) return
        binding.rvPanel.visibility = View.VISIBLE
        binding.emptyContainer.visibility = View.GONE
        loadPanel(binding.etSearch.text?.toString().orEmpty())
    }

    private fun closePanel() {
        panelJob?.cancel()
        binding.rvPanel.visibility = View.GONE
        binding.tvClearHistory.visibility = View.GONE
        if (searching) renderSearch(searchVm.state.value)
        else renderRecommend(recommendVm.state.value)
    }

    private fun loadPanel(keyword: String) {
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val history = if (keyword.isBlank()) SearchHistoryStore.all(ctx) else emptyList()
            val words = if (keyword.isBlank()) {
                history.map { NcmHit(it, it, getString(R.string.ncm_history_tip)) } +
                    NcmSearchApi.hotSearch(ctx).filter { it !in history }
                        .map { NcmHit(it, it, getString(R.string.ncm_hot_tip)) }
            } else {
                NcmSearchApi.suggest(ctx, keyword).map { NcmHit(it, it, getString(R.string.ncm_suggest_tip)) }
            }
            if (!isAdded || binding.rvPanel.visibility != View.VISIBLE) return@launch
            binding.tvClearHistory.visibility = if (history.isNotEmpty() && keyword.isBlank()) View.VISIBLE else View.GONE
            panelAdapter.submit(words)
        }
    }

    private fun doSearch() {
        doSearch(binding.etSearch.text?.toString().orEmpty())
    }

    private fun doSearch(raw: String) {
        val kw = raw.trim()
        if (kw.isBlank()) {
            Toast.makeText(requireContext(), R.string.search_empty, Toast.LENGTH_SHORT).show()
            return
        }
        binding.etSearch.setText(kw)
        SearchHistoryStore.add(requireContext(), kw)
        hideKeyboard()
        binding.etSearch.clearFocus()
        closePanel()
        performSearch(kw)
    }

    private fun performSearch(kw: String) {
        if (searchType != 1 && NcmClient.isBackup(requireContext())) {
            NcmBrowserActivity.open(
                requireContext(), NcmBrowseRepository.KIND_SEARCH_TYPE,
                title = getString(typeLabel(searchType)), query = kw, type = searchType
            )
            return
        }
        searching = true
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
        binding.rvPanel.visibility = View.GONE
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
