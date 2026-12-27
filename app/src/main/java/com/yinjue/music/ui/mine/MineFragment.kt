package com.yinjue.music.ui.mine

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.BuildConfig
import com.yinjue.music.R
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.FragmentMineBinding
import com.yinjue.music.ui.playlist.PlaylistActivity
import com.yinjue.music.ui.playlist.PlaylistPicker
import com.yinjue.music.update.ApkInstaller
import com.yinjue.music.update.UpdateManager
import com.yinjue.music.update.UpdateState
import com.yinjue.music.util.Format
import kotlinx.coroutines.launch
import java.io.File

/**
 * 「我的」页。
 *
 * 四件事：我的歌单（输入网易云歌单 ID）、看版本、检查更新、清理更新缓存。
 *
 * 更新流程的状态全部来自 [UpdateManager.state]，歌单状态来自 [MusicRepository.myPlaylist]，
 * 这个 Fragment 只做「渲染 + 转发点击」，不自己保存任何中间状态 ——
 * 这样退到后台再回来、或者切 Tab 都不会错乱。
 */
class MineFragment : Fragment() {

    private var _binding: FragmentMineBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMineBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvVersion.text = getString(
            R.string.update_current_version,
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE
        )

        binding.tvSource.text = if (UpdateManager.isConfigured) {
            UpdateManager.manifestUrl
        } else {
            getString(R.string.update_source_none)
        }

        binding.rowPlaylist.setOnClickListener { onPlaylistRowClick() }
        binding.rowUpdate.setOnClickListener { onUpdateRowClick() }
        binding.rowClean.setOnClickListener { onCleanClick() }
        binding.rowSource.setOnClickListener { editSource() }

