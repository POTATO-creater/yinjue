package com.yinjue.music.ui.podcast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yinjue.music.data.model.PodcastCategory
import com.yinjue.music.data.model.PodcastRadio
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.repo.MusicRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 播客页状态机：三级浏览。
 *
 * CATEGORY → 点分类 → RADIO → 点电台 → PROGRAM
 * 退回时从当前级 pop 回上一级，已加载的数据缓存在 state 里，不重复请求。
 */
data class PodcastUiState(
    val level: Int = PodcastViewModel.LEVEL_CATEGORY,
    val categories: List<PodcastCategory> = emptyList(),
    val radios: List<PodcastRadio> = emptyList(),
    val programs: List<Song> = emptyList(),
    val selectedCategory: PodcastCategory? = null,
    val selectedRadio: PodcastRadio? = null,
    val loading: Boolean = false,
    val categoriesLoaded: Boolean = false
)

class PodcastViewModel : ViewModel() {

    companion object {
        const val LEVEL_CATEGORY = 0
        const val LEVEL_RADIO = 1
        const val LEVEL_PROGRAM = 2
    }

    private val _state = MutableStateFlow(PodcastUiState())
    val state: StateFlow<PodcastUiState> = _state.asStateFlow()

    private var job: Job? = null

    /** 首次进入加载 19 个分类；已加载则不重复 */
    fun loadCategoriesIfNeeded() {
        if (_state.value.categoriesLoaded) return
        job?.cancel()
        _state.value = _state.value.copy(loading = true)
        job = viewModelScope.launch {
            val list = runCatching { MusicRepository.podcastCategories() }.getOrDefault(emptyList())
            _state.value = _state.value.copy(
                categories = list,
                loading = false,
                categoriesLoaded = true
            )
        }
    }

    /** 点分类：加载该分类的热门电台 */
    fun openCategory(category: PodcastCategory) {
        job?.cancel()
        _state.value = _state.value.copy(
            level = LEVEL_RADIO,
            selectedCategory = category,
            radios = emptyList(),
            loading = true
        )
        job = viewModelScope.launch {
            val list = runCatching { MusicRepository.podcastRadios(category.id) }
                .getOrDefault(emptyList())
            _state.value = _state.value.copy(radios = list, loading = false)
        }
    }

    /** 点电台：加载节目列表（节目直接转成可播放/下载的 Song） */
    fun openRadio(radio: PodcastRadio) {
        job?.cancel()
        _state.value = _state.value.copy(
            level = LEVEL_PROGRAM,
            selectedRadio = radio,
            programs = emptyList(),
            loading = true
        )
        job = viewModelScope.launch {
            val list = runCatching { MusicRepository.podcastProgramsOf(radio.id) }
                .getOrDefault(emptyList())
            _state.value = _state.value.copy(programs = list, loading = false)
        }
    }

    /** 返回上一级 */
    fun back() {
        val cur = _state.value
        val target = when (cur.level) {
            LEVEL_PROGRAM -> LEVEL_RADIO
            LEVEL_RADIO -> LEVEL_CATEGORY
            else -> LEVEL_CATEGORY
        }
        _state.value = cur.copy(level = target, loading = false)
    }
}
