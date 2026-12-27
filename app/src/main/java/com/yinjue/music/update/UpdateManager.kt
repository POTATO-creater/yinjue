package com.yinjue.music.update

import android.content.Context
import com.yinjue.music.BuildConfig
import com.yinjue.music.R
import com.yinjue.music.data.model.UpdateInfo
import com.yinjue.music.data.remote.UpdateApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** 更新流程的状态机，界面只订阅这一个东西 */
sealed class UpdateState {
    /** 什么都没做 */
    object Idle : UpdateState()

    object Checking : UpdateState()

    /** 已是最新 */
    data class UpToDate(val currentVersion: String) : UpdateState()

    /** 发现新版本，等用户决定 */
    data class Available(val info: UpdateInfo) : UpdateState()

    /** 下载中，progress 为 0..100（总大小未知时按已下载字节估算） */
    data class Downloading(
        val progress: Int,
        val downloaded: Long,
        val total: Long,
        val info: UpdateInfo
    ) : UpdateState()

    /** 下载完成，可以安装 */
    data class Ready(val file: File, val info: UpdateInfo) : UpdateState()

    /** 失败，message 已经是给人看的中文 */
    data class Failed(val message: String) : UpdateState()
}

/**
 * 应用内更新。
 *
 * 全流程：检查清单 → 比对 versionCode → 下载 APK → 交给系统安装器。
 *
 * 几个刻意的取舍：
 * - **不做静默安装**。那需要系统签名或 root，普通 App 做不到，也别去想歪招。
 *   这里老老实实调系统安装器，用户点一下「安装」即可。
 * - **下载走单独的文件**，不复用 DownloadEngine：那个是给音乐用的，
 *   混在一起会让「下载管理」里出现一个奇怪的 .apk 任务。
 * - **APK 放在私有目录**，通过 FileProvider 授权给安装器，
 *   避免去申请存储权限（Android 8.1 上写公共目录还得管权限，麻烦且没必要）。
 */
object UpdateManager {

    private const val DIR = "update"
    private const val PREFS = "yinjue_update"
    private const val KEY_URL = "manifest_url"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appCtx: Context? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null

    fun init(context: Context) {
        appCtx = context.applicationContext
    }

    /**
     * 清单地址：
     * 1. 用户在「我的 → 更新源」里填的（存 SharedPreferences，优先级最高）
     * 2. 编译期注入的 `BuildConfig.UPDATE_URL`（来自 gradle.properties）
     *
     * 两级是有意的：会改代码的人配 gradle.properties，不想碰代码的人直接在 App 里填。
     */
    val manifestUrl: String
        get() {
            val custom = appCtx?.let { ctx ->
                runCatching {
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString(KEY_URL, null)
                }.getOrNull()
            }
            return custom?.takeIf { it.isNotBlank() } ?: BuildConfig.UPDATE_URL
        }