        observeState()
        observePlaylist()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                UpdateManager.state.collect { render(it) }
            }
        }
    }

    private fun observePlaylist() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                MusicRepository.myPlaylist.collect { renderPlaylist(it) }
            }
        }
    }

    // ---------------- 渲染 ----------------

    private fun renderPlaylist(playlist: MyPlaylist?) {
        val b = _binding ?: return
        if (playlist == null) {
            b.tvPlaylistSub.text = getString(R.string.mine_playlist_unset)
            b.tvPlaylistAction.text = getString(R.string.mine_playlist_set)
        } else {
            b.tvPlaylistSub.text = "${playlist.displayName} · ${playlist.songs.size} 首"
            b.tvPlaylistAction.text = getString(R.string.mine_playlist_change)
        }
    }

    private fun render(state: UpdateState) {
        val b = _binding ?: return

        when (state) {
            UpdateState.Idle -> {
                b.updateProgress.visibility = View.GONE
                b.tvUpdateSub.text = getString(R.string.update_latest)
                b.tvUpdateAction.text = getString(R.string.update_action_check)
            }

            UpdateState.Checking -> {
                b.updateProgress.visibility = View.GONE
                b.tvUpdateSub.text = getString(R.string.update_checking)
                b.tvUpdateAction.text = ""
            }

            is UpdateState.UpToDate -> {
                b.updateProgress.visibility = View.GONE
                b.tvUpdateSub.text = getString(R.string.update_latest)
                b.tvUpdateAction.text = getString(R.string.update_action_again)
            }

            is UpdateState.Available -> {
                b.updateProgress.visibility = View.GONE
                b.tvUpdateSub.text = getString(
                    R.string.update_found,
                    state.info.versionName,
                    state.info.sizeText()
                )
                b.tvUpdateAction.text = getString(R.string.update_action_download)
            }

            is UpdateState.Downloading -> {
                b.updateProgress.visibility = View.VISIBLE
                b.updateProgress.progress = state.progress
                b.tvUpdateSub.text = getString(
                    R.string.update_downloading,
                    state.progress,
                    Format.size(state.downloaded),
                    if (state.total > 0) Format.size(state.total) else "?"
                )
                b.tvUpdateAction.text = getString(R.string.update_action_cancel)
            }

            is UpdateState.Ready -> {
                b.updateProgress.visibility = View.VISIBLE
                b.updateProgress.progress = 100
                b.tvUpdateSub.text = getString(R.string.update_ready)
                b.tvUpdateAction.text = getString(R.string.update_action_install)
            }

            is UpdateState.Failed -> {
                b.updateProgress.visibility = View.GONE
                b.tvUpdateSub.text = state.message
                b.tvUpdateAction.text = getString(R.string.update_action_retry)
            }
        }
    }

    // ---------------- 交互 ----------------

    /**
     * 有歌单就进歌单详情页；没有就弹窗输入 ID，设置成功后直接打开该歌单。
     */
    private fun onPlaylistRowClick() {
        val current = MusicRepository.myPlaylist.value
        if (current != null && current.songs.isNotEmpty()) {
            startActivity(Intent(requireContext(), PlaylistActivity::class.java))
        } else {
            PlaylistPicker.show(requireContext(), viewLifecycleOwner) {
                startActivity(Intent(requireContext(), PlaylistActivity::class.java))
            }
        }
    }

    private fun onUpdateRowClick() {
        when (val s = UpdateManager.state.value) {
            is UpdateState.Available -> confirmDownload(s)
            is UpdateState.Downloading -> UpdateManager.cancelDownload()
            is UpdateState.Ready -> install(s.file)
            else -> UpdateManager.check(requireContext())
        }
    }

    private fun confirmDownload(state: UpdateState.Available) {
        val info = state.info
        val body = getString(
            R.string.update_dialog_body,
            info.changelog.ifBlank { "——" },
            info.sizeText()
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.update_dialog_title, info.versionName))
            .setMessage(body)
            .setPositiveButton(R.string.update_dialog_download) { _, _ ->
                // 先确认有安装权限再下载，省得下完几十兆才发现装不了
                if (ApkInstaller.canInstall(requireContext())) {
                    UpdateManager.download(requireContext(), info)
                } else {
                    askInstallPermission()
                }
            }
            .setNegativeButton(R.string.update_dialog_later) { _, _ -> UpdateManager.dismiss() }
            .show()
    }

    private fun install(file: File) {
        if (ApkInstaller.canInstall(requireContext())) {
            if (!UpdateManager.install(requireContext(), file)) {
                Toast.makeText(requireContext(), R.string.update_install_failed, Toast.LENGTH_LONG)
                    .show()
            }
        } else {
            askInstallPermission()
        }
    }

    /**
     * 引导用户打开「安装未知应用」。
     * 这是系统级开关，App 自己打不开，只能把人送到那个页面。
     * 打开之后再回来点一次「安装」就行 —— 所以这里不挂回调，免得状态对不上。
     */
    private fun askInstallPermission() {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.update_need_permission_title)
            .setMessage(R.string.update_need_permission_body)
            .setPositiveButton(R.string.update_go_settings) { _, _ ->
                ApkInstaller.openInstallPermissionSettings(ctx)
            }
            .setNegativeButton(R.string.crash_close, null)
            .show()
    }

    private fun onCleanClick() {
        val ctx = context ?: return
        UpdateManager.clearCache(ctx)
        Toast.makeText(ctx, R.string.update_clean_done, Toast.LENGTH_SHORT).show()
    }

    // ---------------- 更新源 ----------------

    private fun refreshSource() {
        val b = _binding ?: return
        b.tvSource.text = if (UpdateManager.isConfigured) {
            UpdateManager.manifestUrl
        } else {
            getString(R.string.update_source_none)
        }
    }

    /**
     * 直接在 App 里填更新地址，不用回去改代码重新编译。
     * 对于「自己发版自己用」的场景，这比配 CI 变量现实得多。
     */
    private fun editSource() {
        val ctx = context ?: return
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val input = EditText(ctx).apply {
            setText(UpdateManager.manifestUrl)
            hint = getString(R.string.update_source_hint)
            setSingleLine(false)
            minLines = 2
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_dim))
            setPadding(pad, pad / 2, pad, pad / 2)
            setSelection(text.length)
        }
        val wrapper = FrameLayout(ctx).apply {
            setPadding(pad / 2, pad / 4, pad / 2, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.update_source_title)
            .setMessage(R.string.update_source_tip)
            .setView(wrapper)
            .setPositiveButton(R.string.action_save) { _, _ -> saveSource(input.text.toString()) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun saveSource(raw: String) {
        val ctx = context ?: return
        val url = raw.trim()
        if (url.isNotEmpty() && !url.startsWith("http")) {
            Toast.makeText(ctx, R.string.update_source_invalid, Toast.LENGTH_LONG).show()
            return
        }
        UpdateManager.setManifestUrl(url)
        refreshSource()
        Toast.makeText(ctx, R.string.update_source_saved, Toast.LENGTH_SHORT).show()
    }
}
