package com.yinjue.music.data.local

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.yinjue.music.data.model.Song
import com.yinjue.music.util.FileName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** 本地已下载的一首歌 */
data class LocalTrack(
    val id: String,
    val title: String,
    val artist: String,
    val audioPath: String,
    val audioSize: Long,
    val lrcPath: String?,
    val ext: String,
    val picUrl: String = ""
) {
    val hasLrc: Boolean get() = lrcPath != null

    /** 给播放器用的 URI */
    val uri: String get() = Uri.fromFile(File(audioPath)).toString()

    fun toSong(): Song = Song(
        title = title,
        author = artist,
        url = uri,
        pic = picUrl,
        lrc = lrcPath.orEmpty(),
        server = "local",
        id = id
    )
}

/** 本地存储用量统计（一次扫描的结果） */
data class StorageStat(
    val musicBytes: Long,
    val lrcBytes: Long,
    val totalBytes: Long,
    val otherBytes: Long,
    val audioCount: Int,
    val lrcCount: Int
) {
    val usedBytes: Long get() = musicBytes + lrcBytes + otherBytes
}

/** 目录快照：曲目列表 + 存储统计，一次扫描得到 */
data class LibrarySnapshot(
    val tracks: List<LocalTrack>,
    val stat: StorageStat
)

/**
 * 本地文件管理。
 * 目录固定在 App 专属外部目录（/Android/data/包名/files/Music），
 * 好处：API 27 起无需任何存储权限，卸载 App 自动清理，也不会污染用户相册/音乐库。
 */
object FileStore {

    private var appCtx: Context? = null
    private var dirRef: File? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, Song>>() {}.type

    /** id -> 歌曲元信息（歌名/歌手/封面），因为文件名里存不下歌手 */
    private val index = HashMap<String, Song>()

