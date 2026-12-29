package com.yinjue.music.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.Song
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
        val current = MusicRepository.myPlaylist.value ?: return
        val id = current.id
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            val tracks: List<Song> = runCatching { MusicRepository.playlistTracks(id) }
                .getOrDefault(emptyList())
            if (tracks.isEmpty()) {
                _state.value = _state.value.copy(loading = false)
                _refreshResult.tryEmit(false)
                return@launch
            }
            val updated = current.copy(songs = tracks)
            MusicRepository.saveMyPlaylist(updated)
            _state.value = PlaylistUiState(playlist = updated)
            _refreshResult.tryEmit(true)
        }
    }
}
