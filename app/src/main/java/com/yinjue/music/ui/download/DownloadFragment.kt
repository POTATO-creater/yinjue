package com.yinjue.music.ui.download

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.yinjue.music.R
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.StorageStat
import com.yinjue.music.data.model.DownloadState
import com.yinjue.music.data.model.DownloadTask
import com.yinjue.music.data.model.Song
import com.yinjue.music.databinding.FragmentDownloadBinding
import com.yinjue.music.download.DownloadEngine
import com.yinjue.music.player.PlayerHolder
import com.yinjue.music.ui.player.PlayerActivity
import com.yinjue.music.util.Format
import com.yinjue.music.util.StyleKit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 下载管理：下载中 / 已完成 / 失败 */
class DownloadFragment : Fragment() {

    private var _binding: FragmentDownloadBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: DownloadAdapter

    private var currentTab = TAB_ING
    private var lastTasks: List<DownloadTask> = emptyList()

    // 存储统计要扫目录，比较贵：1.5 秒节流 + 放 IO 线程
    private var storageAt = 0L
    private var statLoading = false
    private var stat = StorageStat(0, 0, 0, 0, 0, 0)
    private var lastDoneCount = -1

    /**
     * 刷新存储用量。
     *
     * 之前这里在渲染回调里直接调 FileStore 的三个方法（三次 listFiles + usableSpace），
     * 而且是在主线程 —— 每来一次下载进度更新都可能触发。现在改成：
     * 一次 stats() 拿到全部数字，跑在 IO 线程，结果回来只更新顶部那几行文字。
     */
    private fun refreshStorage(force: Boolean = false) {
        if (_binding == null) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - storageAt < 1500) return
        if (statLoading) return

        storageAt = now
        statLoading = true
        viewLifecycleOwner.lifecycleScope.launch {
            val s = withContext(Dispatchers.IO) { FileStore.stats() }
            stat = s
            statLoading = false
            if (_binding != null) renderStorage()
        }
    }

    private fun renderStorage() {
        val ctx = context ?: return
        val used = stat.usedBytes
        val total = stat.totalBytes

        binding.tvSummary.text = ctx.getString(R.string.storage_summary, stat.audioCount)
        binding.tvUsage.text = ctx.getString(
            R.string.storage_usage,
            Format.size(used),
            Format.size(total)
        )
        binding.pbStorage.progress = if (total > 0) {
            (used * 1000 / total).toInt().coerceIn(0, 1000)
        } else 0
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDownloadBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        StyleKit.applyHero(binding.tvTitle)

        adapter = DownloadAdapter(
            onAction = { task -> onTaskAction(task) },
            onClick = { task -> onTaskClick(task) }
        )
        binding.rvDownload.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDownload.adapter = adapter

        binding.tabIng.setOnClickListener { selectTab(TAB_ING) }
        binding.tabDone.setOnClickListener { selectTab(TAB_DONE) }
        binding.tabFailed.setOnClickListener { selectTab(TAB_FAILED) }
        binding.btnPauseAll.setOnClickListener { toggleAll() }

        selectTab(TAB_ING)
        observe()
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                DownloadEngine.tasks.collect { tasks ->
                    lastTasks = tasks
                    render(tasks)
                }
            }
        }
    }

    private fun render(tasks: List<DownloadTask>) {
        val ctx = context ?: return

        // 有任务刚完成就立刻刷一次存储统计
        val doneNow = tasks.count { it.state == DownloadState.DONE }
        if (doneNow != lastDoneCount) {
            lastDoneCount = doneNow
            refreshStorage(true)
        }

        // 存储占用（节流 + 后台线程，回调里只刷新那几行文字）
        refreshStorage()

        // 速度
        val downloading = tasks.filter { it.state == DownloadState.DOWNLOADING }
        if (downloading.isNotEmpty()) {
            val speed = downloading.sumOf { it.speed }
            binding.tvSpeed.text = if (speed > 0) {
                "${Format.speed(speed)} · ${downloading.size} 项进行中"
            } else {
                "${downloading.size} 项进行中"
            }
        } else {
            binding.tvSpeed.text = "空闲"
        }

        // 列表
        val filtered = when (currentTab) {
            TAB_DONE -> tasks.filter { it.state == DownloadState.DONE }
            TAB_FAILED -> tasks.filter { it.state == DownloadState.FAILED }
            else -> tasks.filter {
                it.state == DownloadState.DOWNLOADING ||
                    it.state == DownloadState.QUEUED ||
                    it.state == DownloadState.PAUSED
            }
        }
        adapter.submitList(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE

        // 全部暂停 / 全部开始
        val hasActive = tasks.any {
            it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
        }
        binding.btnPauseAll.text = getString(
            if (hasActive) R.string.action_pause_all else R.string.action_resume_all
        )
    }

    private fun selectTab(tab: Int) {
        currentTab = tab
        val isIng = tab == TAB_ING
        val isDone = tab == TAB_DONE
        val isFailed = tab == TAB_FAILED

        binding.tvTabIng.isSelected = isIng
        binding.tvTabDone.isSelected = isDone
        binding.tvTabFailed.isSelected = isFailed

        binding.ulIng.visibility = if (isIng) View.VISIBLE else View.INVISIBLE
        binding.ulDone.visibility = if (isDone) View.VISIBLE else View.INVISIBLE
        binding.ulFailed.visibility = if (isFailed) View.VISIBLE else View.INVISIBLE

        render(lastTasks)
    }

    private fun toggleAll() {
        val hasActive = lastTasks.any {
            it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
        }
        if (hasActive) DownloadEngine.pauseAll() else DownloadEngine.resumeAll()
    }

    private fun onTaskAction(task: DownloadTask) {
        when (task.state) {
            DownloadState.DOWNLOADING, DownloadState.QUEUED -> DownloadEngine.pause(task.key)
            DownloadState.PAUSED, DownloadState.FAILED -> DownloadEngine.resume(task.key)
            DownloadState.DONE -> Unit
        }
    }

    /** 点已下载的曲子：直接播放本地文件 */
    private fun onTaskClick(task: DownloadTask) {
        if (task.state != DownloadState.DONE) return
        val path = task.audioPath.ifBlank {
            runCatching {
                FileStore.musicDir().listFiles()?.firstOrNull {
                    it.isFile && it.name.contains("@${task.song.id}.")
                }?.absolutePath
            }.getOrNull().orEmpty()
        }
        if (path.isBlank() || !File(path).exists()) return

        val local = Song(
            title = task.song.title,
            author = task.song.author,
            url = Uri.fromFile(File(path)).toString(),
            pic = task.song.pic,
            lrc = task.lrcPath,
            server = "local",
            id = task.song.id
        )
        PlayerHolder.playQueue(listOf(local), 0)
        startActivity(Intent(requireContext(), PlayerActivity::class.java))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvDownload.adapter = null
        _binding = null
    }

    companion object {
        private const val TAB_ING = 0
        private const val TAB_DONE = 1
        private const val TAB_FAILED = 2
    }
}
