package com.yinjue.music.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.PlaylistLoadResult
import com.yinjue.music.data.repo.MusicRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 歌单详情页状态 */
data class PlaylistUiState(
    val playlist: MyPlaylist? = null,
    val loading: Boolean = false
)

/**
 * 歌单详情页 ViewModel。
 *
 * 首次进入直接展示本地缓存的歌单（打开即见，不等网络）；
 * 点「刷新」才联网重新拉一次曲目并覆盖缓存。刷新失败保留旧内容，不清空列表。
 */
class PlaylistViewModel : ViewModel() {

    private val _state = MutableStateFlow(
        PlaylistUiState(playlist = MusicRepository.myPlaylist.value)
    )
    val state: StateFlow<PlaylistUiState> = _state

    /** 刷新结果提示：true=成功，false=失败 */
    private val _refreshResult = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val refreshResult: SharedFlow<Boolean> = _refreshResult

    /** 更换歌单成功后由弹窗回调直接替换界面内容 */
    fun adopt(playlist: MyPlaylist) {
        _state.value = PlaylistUiState(playlist = playlist)
    }

    fun refresh() {
        val id = MusicRepository.myPlaylist.value?.id ?: return
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            val result = runCatching { MusicRepository.playlist(id) }
                .getOrDefault(PlaylistLoadResult.NetworkError)
            when (result) {
                is PlaylistLoadResult.Ok -> {
                    MusicRepository.saveMyPlaylist(result.playlist)
                    _state.value = PlaylistUiState(playlist = result.playlist)
                    _refreshResult.tryEmit(true)
                }
                else -> {
                    _state.value = _state.value.copy(loading = false)
                    _refreshResult.tryEmit(false)
                }
            }
        }
    }
}
