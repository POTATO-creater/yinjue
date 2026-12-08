package com.yinjue.music.data.local

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.yinjue.music.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 收藏与最近播放。
 * 数据量很小（几十~几百条），用 SharedPreferences 存 JSON 就够了，
 * 不引 Room —— Room 会带来注解处理器和额外体积，这里不划算。
 *
 * 启动性能：`getSharedPreferences` 是同步磁盘 IO（首次要读文件 + 解析 XML），
 * 加上 Gson 解析，放在 Application.onCreate 里会直接推迟首帧。
 * 所以改成后台加载，UI 用 StateFlow 观察，数据到了列表自然刷新。
 */
object SongStore {

    private const val PREFS_NAME = "yinjue_songs"
    private const val KEY_FAV = "favorites"
    private const val KEY_RECENT = "recent"
    private const val MAX_RECENT = 50
    private const val MAX_FAV = 500

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val gson = Gson()

    @Volatile
    private var prefsRef: SharedPreferences? = null

    private val _favorites = MutableStateFlow<List<Song>>(emptyList())
    val favorites: StateFlow<List<Song>> = _favorites

    private val _recent = MutableStateFlow<List<Song>>(emptyList())
    val recent: StateFlow<List<Song>> = _recent

    fun init(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val p = runCatching {
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return@launch
            prefsRef = p
            _favorites.value = read(p, KEY_FAV)
            _recent.value = read(p, KEY_RECENT)
        }
    }

    fun isFavorite(song: Song): Boolean =
        _favorites.value.any { it.key == song.key }

    /**
     * 切换收藏状态。
     * @return true 表示收藏成功，false 表示取消收藏
     */
    fun toggleFavorite(song: Song): Boolean {
        val current = _favorites.value.toMutableList()
        val existed = current.any { it.key == song.key }
        if (existed) {
            current.removeAll { it.key == song.key }
        } else {
            current.add(0, song)
            if (current.size > MAX_FAV) current.subList(MAX_FAV, current.size).clear()
        }
        _favorites.value = current
        write(KEY_FAV, current)
        return !existed
    }

    fun addRecent(song: Song) {
        val current = _recent.value.toMutableList()
        current.removeAll { it.key == song.key }
        current.add(0, song)
        if (current.size > MAX_RECENT) current.subList(MAX_RECENT, current.size).clear()
        _recent.value = current
        write(KEY_RECENT, current)
    }

    fun clearRecent() {
        _recent.value = emptyList()
        write(KEY_RECENT, emptyList())
    }

    // ---------------- 内部 ----------------

    private fun read(p: SharedPreferences, key: String): List<Song> {
        return try {
            val raw = p.getString(key, null) ?: return emptyList()
            // 用 Array<Song>::class.java 而不是 TypeToken 匿名子类。
            // 前者在运行时就是 Song[]，元素类型是**真实 Class 对象**，Gson 不需要
            // 读泛型签名；后者完全依赖 Signature 属性，一旦被 R8 合并掉签名，
            // Gson 会静默返回 List<LinkedTreeMap>，之后一取字段就 ClassCastException。
            // 这是「debug 正常、release 闪退」的经典成因，用数组从根上绕开。
            val arr: Array<Song> = gson.fromJson(raw, Array<Song>::class.java) ?: return emptyList()
            arr.filterIsInstance<Song>()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 写盘。
     *
     * 若后台初始化还没完成（prefsRef 为空），就在 IO 线程补取一次 —— 不能直接丢弃，
     * 否则用户恰好在启动后几十毫秒内点收藏，这次收藏就没了。
     * 第二次 getSharedPreferences 走系统缓存，几乎零开销。
     */
    private fun write(key: String, list: List<Song>) {
        val json = gson.toJson(list)
        val ready = prefsRef
        if (ready != null) {
            ready.edit().putString(key, json).apply()
            return
        }
        val ctx = com.yinjue.music.App.instance
        scope.launch {
            val p = runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return@launch
            prefsRef = p
            p.edit().putString(key, json).apply()
        }
    }
}
