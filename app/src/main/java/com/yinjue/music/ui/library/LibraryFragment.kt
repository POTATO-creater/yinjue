package com.yinjue.music.ui.library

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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.LocalTrack
import com.yinjue.music.data.local.StorageStat
import com.yinjue.music.databinding.FragmentLibraryBinding
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.Format
import com.yinjue.music.util.StyleKit
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File

/** 本地音乐库：已下载的音频与歌词 */
class LibraryFragment : Fragment() {

    private var _binding: FragmentLibraryBinding? = null
    private val binding get() = _binding!!

    private val viewModel: LibraryViewModel by viewModels()
    private lateinit var adapter: LibraryAdapter

    private var currentTab = TAB_SONGS
    private var selectionMode = false
    private val selected = LinkedHashSet<String>()

    private var allTracks: List<LocalTrack> = emptyList()

    /** 存储用量来自 ViewModel（后台扫一次目录），界面不再自己 listFiles */
    private var stat: StorageStat = StorageStat(0, 0, 0, 0, 0, 0)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLibraryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        StyleKit.applyHero(binding.tvTitle)

        adapter = LibraryAdapter(
            onPlay = { track, index -> playFrom(index) },
            onLongPress = { track -> enterSelection(track) },
            onToggleSelect = { track -> toggleSelect(track) },
            onDelete = { track -> confirmDeleteSingle(track) }
        )
        binding.rvLibrary.layoutManager = LinearLayoutManager(requireContext())
        binding.rvLibrary.adapter = adapter

        binding.tabSongs.setOnClickListener { selectTab(TAB_SONGS) }
        binding.tabLyrics.setOnClickListener { selectTab(TAB_LYRICS) }
        binding.btnSort.setOnClickListener { viewModel.refresh() }
        binding.btnCancelSelect.setOnClickListener { exitSelection() }
        binding.btnDelete.setOnClickListener { confirmDeleteSelected() }

        selectTab(TAB_SONGS)
        observe()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 曲目和用量一起收，避免两次渲染
                viewModel.tracks.combine(viewModel.stat) { t, s -> t to s }
                    .collect { (tracks, s) ->
                        allTracks = tracks
                        stat = s
                        // 清掉已经不存在的选中项
                        selected.retainAll(tracks.map { it.id }.toSet())
                        render()
                    }
            }
        }
    }

    private fun render() {
        val ctx = context ?: return

        val visible = when (currentTab) {
            TAB_LYRICS -> allTracks.filter { it.hasLrc }
            else -> allTracks
        }

        adapter.submitList(
            visible.map { LibRow(it, selected.contains(it.id), selectionMode) }
        )

        binding.tvEmpty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE

        // 存储用量：全部来自 ViewModel 那次后台扫描，渲染时不再碰磁盘
        val musicBytes = stat.musicBytes
        val lrcBytes = stat.lrcBytes

        val wMusic = (musicBytes.coerceAtLeast(1)).toFloat()
        val wLyric = (lrcBytes.coerceAtLeast(1)).toFloat()
        (binding.barMusic.layoutParams as? android.widget.LinearLayout.LayoutParams)?.weight = wMusic
        (binding.barLyric.layoutParams as? android.widget.LinearLayout.LayoutParams)?.weight = wLyric
        binding.barMusic.requestLayout()

        binding.tvUsageTotal.text = ctx.getString(
            R.string.storage_usage,
            Format.size(stat.usedBytes),
            Format.size(stat.totalBytes)
        )
        binding.tvLegend.text =
            "${ctx.getString(R.string.legend_music, Format.size(musicBytes))} · " +
                ctx.getString(R.string.legend_lyric, Format.size(lrcBytes))

        // 多选栏
        binding.bulkBar.visibility = if (selectionMode) View.VISIBLE else View.GONE
        binding.tvSelected.text = ctx.getString(R.string.library_selected, selected.size)
    }

    private fun selectTab(tab: Int) {
        currentTab = tab
        val songs = tab == TAB_SONGS
        binding.tvTabSongs.isSelected = songs
        binding.tvTabLyrics.isSelected = !songs
        binding.ulSongs.visibility = if (songs) View.VISIBLE else View.INVISIBLE
        binding.ulLyrics.visibility = if (songs) View.INVISIBLE else View.VISIBLE
        render()
    }

    // ---------------- 多选 ----------------

    private fun enterSelection(track: LocalTrack) {
        selectionMode = true
        selected.add(track.id)
        render()
    }

    private fun toggleSelect(track: LocalTrack) {
        if (!selectionMode) {
            enterSelection(track)
            return
        }
        if (!selected.remove(track.id)) selected.add(track.id)
        if (selected.isEmpty()) selectionMode = false
        render()
    }

    private fun exitSelection() {
        selectionMode = false
        selected.clear()
        render()
    }

    // ---------------- 删除 ----------------

    private fun confirmDeleteSingle(track: LocalTrack) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage("${track.title}？")
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                FileStore.delete(track)
                viewModel.refresh()
                toast(getString(R.string.deleted_toast, 1))
            }
            .show()
    }

    private fun confirmDeleteSelected() {
        if (selected.isEmpty()) return
        val count = selected.size
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage(getString(R.string.delete_confirm, count))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                allTracks.filter { selected.contains(it.id) }.forEach { FileStore.delete(it) }
                toast(getString(R.string.deleted_toast, count))
                exitSelection()
                viewModel.refresh()
            }
            .show()
    }

    // ---------------- 播放 ----------------

    private fun playFrom(index: Int) {
        val visible = when (currentTab) {
            TAB_LYRICS -> allTracks.filter { it.hasLrc }
            else -> allTracks
        }
        if (visible.isEmpty()) return
        val songs = visible.map { it.toSong() }
        PlayerHolder.playQueue(songs, index.coerceIn(0, songs.lastIndex))
        startActivity(Intent(requireContext(), PlayerActivity::class.java))
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvLibrary.adapter = null
        _binding = null
    }

    companion object {
        private const val TAB_SONGS = 0
        private const val TAB_LYRICS = 1
    }
}
