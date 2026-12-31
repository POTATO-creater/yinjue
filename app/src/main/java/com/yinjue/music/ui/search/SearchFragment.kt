package com.yinjue.music.ui.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.yinjue.music.R
import com.yinjue.music.databinding.FragmentSearchBinding
import com.yinjue.music.data.model.Song
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.StyleKit
import kotlinx.coroutines.launch

/** 搜索页：选平台、输关键词、出结果 */
class SearchFragment : Fragment() {

    private var _binding: FragmentSearchBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SearchViewModel by viewModels()
    private lateinit var adapter: SongAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        StyleKit.applyHero(binding.tvLogo)

        adapter = SongAdapter(
            onPlay = { song -> playSong(song) },
            onDownload = { song -> downloadSong(song) }
        )
        binding.rvSearch.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSearch.adapter = adapter

        binding.btnSearch.setOnClickListener { doSearch() }
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }

        setupServerChips()
        observeState()
    }

    private fun setupServerChips() {
        binding.chipNetease.isSelected = true
        binding.chipNetease.setOnClickListener { selectServer("netease") }
        binding.chipKugou.setOnClickListener { selectServer("kugou") }
    }

    private fun selectServer(server: String) {
        if (viewModel.server == server) return
        viewModel.setServer(server)
        binding.chipNetease.isSelected = server == "netease"
        binding.chipKugou.isSelected = server == "kugou"

        // 已经搜过就按新平台重搜一次
        val kw = binding.etSearch.text?.toString().orEmpty()
        if (kw.isNotBlank()) doSearch()
    }

    private fun doSearch() {
        val kw = binding.etSearch.text?.toString().orEmpty()
        if (kw.isBlank()) {
            Toast.makeText(requireContext(), R.string.search_empty, Toast.LENGTH_SHORT).show()
            return
        }
        hideKeyboard()
        binding.etSearch.clearFocus()
        viewModel.search(kw)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    binding.pbSearch.visibility = if (state.loading) View.VISIBLE else View.GONE

                    adapter.submitList(state.songs)

                    val showEmpty = !state.loading && (state.songs.isEmpty())
                    binding.emptyContainer.visibility = if (showEmpty) View.VISIBLE else View.GONE
                    binding.rvSearch.visibility = if (state.songs.isEmpty()) View.INVISIBLE else View.VISIBLE

                    if (showEmpty) {
                        binding.tvEmpty.text = getString(
                            when {
                                state.failed -> R.string.search_failed
                                state.searched -> R.string.search_no_result
                                else -> R.string.search_empty
                            }
                        )
                    }
                }
            }
        }
    }

    private fun playSong(song: Song) {
        val list = viewModel.state.value.songs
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
        binding.rvSearch.adapter = null
        _binding = null
    }
}
