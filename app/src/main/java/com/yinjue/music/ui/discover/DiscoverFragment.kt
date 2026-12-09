package com.yinjue.music.ui.discover

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.yinjue.music.ui.search.SongAdapter
import kotlinx.coroutines.launch

/**
 * 推荐音乐 / 播客电台共用的页面。
 *
 * 用 [newInstance] 传入 mode 区分：两种页面布局、交互完全一样，只是数据源不同，
 * 合在一个 Fragment 里避免复制两份代码，也方便统一维护播放/下载行为。
 */
class DiscoverFragment : Fragment() {

    private var _binding: FragmentDiscoverBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DiscoverViewModel by viewModels()
    private lateinit var adapter: SongAdapter

    private val mode: Int by lazy {
        arguments?.getInt(ARG_MODE, MODE_RECOMMEND) ?: MODE_RECOMMEND
    }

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

        val isPodcast = mode == MODE_PODCAST
        binding.tvTitle.text = getString(
            if (isPodcast) R.string.discover_podcast else R.string.discover_recommend
        )
        binding.tvSubtitle.text = getString(
            if (isPodcast) R.string.discover_podcast_tip else R.string.discover_recommend_tip
        )

        adapter = SongAdapter(
            onPlay = { song -> playSong(song) },
            onDownload = { song -> downloadSong(song) }
        )
        binding.rvDiscover.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDiscover.adapter = adapter

        binding.btnRefresh.setOnClickListener { viewModel.load(mode) }

        observeState()

        // 已经加载过就别重复请求（切 Tab 用 show/hide，视图会重建）
        if (!viewModel.state.value.loaded) viewModel.load(mode)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    binding.pbDiscover.visibility = if (state.loading) View.VISIBLE else View.GONE
                    adapter.submitList(state.songs)

                    val showEmpty = !state.loading && state.loaded && state.songs.isEmpty()
                    binding.emptyContainer.visibility = if (showEmpty) View.VISIBLE else View.GONE
                    binding.rvDiscover.visibility = if (state.songs.isEmpty()) View.INVISIBLE else View.VISIBLE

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

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvDiscover.adapter = null
        _binding = null
    }

    companion object {
        const val MODE_RECOMMEND = 0
        const val MODE_PODCAST = 1
        private const val ARG_MODE = "mode"

        fun newInstance(mode: Int): DiscoverFragment = DiscoverFragment().apply {
            arguments = Bundle().apply { putInt(ARG_MODE, mode) }
        }
    }
}
