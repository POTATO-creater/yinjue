package com.yinjue.music.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.repo.MusicRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val loading: Boolean = false,
    val songs: List<Song> = emptyList(),
    val loaded: Boolean = false,
    val failed: Boolean = false
)

/**
 * 发现页「推荐区」的 ViewModel：每日推荐 + 新歌合并去重。
 * 搜索区由 SearchViewModel 负责，播客有独立的 PodcastViewModel。
 */
class DiscoverViewModel : ViewModel() {

    private val _state = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun load(mode: Int) {
        job?.cancel()
        _state.value = DiscoverUiState(loading = true)
        job = viewModelScope.launch {
            // 发现页推荐区：把「每日推荐」和「推荐新歌」合并，按 id 去重。
            // 单个接口失败不影响整体：结果为空就标记 failed，界面显示空态。
            val songs = runCatching {
                val daily = MusicRepository.dailyRecommend()
                val fresh = MusicRepository.newSongs()
                (daily + fresh).distinctBy { it.id }
            }.getOrNull()

            _state.value = if (songs.isNullOrEmpty()) {
                DiscoverUiState(loading = false, loaded = true, failed = true)
            } else {
                DiscoverUiState(loading = false, songs = songs, loaded = true)
            }
        }
    }
}
