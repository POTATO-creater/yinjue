package com.yinjue.music.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.LocalTrack
import com.yinjue.music.data.local.StorageStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 本地库的数据源。
 *
 * 关键点：**目录只扫一遍**。
 * 曲目列表和存储用量都来自同一次 `FileStore.snapshot()`，界面只读结果。
 * 之前是界面在 render() 里直接调 listFiles 算容量 —— 那是主线程磁盘 IO，
 * 歌一多，切 Tab 和点选都会顿。
 */
class LibraryViewModel : ViewModel() {

    private val _tracks = MutableStateFlow<List<LocalTrack>>(emptyList())
    val tracks: StateFlow<List<LocalTrack>> = _tracks.asStateFlow()

    private val _stat = MutableStateFlow(StorageStat(0, 0, 0, 0, 0, 0))
    val stat: StateFlow<StorageStat> = _stat.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** 扫目录属于 IO 操作，别放主线程 */
    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            // snapshot 内部已经兜了一层，这里再兜一层：
            // viewModelScope 里未捕获的异常会直接抛到主线程，等于闪退。
            val snap = runCatching { withContext(Dispatchers.IO) { FileStore.snapshot() } }.getOrNull()
            _tracks.value = snap?.tracks ?: emptyList()
            _stat.value = snap?.stat ?: StorageStat(0, 0, 0, 0, 0, 0)
            _loading.value = false
        }
    }
}