    private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "wav")

    /**
     * 目录用惰性求值 + 兜底，而不是 lateinit：
     * 万一有代码在 init 之前就访问（比如某个 ViewModel 抢跑），
     * lateinit 会直接抛 UninitializedPropertyAccessException 把 App 打崩，
     * 而这里最差也只是拿不到目录、返回空列表。
     */
    private val dir: File
        get() = dirRef ?: run {
            val ctx = appCtx
            val base = runCatching {
                @Suppress("DEPRECATION")
                ctx?.getExternalFilesDir("Music")
            }.getOrNull() ?: ctx?.filesDir ?: File("/data/local/tmp")
            File(base, "").apply { runCatching { mkdirs() } }.also { dirRef = it }
        }

    /**
     * 启动期**不在主线程**做这两件事：
     * - `getExternalFilesDir` 要走 StorageManager 的跨进程查询，SD 卡慢或刚挂载时
     *   能阻塞几百毫秒，是冷启动黑屏的主要来源之一；
     * - `loadIndex` 是一次磁盘读 + JSON 解析。
     *
     * 挪到 IO 线程后，主线程只存一个 context 就返回。谁先用到目录谁就等这一次
     * `dir` 求值，而那时通常已经在后台线程里了（下载、扫描都跑在 IO 上）。
     */
    fun init(context: Context) {
        appCtx = context.applicationContext
        scope.launch {
            runCatching { dir }   // 建目录
            loadIndex()
        }
    }

    fun musicDir(): File = dir

    /** 记录一首歌的元信息，供本地列表显示歌手 / 封面 */
    fun putIndex(song: Song) {
        synchronized(index) {
            index[song.id] = song
            saveIndex()
        }
    }

    fun removeIndex(id: String) {
        synchronized(index) {
            index.remove(id)
            saveIndex()
        }
    }

    /**
     * 一次遍历同时产出「曲目列表」和「存储统计」。
     *
     * 原先是 scan() 先扫一遍找 .lrc 集合、再扫一遍找音频，界面渲染时又单独
     * 扫了两遍算容量 —— 四遍 listFiles。歌多了以后每次切 Tab 都在主线程上
     * 多花几十毫秒。这里合成一遍，顺便把统计一起算出来。
     */
    fun snapshot(): LibrarySnapshot {
        val empty = LibrarySnapshot(emptyList(), StorageStat(0, 0, 0, 0, 0, 0))
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return empty

        return runCatching { buildSnapshot(files) }.getOrDefault(empty)
    }

    private fun buildSnapshot(files: Array<File>): LibrarySnapshot {
        // 先收 lrc 文件名，因为音频名要先查有没有配套歌词
        val lrcSet = HashSet<String>(files.size)
        var lrcBytes = 0L
        var lrcCount = 0
        var otherBytes = 0L

        for (f in files) {
            if (!f.isFile) continue
            val name = f.name
            when {
                name.endsWith(".lrc", true) -> {
                    lrcSet.add(f.nameWithoutExtension)
                    lrcBytes += f.length()
                    lrcCount++
                }
                f.extension.lowercase() !in AUDIO_EXT -> otherBytes += f.length()
            }
        }

        val result = ArrayList<LocalTrack>()
        var musicBytes = 0L

        for (f in files) {
            if (!f.isFile) continue
            val ext = f.extension.lowercase()
            if (ext !in AUDIO_EXT) continue
            val size = f.length()
            if (size <= 0) continue

            val id = FileName.idOf(f.name) ?: continue
            val meta = synchronized(index) { index[id] }
            val title = meta?.title?.ifBlank { null } ?: FileName.titleOf(f.name)
            val artist = meta?.author.orEmpty().ifBlank { "未知歌手" }

            val lrcName = f.nameWithoutExtension
            val lrcFile = if (lrcSet.contains(lrcName)) File(dir, "$lrcName.lrc") else null

            musicBytes += size
            result.add(
                LocalTrack(
                    id = id,
                    title = title,
                    artist = artist,
                    audioPath = f.absolutePath,
                    audioSize = size,
                    lrcPath = lrcFile?.absolutePath,
                    ext = ext,
                    picUrl = meta?.pic.orEmpty()
                )
            )
        }

        val tracks = result.sortedByDescending { File(it.audioPath).lastModified() }
        val usable = runCatching { dir.usableSpace }.getOrDefault(0L)
        return LibrarySnapshot(
            tracks = tracks,
            stat = StorageStat(
                musicBytes = musicBytes,
                lrcBytes = lrcBytes,
                totalBytes = usable + musicBytes + lrcBytes + otherBytes,
                otherBytes = otherBytes,
                audioCount = tracks.size,
                lrcCount = lrcCount
            )
        )
    }

    /** 只要曲目列表时用这个（内部已走一次遍历） */
    fun scan(): List<LocalTrack> = snapshot().tracks

    /**
     * 一次目录扫描，把界面要的数字全算出来。
     *
     * 为什么不用 `usedBytes()` + `lrcCount()` + `audioCount()` 各扫一遍：
     * 那是三次 `listFiles()`，歌多了以后每次切 Tab 都要多花几十毫秒，
     * 而且都是在主线程上（界面渲染时调用）。合成一次遍历就够了。
     */
    fun stats(): StorageStat {
        val files = runCatching { dir.listFiles() }.getOrNull()
            ?: return StorageStat(0, 0, 0, 0, 0, 0)

        var music = 0L
        var lrc = 0L
        var other = 0L
        var audioN = 0
        var lrcN = 0

        for (f in files) {
            if (!f.isFile) continue
            val len = f.length()
            val name = f.name
            when {
                name.endsWith(".lrc", true) -> {
                    lrc += len
                    lrcN++
                }
                f.extension.lowercase() in AUDIO_EXT -> {
                    music += len
                    audioN++
                }
                else -> other += len       // .index.json、.part 临时文件等
            }
        }

        val usable = runCatching { dir.usableSpace }.getOrDefault(0L)
        return StorageStat(
            musicBytes = music,
            lrcBytes = lrc,
            totalBytes = usable + music + lrc + other,
            otherBytes = other,
            audioCount = audioN,
            lrcCount = lrcN
        )
    }

    /** 已用空间（字节），含索引与临时文件 */
    fun usedBytes(): Long = stats().let { it.musicBytes + it.lrcBytes + it.otherBytes }

    /** 歌词文件数量 */
    fun lrcCount(): Int = stats().lrcCount

    /** 音频文件数量 */
    fun audioCount(): Int = stats().audioCount

    fun delete(track: LocalTrack): Boolean {
        val okAudio = runCatching { File(track.audioPath).delete() }.getOrDefault(false)
        track.lrcPath?.let { runCatching { File(it).delete() } }
        removeIndex(track.id)
        return okAudio
    }

    fun totalSpaceBytes(): Long = stats().totalBytes

    // ---------------- 内部 ----------------

    private fun indexFile() = File(dir, ".index.json")

    private fun loadIndex() {
        try {
            val f = indexFile()
            if (!f.exists() || f.length() == 0L) return
            val text = f.readText()
            if (text.isBlank()) return

            val clean = HashMap<String, Song>()

            // 新格式：JSON 数组。元素类型用 Array<Song>::class.java 显式给出，
            // 不依赖泛型签名，R8 怎么改都不会解析成 LinkedTreeMap。
            val arr = runCatching {
                gson.fromJson<Array<Song>>(text, Array<Song>::class.java)
            }.getOrNull()

            if (arr != null) {
                for (s in arr) {
                    if (s is Song && s.id.isNotBlank()) clean[s.id] = s
                }
            } else {
                // 旧格式（1.0.3 及之前的 JSON 对象）：按 Map 读，逐个挑出真正的 Song
                val old = runCatching {
                    gson.fromJson<Map<*, *>>(text, mapType)
                }.getOrNull()
                old?.forEach { (k, v) -> if (k is String && v is Song) clean[k] = v }
            }

            if (clean.isEmpty()) return
            synchronized(index) {
                index.clear()
                index.putAll(clean)
            }
        } catch (e: Exception) {
            // 索引损坏不影响主流程，忽略
        }
    }

    private fun saveIndex() {
        try {
            // 统一写数组，下一次读取走「不需要泛型签名」的那条路
            val list = synchronized(index) { index.values.toList() }
            indexFile().writeText(gson.toJson(list))
        } catch (e: Exception) {
            // 写失败忽略
        }
    }
}
