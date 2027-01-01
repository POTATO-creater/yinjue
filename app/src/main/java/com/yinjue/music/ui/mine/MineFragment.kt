package com.yinjue.music.ui.mine

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.BuildConfig
import com.yinjue.music.R
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.UpdateInfo
import com.yinjue.music.data.remote.NcmAuthApi
import com.yinjue.music.data.remote.NcmClient
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.databinding.FragmentMineBinding
import com.yinjue.music.ui.auth.LoginEntryDialog
import com.yinjue.music.ui.ncm.OnlineHubActivity
import com.yinjue.music.ui.playlist.PlaylistActivity
import com.yinjue.music.ui.playlist.PlaylistPicker
import com.yinjue.music.ui.theme.ThemeChooserDialog
import com.yinjue.music.update.ApkInstaller
import com.yinjue.music.update.UpdateManager
import com.yinjue.music.update.UpdateRoute
import com.yinjue.music.update.UpdateState
import com.yinjue.music.util.ApiSourceStore
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.ResolvePrefs
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.Format
import com.yinjue.music.util.StyleKit
import com.yinjue.music.util.ThemeColors
import com.yinjue.music.util.ThemeStore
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
        binding.rowAccount.setOnClickListener { onAccountRowClick() }
        binding.rowOnline.setOnClickListener { startActivity(Intent(requireContext(), OnlineHubActivity::class.java)) }
        binding.rowQuality.setOnClickListener { chooseQuality() }
        binding.rowResolve.setOnClickListener { toggleResolve() }
        binding.rowTheme.setOnClickListener { chooseTheme() }
        binding.rowDataSource.setOnClickListener { chooseDataSource() }
        binding.rowRoute.setOnClickListener { toggleRoute() }
        binding.rowUpdate.setOnClickListener { onUpdateRowClick() }
        binding.rowClean.setOnClickListener { onCleanClick() }
        binding.rowSource.setOnClickListener { editSource() }

        binding.tvThemeSub.text = ThemeStore.labelOf(requireContext())
        StyleKit.applyHero(binding.tvTitle)
        refreshAccount()
        refreshQuality()
        refreshResolve()
        refreshDataSource()
        refreshRoute()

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
        val ctx = requireContext()
        val body = getString(
            R.string.update_dialog_body,
            info.changelog.ifBlank { "——" },
            info.sizeText()
        )

        MaterialAlertDialogBuilder(ctx)
            .setTitle(getString(R.string.update_dialog_title, info.versionName))
            .setMessage(body)
            .setView(buildRouteSelector(ctx, info))
            .setPositiveButton(R.string.update_dialog_download) { _, _ ->
                // 先确认有安装权限再下载，省得下完几十兆才发现装不了
                if (ApkInstaller.canInstall(ctx)) {
                    UpdateManager.download(ctx, info)
                } else {
                    askInstallPermission()
                }
            }
            .setNegativeButton(R.string.update_dialog_later) { _, _ -> UpdateManager.dismiss() }
            .show()
    }

    /**
     * 更新弹窗里的线路切换条：GitHub 直连 / gh-proxy 中转，
     * 同时把「最终下载地址」显示出来，点了哪个一目了然。
     * 自定义源（非 GitHub Release）不显示切换条，保持原有行为。
     */
    private fun buildRouteSelector(ctx: Context, info: UpdateInfo): View {
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val gap = (8 * d).toInt()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, 0)
        }
        val label = TextView(ctx).apply {
            text = getString(R.string.update_route_title)
            textSize = 11.5f
            setTextColor(ThemeColors.textSecondary(ctx))
        }
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, gap / 2, 0, 0)
        }
        val btnDirect = TextView(ctx).apply {
            text = getString(R.string.mine_route_direct)
            gravity = android.view.Gravity.CENTER
            textSize = 11.5f
            setPadding(0, (7 * d).toInt(), 0, (7 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnProxy = TextView(ctx).apply {
            text = getString(R.string.mine_route_proxy)
            gravity = android.view.Gravity.CENTER
            textSize = 11.5f
            setPadding(0, (7 * d).toInt(), 0, (7 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setMarginStartCompat(gap)
        }
        val urlView = TextView(ctx).apply {
            textSize = 9.5f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setTextColor(ThemeColors.textDim(ctx))
            setPadding(0, gap, 0, 0)
        }

        fun select(route: String) {
            UpdateRoute.set(ctx, route)
            val isDirect = route == UpdateRoute.DIRECT
            btnDirect.setBackgroundResource(
                if (isDirect) R.drawable.bg_check_on else R.drawable.bg_check_off
            )
            btnProxy.setBackgroundResource(
                if (!isDirect) R.drawable.bg_check_on else R.drawable.bg_check_off
            )
            btnDirect.setTextColor(if (isDirect) Color.WHITE else ThemeColors.textSecondary(ctx))
            btnProxy.setTextColor(if (!isDirect) Color.WHITE else ThemeColors.textSecondary(ctx))
            urlView.text = UpdateRoute.resolve(ctx, info.url)
        }

        btnDirect.setOnClickListener { select(UpdateRoute.DIRECT) }
        btnProxy.setOnClickListener { select(UpdateRoute.PROXY) }
        bar.addView(btnDirect)
        bar.addView(btnProxy)
        root.addView(label)
        root.addView(bar)
        root.addView(urlView)
        select(UpdateRoute.current(ctx))
        return root
    }

    private fun TextView.setMarginStartCompat(px: Int) {
        (layoutParams as? LinearLayout.LayoutParams)?.marginStart = px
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

    // ---------------- 账号扫码登录与音质 ----------------

    private fun refreshAccount() {
        val b = _binding ?: return
        val ctx = b.root.context
        if (AuthCookieStore.isLoggedIn(ctx)) {
            b.tvAccountSub.text = getString(R.string.auth_logged_in, AuthCookieStore.nickname(ctx).ifBlank { "网易云用户" })
            b.tvAccountAction.text = getString(R.string.auth_logout)
        } else {
            b.tvAccountSub.text = getString(R.string.auth_login_hint)
            b.tvAccountAction.text = getString(R.string.auth_login)
        }
    }

    private fun onAccountRowClick() {
        val ctx = context ?: return
        if (AuthCookieStore.isLoggedIn(ctx)) {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.auth_logout_title)
                .setMessage(R.string.auth_logout_body)
                .setPositiveButton(R.string.auth_logout) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        NcmAuthApi.logout(ctx)
                        refreshAccount()
                        Toast.makeText(ctx, R.string.auth_logged_out, Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
            return
        }
        if (!NcmClient.isBackup(ctx)) {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.auth_need_backup_title)
                .setMessage(R.string.auth_need_backup_body)
                .setPositiveButton(R.string.mine_source_action) { _, _ ->
                    ApiSourceStore.set(ctx, ApiSourceStore.BACKUP)
                    refreshDataSource()
                    LoginEntryDialog.show(ctx, viewLifecycleOwner) { refreshAccount() }
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
            return
        }
        LoginEntryDialog.show(ctx, viewLifecycleOwner) { refreshAccount() }
    }

    private fun chooseQuality() {
        val ctx = context ?: return
        val options = AudioQualityStore.options
        val checked = options.indexOfFirst { it.id == AudioQualityStore.current(ctx) }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.quality_title)
            .setSingleChoiceItems(
                options.map { "${it.label}  ·  ${it.summary}" }.toTypedArray(),
                checked
            ) { dialog, which ->
                AudioQualityStore.set(ctx, options[which].id)
                dialog.dismiss()
                refreshQuality()
                Toast.makeText(ctx, R.string.quality_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun refreshQuality() {
        val b = _binding ?: return
        b.tvQualityAction.text = AudioQualityStore.labelOf(b.root.context)
    }

    private fun toggleResolve() {
        val ctx = context ?: return
        val on = !ResolvePrefs.enabled(ctx)
        ResolvePrefs.set(ctx, on)
        refreshResolve()
        Toast.makeText(
            ctx,
            if (on) R.string.resolve_toast_on else R.string.resolve_toast_off,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun refreshResolve() {
        val b = _binding ?: return
        val ctx = b.root.context
        b.tvResolveAction.text = ctx.getString(
            if (ResolvePrefs.enabled(ctx)) R.string.resolve_on else R.string.resolve_off
        )
    }

    // ---------------- 配色与下载线路 ----------------

    /** 选配色后 recreate：所有 Activity 都会走 attachBaseContext → onCreate 应用新主题 */
    private fun chooseTheme() {
        val ctx = context ?: return
        ThemeChooserDialog.show(ctx) {
            Toast.makeText(ctx, R.string.mine_theme_saved, Toast.LENGTH_SHORT).show()
            activity?.recreate()
        }
    }

    /** 解析链路：三段可各自开关（至少留一段），并附带修改自建服务地址入口 */
    private fun chooseDataSource() {
        val ctx = context ?: return
        val opts = ApiSourceStore.chainOptions
        val enabled = ApiSourceStore.chain(ctx)
        val checked = BooleanArray(opts.size) { opts[it].id in enabled }
        val labels = opts.map { "${it.label}\n${it.summary}" }.toTypedArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.mine_source_dialog_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                val id = opts[which].id
                val cur = ApiSourceStore.chain(ctx).toMutableList()
                if (isChecked) {
                    if (id !in cur) cur.add(id)
                } else {
                    if (cur.size > 1) cur.remove(id)
                }
                // 保持固定顺序：最早 → 自建 → 文档
                ApiSourceStore.setChain(ctx, opts.map { it.id }.filter { it in cur })
            }
            .setNeutralButton(R.string.mine_source_edit) { _, _ -> editSelfBase() }
            .setPositiveButton(R.string.action_save) { _, _ ->
                refreshDataSource()
                Toast.makeText(ctx, getString(R.string.mine_source_saved, ApiSourceStore.chainLabel(ctx)), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun refreshDataSource() {
        val b = _binding ?: return
        val ctx = b.root.context
        b.tvDataSourceSub.text = ApiSourceStore.chainLabel(ctx)
        b.tvDataSourceAction.text = getString(R.string.mine_source_action)
    }

    /** 自建服务地址与分享码可能变化，允许在 App 内直接改而不用重编译 */
    private fun editSelfBase() {
        val ctx = context ?: return
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        fun field(value: String, hint: String): EditText = EditText(ctx).apply {
            setText(value)
            this.hint = hint
            setSingleLine(true)
            textSize = 12f
            setTextColor(ThemeColors.textPrimary(ctx))
            setHintTextColor(ThemeColors.textDim(ctx))
            setPadding(pad, pad / 2, pad, pad / 2)
            setSelection(text.length)
        }
        val baseInput = field(ApiSourceStore.selfBase(ctx), "https://")
        val codeInput = field(ApiSourceStore.selfCode(ctx), getString(R.string.mine_source_code_hint))
        val wrapper = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad / 2, pad / 4, pad / 2, 0)
            addView(baseInput)
            addView(codeInput)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.mine_source_base_title)
            .setMessage(R.string.mine_source_base_tip)
            .setView(wrapper)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val url = baseInput.text.toString().trim().trimEnd('/')
                if (url.isNotEmpty() && !url.startsWith("http")) {
                    Toast.makeText(ctx, R.string.mine_source_base_invalid, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                ApiSourceStore.setSelf(ctx, url, codeInput.text.toString())
                refreshDataSource()
                Toast.makeText(ctx, R.string.mine_source_base_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun toggleRoute() {
        val ctx = context ?: return
        val next = if (UpdateRoute.current(ctx) == UpdateRoute.DIRECT) {
            UpdateRoute.PROXY
        } else {
            UpdateRoute.DIRECT
        }
        UpdateRoute.set(ctx, next)
        refreshRoute()
        Toast.makeText(
            ctx,
            getString(R.string.mine_route_saved, routeLabel(ctx)),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun routeLabel(ctx: Context): String = getString(
        if (UpdateRoute.current(ctx) == UpdateRoute.DIRECT) {
            R.string.mine_route_direct
        } else R.string.mine_route_proxy
    )

    private fun refreshRoute() {
        val b = _binding ?: return
        b.tvRouteAction.text = routeLabel(b.root.context)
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
            setTextColor(ThemeColors.textPrimary(ctx))
            setHintTextColor(ThemeColors.textDim(ctx))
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
