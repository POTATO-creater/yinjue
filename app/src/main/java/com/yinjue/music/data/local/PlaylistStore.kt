package com.yinjue.music.data.local

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.MyPlaylistMeta
import com.yinjue.music.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 「我的歌单」的本地持久化。
 *
 * 与 [SongStore] 同一套策略：
 * - 用 SharedPreferences 存 JSON，不引 Room（单歌单数据量很小，不值得加注解处理器和体积）；
 * - `getSharedPreferences` 是同步磁盘 IO，放在后台初始化，UI 用 StateFlow 观察；
 * - 曲目用 `Array<Song>::class.java` 反序列化而非 TypeToken 匿名子类，
 *   运行时元素类型是真实 Class 对象，不依赖泛型 Signature，规避 R8 下 release 专属解析失败。
 *
 * 元信息与曲目分两个 key 存：元信息是小对象，曲目是数组，
 * 这样两个类型都能被 Gson 稳定还原。
 */
object PlaylistStore {

    private const val PREFS_NAME = "yinjue_playlist"
    private const val KEY_META = "meta"
    private const val KEY_SONGS = "songs"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    @Volatile
    private var prefsRef: SharedPreferences? = null

    private val _myPlaylist = MutableStateFlow<MyPlaylist?>(null)
    val myPlaylist: StateFlow<MyPlaylist?> = _myPlaylist

    fun init(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val p = runCatching {
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return@launch
            prefsRef = p
            _myPlaylist.value = read(p)
        }
    }

    fun save(playlist: MyPlaylist) {
        val meta = MyPlaylistMeta(
            id = playlist.id,
            name = playlist.name,
            trackCount = playlist.trackCount,
            coverUrl = playlist.coverUrl
        )
        val metaJson = gson.toJson(meta)
        val songsJson = gson.toJson(playlist.songs)
        _myPlaylist.value = playlist
        write { putString(KEY_META, metaJson).putString(KEY_SONGS, songsJson) }
    }

    fun clear() {
        _myPlaylist.value = null
        write { remove(KEY_META).remove(KEY_SONGS) }
    }

    // ---------------- 内部 ----------------

    private fun read(p: SharedPreferences): MyPlaylist? {
        return try {
            val metaRaw = p.getString(KEY_META, null) ?: return null
            val songsRaw = p.getString(KEY_SONGS, null) ?: return null
            val meta = gson.fromJson(metaRaw, MyPlaylistMeta::class.java) ?: return null
            if (meta.id.isBlank()) return null
            val arr: Array<Song> = gson.fromJson(songsRaw, Array<Song>::class.java) ?: return null
            MyPlaylist(
                id = meta.id,
                name = meta.name,
                trackCount = meta.trackCount,
                coverUrl = meta.coverUrl,
                songs = arr.filterIsInstance<Song>()
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 后台初始化未完成时的兜底：补取一次 SharedPreferences，绝不丢这次写入 */
    private fun write(block: SharedPreferences.Editor.() -> SharedPreferences.Editor) {
        val ready = prefsRef
        if (ready != null) {
            ready.edit().block().apply()
            return
        }
        val ctx = com.yinjue.music.App.instance
        scope.launch {
            val p = runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return@launch
            prefsRef = p
            p.edit().block().apply()
        }
    }
}
