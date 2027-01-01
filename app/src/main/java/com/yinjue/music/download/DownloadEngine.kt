package com.yinjue.music.download

import android.content.Context
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.model.DownloadState
import com.yinjue.music.data.model.DownloadTask
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.CrossSourceResolver
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.util.FileName
import com.yinjue.music.util.TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * 下载引擎。
 *
 * 设计取舍：
 * - 单任务串行下载（一个跑完再下一个）。手机端并发下载收益不大，
 *   单任务更省内存、进度更容易理解，也正好对应界面里的「排队中」。
 * - 写 .part 临时文件，完成后改名。中断不会留下半截的「正常文件」。
 * - 支持 Range 断点续传：恢复时只补没下完的部分。
 * - 音乐和歌词分两次下载，各自记录状态。
 */
object DownloadEngine {

    private lateinit var ctx: Context

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks

    /** 有序表：key -> 任务，既当队列又当索引 */
    private val map = LinkedHashMap<String, DownloadTask>()

    /** 被用户暂停的 key，下载循环里检查这个集合 */
    private val paused = HashSet<String>()

    private var worker: Job? = null

    private const val UA = "YinJue/1.0 (Android)"
    private const val BUF = 64 * 1024

    private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "wav")

    fun init(context: Context) {
        ctx = context.applicationContext
    }

    // ---------------- 对外操作 ----------------

    /** 加入下载队列。返回 false 表示已存在或参数无效 */
    fun enqueue(song: Song): Boolean {
        if (song.id.isBlank()) return false
        synchronized(map) {
            val old = map[song.key]
            if (old != null && old.state == DownloadState.DONE) return false
            if (old != null && old.state == DownloadState.DOWNLOADING) return false

            map[song.key] = DownloadTask(
                song = song,
                state = DownloadState.QUEUED
            )
            paused.remove(song.key)
            publish()
        }
        startWorker()
        DownloadService.start(ctx)
        return true
    }

    fun pause(key: String) {
        paused.add(key)
        update(key) {
            if (it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED) {
                it.copy(state = DownloadState.PAUSED)
            } else it
        }
        startWorker() // 当前任务若已停，触发下一个
    }

    fun resume(key: String) {
        paused.remove(key)
        update(key) {
            if (it.state == DownloadState.PAUSED || it.state == DownloadState.FAILED) {
                it.copy(state = DownloadState.QUEUED, error = null)
            } else it
        }
        startWorker()
        DownloadService.start(ctx)
    }

    fun cancel(key: String) {
        paused.remove(key)
        synchronized(map) {
            map[key]?.let { task ->
                // 删掉临时文件
                runCatching { partFileOf(task).delete() }
            }
            map.remove(key)
            publish()
        }
    }

    fun pauseAll() {
        synchronized(map) {
            map.values.filter {
                it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
            }.forEach { paused.add(it.key) }
            map.replaceAll { _, t ->
                if (t.state == DownloadState.DOWNLOADING || t.state == DownloadState.QUEUED)
                    t.copy(state = DownloadState.PAUSED) else t
            }
            publish()
        }
    }

    fun resumeAll() {
        synchronized(map) {
            map.replaceAll { _, t ->
                if (t.state == DownloadState.PAUSED || t.state == DownloadState.FAILED)
                    t.copy(state = DownloadState.QUEUED, error = null) else t
            }
            publish()
        }
        paused.clear()
        startWorker()
        DownloadService.start(ctx)
    }

    fun clearFinished() {
        synchronized(map) {
            map.entries.removeAll { it.value.state == DownloadState.DONE }
            publish()
        }
    }

    fun activeCount(): Int = synchronized(map) {
        map.values.count { it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED }
    }

    fun totalSpeed(): Long = synchronized(map) {
        map.values.filter { it.state == DownloadState.DOWNLOADING }.sumOf { it.speed }
    }

    // ---------------- 工作循环 ----------------

    private fun startWorker() {
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (isActive) {
                val next = synchronized(map) {
                    map.values.firstOrNull { it.state == DownloadState.QUEUED }
                } ?: break

                if (!paused.contains(next.key)) {
                    runTask(next.key)
                }
            }
            // 队列空了，关掉保活服务
            val hasActive = synchronized(map) {
                map.values.any {
                    it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
                }
            }
            if (!hasActive) DownloadService.stop(ctx)
        }
    }

    private suspend fun runTask(key: String) {
        val task = synchronized(map) { map[key] } ?: return
        if (paused.contains(key)) return

        update(key) { it.copy(state = DownloadState.DOWNLOADING, error = null) }

        // 1. 音频
        val audioOk = downloadAudio(task)
        if (!audioOk) {
            val state = synchronized(map) { map[key]?.state } ?: return
            if (state != DownloadState.PAUSED) {
                update(key) {
                    it.copy(state = DownloadState.FAILED, error = "音频下载失败")
                }
            }
            return
        }

        // 2. 歌词（失败不影响整体成功，只是标记没歌词）
        val lrcOk = downloadLyric(task)

        val audioFile = finalAudioFile(task)
        val lrcFile = finalLrcFile(task)

        // 3. 把标题/歌手/歌词/封面写进 mp3 标签（失败不影响下载结果）
        if (!paused.contains(key)) runCatching { embedTags(task, audioFile, lrcFile) }

        FileStore.putIndex(task.song)

        update(key) {
            it.copy(
                state = DownloadState.DONE,
                progress = 100,
                downloaded = it.total,
                speed = 0,
                audioDone = true,
                lrcDone = lrcOk,
                audioPath = audioFile?.absolutePath.orEmpty(),
                lrcPath = if (lrcOk) lrcFile?.absolutePath.orEmpty() else ""
            )
        }
    }

    /**
     * 下载音频，支持断点续传。
     * @return true 成功；false 失败或被暂停
     */
    private suspend fun downloadAudio(task: DownloadTask): Boolean {
        val song = task.song
        var url = MusicRepository.playUrl(song)
        if (url.isBlank() && song.server != "local") {
            // 主源/备用源拿不到链接时，走跨平台换源解析
            url = runCatching { CrossSourceResolver.resolve(ctx, song) }.getOrNull().orEmpty()
        }
        if (url.isBlank()) return false

        val part = partFileOf(task)
        var existing = if (part.exists()) part.length() else 0L

        val builder = Request.Builder().url(url).header("User-Agent", UA)
        if (existing > 0) builder.header("Range", "bytes=$existing-")

        var ext = "mp3"
        var totalBytes = 0L

        try {
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return false

                // 从最终 URL（跟随 302 后）猜扩展名
                val finalUrl = resp.request.url.toString()
                ext = guessExt(finalUrl)

                val body = resp.body ?: return false
                val append = resp.code == 206 && existing > 0
                if (!append) existing = 0L

                val contentLen = body.contentLength()
                totalBytes = if (append) existing + contentLen else contentLen

                update(task.key) {
                    it.copy(
                        state = DownloadState.DOWNLOADING,
                        total = totalBytes,
                        downloaded = existing
                    )
                }

                if (!append) part.delete()

                FileOutputStream(part, append).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(BUF)
                        var written = existing
                        var lastTick = System.currentTimeMillis()
                        var lastBytes = written

                        while (true) {
                            if (paused.contains(task.key)) {
                                out.flush()
                                return false
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            written += n

                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 400) {
                                val speed = (written - lastBytes) * 1000L / (now - lastTick).coerceAtLeast(1)
                                lastTick = now
                                lastBytes = written
                                updateProgress(task.key, written, totalBytes, speed)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            return false
        }

        // 改名成正式文件
        val finalFile = File(FileStore.musicDir(), FileName.audio(task.song, ext))
        runCatching {
            finalFile.delete()
            part.renameTo(finalFile)
        }
        return finalFile.exists()
    }

    /** 下载歌词文本，存成同名 .lrc；统一走仓库层，跟随当前数据源 */
    private suspend fun downloadLyric(task: DownloadTask): Boolean {
        return try {
            val song = task.song
            val text = runCatching { MusicRepository.lyricText(song) }.getOrNull()
            if (text.isNullOrBlank() || text.trimStart().startsWith("{")) return false
            val file = File(FileStore.musicDir(), FileName.lrc(song))
            file.writeText(text)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 给 mp3 写 ID3 标签：封面按单曲 pic 现下（限 4MB），歌词读刚下载的 lrc */
    private fun embedTags(task: DownloadTask, audio: File?, lrc: File?) {
        if (audio == null || !audio.name.endsWith(".mp3", ignoreCase = true)) return
        val song = task.song
        val lyric = if (lrc != null && lrc.exists()) runCatching { lrc.readText() }.getOrNull() else null
        val cover = if (song.pic.isNotBlank()) runCatching { fetchCover(song.pic) }.getOrNull() else null
        if (lyric.isNullOrBlank() && cover == null) return
        TagWriter.writeMp3(
            audio,
            TagWriter.Meta(
                title = song.displayTitle,
                artist = song.displayAuthor,
                lyric = lyric,
                cover = cover?.first,
                coverMime = cover?.second ?: "image/jpeg"
            )
        )
    }

    /** 下载封面图，返回（字节, MIME）；超过 4MB 或不是图片则放弃 */
    private fun fetchCover(url: String): Pair<ByteArray, String>? {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val mime = (body.contentType()?.toString() ?: "image/jpeg").substringBefore(';')
            if (!mime.startsWith("image/")) return null
            if (body.contentLength() > 4L * 1024 * 1024) return null
            val bytes = body.bytes()
            if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return null
            return bytes to mime
        }
    }

    private fun partFileOf(task: DownloadTask): File =
        File(FileStore.musicDir(), "${FileName.sanitize(task.song.displayTitle)}@${task.song.id}.part")

    private fun finalAudioFile(task: DownloadTask): File? {
        val dir = FileStore.musicDir()
        return dir.listFiles()?.firstOrNull {
            it.isFile && FileName.idOf(it.name) == task.song.id &&
                it.extension.lowercase() in AUDIO_EXT
        }
    }

    private fun finalLrcFile(task: DownloadTask): File? =
        File(FileStore.musicDir(), FileName.lrc(task.song))

    private fun guessExt(url: String): String {
        val path = url.substringBefore('?').substringAfterLast('/')
        val ext = path.substringAfterLast('.', "").lowercase()
        return if (ext in AUDIO_EXT) ext else "mp3"
    }

    // ---------------- 状态更新 ----------------

    private fun update(key: String, block: (DownloadTask) -> DownloadTask) {
        synchronized(map) {
            val t = map[key] ?: return
            map[key] = block(t)
            publish()
        }
    }

    private fun updateProgress(key: String, downloaded: Long, total: Long, speed: Long) {
        synchronized(map) {
            val t = map[key] ?: return
            val progress = if (total > 0) {
                (downloaded * 100 / total).toInt().coerceIn(0, 99)
            } else 0
            map[key] = t.copy(
                downloaded = downloaded,
                total = if (total > 0) total else t.total,
                progress = progress,
                speed = speed
            )
            publish()
        }
    }

    private fun publish() {
        _tasks.value = map.values.toList()
    }
}
