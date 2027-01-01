package com.yinjue.music.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.yinjue.music.data.local.SongStore
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.CrossSourceResolver
import com.yinjue.music.data.remote.NcmExtraApi
import com.yinjue.music.data.remote.SourceChain
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.util.ApiSourceStore
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.AuthCookieStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全局播放控制。
 *
 * 界面只跟这里交互（播放队列、当前歌、进度），
 * 它内部通过 MediaController 连到 PlaybackService。
 * 这样「列表页点歌」「迷你条」「播放页」三处共享同一个播放状态。
 */
object PlayerHolder {

    private var appContext: Context? = null
    private var controller: MediaController? = null

    /** 控制器还没连上时，先把播放请求记下来，连上后补播 */
    private var pendingQueue: List<Song>? = null
    private var pendingIndex: Int = 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null

    /** 听歌打卡：每首歌在备用源+登录态下只上报一次，避免重复刷记录 */
    private var scrobbleKey: String = ""
    private var scrobbleJob: Job? = null

    /** 换源播放：同一首歌只自动换一次，换完的链接直接记进缓存 */
    private var lastFallbackKey: String = ""
    private var fallbackJob: Job? = null

    /** 建队列前补链的任务（自建源搜索结果的歌没有 url，要先解析） */
    private var queueJob: Job? = null

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    val queue: StateFlow<List<Song>> = _queue

    private val _current = MutableStateFlow<Song?>(null)
    val current: StateFlow<Song?> = _current

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration

    fun init(context: Context) {
        appContext = context.applicationContext
        // 故意不在这里 connect()：
        // Application.onCreate 期间去 bind MediaSessionService，会让冷启动多起一个服务和
        // 一个 ExoPlayer 实例；万一服务初始化失败，整个 App 就变成「点开就闪退」。
        // 改成懒连接，等用户真正播放时再连（见 ensureConnected）。
    }

    /** 没连上就补一次连接 */
    private fun ensureConnected() {
        if (controller == null) connect()
    }

    private fun connect() {
        val ctx = appContext ?: return
        if (controller != null) return

        // 控制器绑定是跨进程 IPC，某些 ROM / 服务异常时 buildAsync 可能抛异常。
        // 兜住它：最多是「这次播放没连上」，绝不能升级成「应用已停止」。
        val future = runCatching {
            val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
            MediaController.Builder(ctx, token).buildAsync()
        }.getOrNull() ?: return

        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _isPlaying.value = isPlaying
                    if (isPlaying) startTicker() else stopTicker()
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    scrobbleKey = ""
                    syncCurrent()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _duration.value = (controller?.duration ?: 0L).coerceAtLeast(0L)
                }