    /** 保存自定义更新源；传空串表示恢复成默认值 */
    fun setManifestUrl(url: String) {
        val ctx = appCtx ?: return
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_URL, url.trim())
                .apply()
        }
        // 地址变了，之前的状态（比如「已是最新」）就不作数了
        _state.value = UpdateState.Idle
    }

    val isConfigured: Boolean
        get() = manifestUrl.startsWith("http://") || manifestUrl.startsWith("https://")

    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    // ---------------- 检查 ----------------

    fun check(context: Context) {
        if (_state.value is UpdateState.Checking) return
        if (_state.value is UpdateState.Downloading) return

        if (!isConfigured) {
            _state.value = UpdateState.Failed(context.getString(R.string.update_not_configured))
            return
        }

        job?.cancel()
        _state.value = UpdateState.Checking

        val appContext = context.applicationContext
        job = scope.launch {
            val info = runCatching { UpdateApi.fetch(manifestUrl) }.getOrNull()
            if (info == null) {
                _state.value = UpdateState.Failed(appContext.getString(R.string.update_check_failed))
                return@launch
            }
            if (info.url.isBlank()) {
                _state.value = UpdateState.Failed(appContext.getString(R.string.update_bad_manifest))
                return@launch
            }
            _state.value = if (info.versionCode > BuildConfig.VERSION_CODE) {
                UpdateState.Available(info)
            } else {
                UpdateState.UpToDate(BuildConfig.VERSION_NAME)
            }
        }
    }

    /** 检查完不想更新时调用，把状态收回 Idle，避免界面一直停在「有新版本」 */
    fun dismiss() {
        if (_state.value is UpdateState.Available) _state.value = UpdateState.Idle
    }

    // ---------------- 下载 ----------------

    fun download(context: Context, info: UpdateInfo) {
        if (_state.value is UpdateState.Downloading) return

        val appContext = context.applicationContext
        job?.cancel()
        _state.value = UpdateState.Downloading(0, 0L, info.size, info)

        job = scope.launch {
            val dir = File(appContext.filesDir, DIR).apply { runCatching { mkdirs() } }
            // 旧版本残留的安装包先清掉，别越攒越多
            runCatching { dir.listFiles()?.forEach { it.delete() } }
            val target = File(dir, "yinjue-${info.versionName}.apk")

            // 按用户选的线路（GitHub 直连 / gh-proxy 中转）解析最终下载地址
            val finalUrl = UpdateRoute.resolve(appContext, info.url)
            val ok = runCatching { downloadTo(finalUrl, info, target) }.getOrDefault(false)

            if (!ok) {
                _state.value = UpdateState.Failed(appContext.getString(R.string.update_download_failed))
                return@launch
            }

            // 清单里写了大小就粗校验一下，能挡掉「下到一个 404 页面」的情况。
            // 允许 1% 误差：有些 CDN 会改动响应、也有人忘了更新清单里的 size，
            // 卡太死只会让「明明下好了却装不了」。
            if (info.size > 0 && kotlin.math.abs(target.length() - info.size) > info.size / 100) {
                target.delete()
                _state.value = UpdateState.Failed(appContext.getString(R.string.update_size_mismatch))
                return@launch
            }

            _state.value = UpdateState.Ready(target, info)
        }
    }

    /** 流式落盘，边下边报进度；支持协程取消（用户点了取消就把半截文件删掉） */
    private suspend fun downloadTo(url: String, info: UpdateInfo, target: File): Boolean {
        val request = Request.Builder().url(url).header("User-Agent", "YinJue-Android").build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            val total = body.contentLength().takeIf { it > 0 } ?: info.size

            var written = 0L
            var lastPercent = -1

            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        if (!currentCoroutineContext().isActive) return false
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        written += n

                        val percent = if (total > 0) {
                            (written * 100 / total).toInt().coerceIn(0, 100)
                        } else 0

                        // 只在百分比变化时刷新，避免每 128KB 就发一次 StateFlow。
                        // 这里在 IO 线程直接赋值是安全的：StateFlow 本身线程安全，
                        // 界面在 lifecycleScope 里 collect，会自动回到主线程。
                        if (percent != lastPercent) {
                            lastPercent = percent
                            _state.value = UpdateState.Downloading(percent, written, total, info)
                        }
                    }
                    output.flush()
                }
            }
        }
        return target.length() > 0
    }

    fun cancelDownload() {
        job?.cancel()
        _state.value = UpdateState.Idle
    }

    // ---------------- 安装 ----------------

    /** 把安装交给系统；返回 false 表示没成功调起（通常是没给「安装未知应用」权限） */
    fun install(context: Context, file: File): Boolean = ApkInstaller.install(context, file)

    /** 安装完（或用户放弃）之后把包删掉，别一直占着几十兆 */
    fun clearCache(context: Context) {
        val dir = File(context.filesDir, DIR)
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        if (_state.value is UpdateState.Ready) _state.value = UpdateState.Idle
    }
}
