package com.yinjue.music.ui.podcast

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
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.model.PodcastCategory
import com.yinjue.music.data.model.PodcastRadio
import com.yinjue.music.data.model.Song
import com.yinjue.music.databinding.FragmentPodcastBinding
import com.yinjue.music.databinding.ItemPodcastCategoryBinding
import com.yinjue.music.databinding.ItemPodcastRadioBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.ui.search.SongAdapter
import com.yinjue.music.util.StyleKit
import kotlinx.coroutines.launch

/**
 * 播客全量浏览：分类 → 电台 → 节目三级。
 *
 * 复用 SongAdapter 展示节目，点节目直接用 mainSong.id 接回 nxvav 播放/下载链路
 * （这条链路 v1.0.10 已验证可用）。三级视图共用一个容器，靠 ViewModel 的 level 切换显隐。
 */
class PodcastFragment : Fragment() {

    private var _binding: FragmentPodcastBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PodcastViewModel by viewModels()

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var radioAdapter: RadioAdapter
    private lateinit var programAdapter: SongAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPodcastBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        StyleKit.applyHero(binding.tvTitle)

        categoryAdapter = CategoryAdapter { viewModel.openCategory(it) }
        radioAdapter = RadioAdapter { viewModel.openRadio(it) }
        programAdapter = SongAdapter(
            onPlay = { playSong(it) },
            onDownload = { downloadSong(it) }
        )

        binding.rvCategories.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.rvCategories.adapter = categoryAdapter
        binding.rvRadios.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRadios.adapter = radioAdapter
        binding.rvPrograms.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPrograms.adapter = programAdapter

        binding.btnBack.setOnClickListener { viewModel.back() }

        observeState()
        viewModel.loadCategoriesIfNeeded()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state -> render(state) }
            }
        }
    }

    private fun render(state: PodcastUiState) {
        val ctx = context ?: return
        binding.pbPodcast.visibility = if (state.loading) View.VISIBLE else View.GONE

        // 标题随层级变化
        binding.tvTitle.text = when (state.level) {
            PodcastViewModel.LEVEL_CATEGORY -> getString(R.string.podcast_categories_title)
            PodcastViewModel.LEVEL_RADIO -> state.selectedCategory?.name
                ?: getString(R.string.podcast_radios_title)
            else -> state.selectedRadio?.displayName
                ?: getString(R.string.podcast_programs_title)
        }
        binding.tvSubtitle.text = when (state.level) {
            PodcastViewModel.LEVEL_CATEGORY -> getString(R.string.podcast_tip)
            else -> ""
        }
        binding.btnBack.visibility = if (state.level == PodcastViewModel.LEVEL_CATEGORY) {
            View.GONE
        } else {
            View.VISIBLE
        }

        // 三级视图互斥显示
        binding.rvCategories.visibility =
            if (state.level == PodcastViewModel.LEVEL_CATEGORY) View.VISIBLE else View.GONE
        binding.rvRadios.visibility =
            if (state.level == PodcastViewModel.LEVEL_RADIO) View.VISIBLE else View.GONE
        binding.rvPrograms.visibility =
            if (state.level == PodcastViewModel.LEVEL_PROGRAM) View.VISIBLE else View.GONE

        when (state.level) {
            PodcastViewModel.LEVEL_CATEGORY -> {
                categoryAdapter.submitList(state.categories)
                binding.emptyContainer.visibility =
                    if (!state.loading && state.categoriesLoaded && state.categories.isEmpty()) {
                        View.VISIBLE
                    } else View.GONE
            }
            PodcastViewModel.LEVEL_RADIO -> {
                radioAdapter.submitList(state.radios)
                binding.emptyContainer.visibility =
                    if (!state.loading && state.radios.isEmpty()) View.VISIBLE else View.GONE
            }
            else -> {
                programAdapter.submitList(state.programs)
                binding.emptyContainer.visibility =
                    if (!state.loading && state.programs.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun playSong(song: Song) {
        val list = viewModel.state.value.programs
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
        binding.rvCategories.adapter = null
        binding.rvRadios.adapter = null
        binding.rvPrograms.adapter = null
        _binding = null
    }

    // ---------------- 适配器 ----------------

    private inner class CategoryAdapter(
        private val onClick: (PodcastCategory) -> Unit
    ) : androidx.recyclerview.widget.ListAdapter<
        PodcastCategory, CategoryAdapter.VH
        >(DIFF_CAT) {

        inner class VH(val b: ItemPodcastCategoryBinding) :
            androidx.recyclerview.widget.RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemPodcastCategoryBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = getItem(position)
            holder.b.tvCatName.text = item.name
            if (item.pic.isNotBlank()) {
                holder.b.ivCatPic.load(item.pic)
            }
            holder.b.root.setOnClickListener { onClick(item) }
        }
    }

    private inner class RadioAdapter(
        private val onClick: (PodcastRadio) -> Unit
    ) : androidx.recyclerview.widget.ListAdapter<PodcastRadio, RadioAdapter.VH>(DIFF_RADIO) {

        inner class VH(val b: ItemPodcastRadioBinding) :
            androidx.recyclerview.widget.RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemPodcastRadioBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = getItem(position)
            holder.b.tvRadioName.text = item.displayName
            holder.b.tvRadioDesc.text = item.desc.ifBlank { getString(R.string.tab_podcast) }
            holder.b.tvRadioCount.text = item.programCountText
            if (item.pic.isNotBlank()) {
                holder.b.ivRadioPic.load(item.pic)
            }
            holder.b.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private val DIFF_CAT = object :
            androidx.recyclerview.widget.DiffUtil.ItemCallback<PodcastCategory>() {
            override fun areItemsTheSame(a: PodcastCategory, b: PodcastCategory) = a.id == b.id
            override fun areContentsTheSame(a: PodcastCategory, b: PodcastCategory) = a == b
        }
        private val DIFF_RADIO = object :
            androidx.recyclerview.widget.DiffUtil.ItemCallback<PodcastRadio>() {
            override fun areItemsTheSame(a: PodcastRadio, b: PodcastRadio) = a.id == b.id
            override fun areContentsTheSame(a: PodcastRadio, b: PodcastRadio) = a == b
        }
    }
}