                // 播放失败（链接失效 / 502 / 空地址）时，自动去别的平台找同一首歌
                override fun onPlayerError(error: PlaybackException) {
                    tryFallback()
                }
            })
            syncCurrent()
            // 连上之后补播之前点的歌
            pendingQueue?.let { q ->
                pendingQueue = null
                playQueue(q, pendingIndex)
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    // ---------------- 播放控制 ----------------

    /** 播放一个列表，从 startIndex 开始 */
    fun playQueue(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        val c = controller ?: run {
            // 控制器还在连接中，先记下请求
            pendingQueue = songs
            pendingIndex = startIndex
            connect()
            return
        }

        _queue.value = songs
        lastFallbackKey = ""
        scrobbleKey = ""
        val index = startIndex.coerceIn(0, songs.lastIndex)
        _current.value = songs.getOrNull(index)
        SongStore.addRecent(songs[index])

        // 自建源搜出来的歌没有直链，先按链路补齐再交给播放器；其余情况直接起播
        if (songs.any { !it.hasPlayUrl() && it.server != "local" }) {
            queueJob?.cancel()
            queueJob = scope.launch {
                val ctx = appContext ?: return@launch
                val level = AudioQualityStore.current(ctx)
                val lossless = level == AudioQualityStore.LOSSLESS || level == AudioQualityStore.HIRES
                val filled = withContext(Dispatchers.IO) {
                    songs.map { s ->
                        if (s.hasPlayUrl() || s.server == "local") s
                        else s.copy(url = SourceChain.resolve(ctx, s, lossless).orEmpty())
                    }
                }
                val ctrl = controller ?: return@launch
                if (_queue.value != songs) return@launch
                startQueue(ctrl, filled, startIndex)
            }
        } else {
            startQueue(c, songs, startIndex)
        }
    }

    private fun startQueue(c: MediaController, songs: List<Song>, startIndex: Int) {
        val items = songs.map { song -> song.toMediaItem() }
        val index = startIndex.coerceIn(0, items.lastIndex)
        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: run {
            ensureConnected()
            return
        }
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        val c = controller ?: run {
            ensureConnected()
            return
        }
        c.seekToNextMediaItem()
    }

    fun previous() {
        val c = controller ?: run {
            ensureConnected()
            return
        }
        // 播过 3 秒就回到开头，否则切上一首（和主流播放器一致）
        if (c.currentPosition > 3000) c.seekTo(0)
        else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms.coerceAtLeast(0L))
    }

    fun stop() {
        controller?.stop()
        _isPlaying.value = false
    }

    // ---------------- 内部 ----------------

    private fun Song.toMediaItem(): MediaItem {
        // 之前换源成功过的歌，直接用缓存里的直链，不用再等失败一次
        val uri = CrossSourceResolver.cached(this)?.takeIf { server != "local" }
            ?: MusicRepository.playUrl(this)
        return buildMediaItem(this, uri)
    }

    private fun buildMediaItem(song: Song, uri: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(song.displayTitle)
            .setArtist(song.displayAuthor)
            .apply {
                if (song.pic.isNotBlank()) setArtworkUri(Uri.parse(song.pic))
            }
            .build()

        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(song.key)
            .setMediaMetadata(metadata)
            .build()
    }

    /**
     * 播放出错时的兜底：换源解析并原地替换当前媒体项后重播。
     * 每首歌只尝试一次（[lastFallbackKey]），避免死循环。
     */
    private fun tryFallback() {
        val ctx = appContext ?: return
        val c = controller ?: return
        val song = _current.value ?: return
        if (song.server == "local") return
        if (song.key == lastFallbackKey) return
        lastFallbackKey = song.key
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            val url = CrossSourceResolver.resolve(ctx, song) ?: return@launch
            if (_current.value?.key != song.key) return@launch
            val ctrl = controller ?: return@launch
            val idx = ctrl.currentMediaItemIndex
            if (idx < 0) return@launch
            ctrl.replaceMediaItem(idx, buildMediaItem(song, url))
            ctrl.prepare()
            ctrl.play()
        }
    }

    private fun syncCurrent() {
        val c = controller ?: return
        val idx = c.currentMediaItemIndex
        val q = _queue.value
        _current.value = q.getOrNull(idx) ?: _current.value
        _duration.value = c.duration.coerceAtLeast(0L)
        _isPlaying.value = c.isPlaying
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                controller?.let {
                    val pos = it.currentPosition.coerceAtLeast(0L)
                    _position.value = pos
                    _duration.value = it.duration.coerceAtLeast(0L)
                    maybeScrobble(it.currentMediaItemIndex, pos, it.isPlaying)
                }
                delay(500)
            }
        }
    }

    /** 备用源且已登录时，单曲播放满 30 秒上报一次听歌打卡；失败静默忽略 */
    private fun maybeScrobble(index: Int, pos: Long, playing: Boolean) {
        val ctx = appContext ?: return
        if (!playing || pos < 30_000L) return
        val id = _queue.value.getOrNull(index)?.id.orEmpty()
        if (id.isBlank() || id == scrobbleKey) return
        if (ApiSourceStore.current(ctx) != ApiSourceStore.BACKUP) return
        if (!AuthCookieStore.isLoggedIn(ctx)) return
        scrobbleKey = id
        scrobbleJob?.cancel()
        scrobbleJob = scope.launch(Dispatchers.IO) {
            runCatching { NcmExtraApi.scrobble(ctx, id, pos / 1000) }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }
}
