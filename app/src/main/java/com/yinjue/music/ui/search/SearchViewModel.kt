package com.yinjue.music.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.repo.MusicRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchUiState(
    val loading: Boolean = false,
    val songs: List<Song> = emptyList(),
    val searched: Boolean = false,
    val failed: Boolean = false
)

class SearchViewModel : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    var server: String = "netease"
        private set

    private var job: Job? = null

    fun setServer(server: String) {
        this.server = server
    }

    fun search(keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return

        job?.cancel()
        _state.value = _state.value.copy(loading = true, failed = false)

        job = viewModelScope.launch {
            val result = runCatching { MusicRepository.search(server, kw) }.getOrNull()
            if (result == null) {
                _state.value = SearchUiState(loading = false, searched = true, failed = true)
            } else {
                _state.value = SearchUiState(
                    loading = false,
                    songs = result,
                    searched = true,
                    failed = false
                )
            }
        }
    }
}
