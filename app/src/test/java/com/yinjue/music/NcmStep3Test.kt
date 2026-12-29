package com.yinjue.music

import com.yinjue.music.data.remote.NcmExtraApi
import com.yinjue.music.data.remote.NcmSongMapper
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.ui.ncm.OnlineHubActivity
import com.yinjue.music.util.SearchHistoryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 第三步（个性化与搜索体验）回归测试 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class NcmStep3Test {

    @Test
    fun searchHistoryAddDedupeAndClear() {
        val ctx = RuntimeEnvironment.getApplication()
        SearchHistoryStore.clear(ctx)
        assertTrue(SearchHistoryStore.all(ctx).isEmpty())

        SearchHistoryStore.add(ctx, "海阔天空")
        SearchHistoryStore.add(ctx, "光辉岁月")
        SearchHistoryStore.add(ctx, "海阔天空")
        assertEquals(listOf("海阔天空", "光辉岁月"), SearchHistoryStore.all(ctx))

        SearchHistoryStore.remove(ctx, "海阔天空")
        assertEquals(listOf("光辉岁月"), SearchHistoryStore.all(ctx))

        SearchHistoryStore.clear(ctx)
        assertTrue(SearchHistoryStore.all(ctx).isEmpty())
    }

    @Test
    fun searchHistoryCapsAtTen() {
        val ctx = RuntimeEnvironment.getApplication()
        SearchHistoryStore.clear(ctx)
        repeat(13) { SearchHistoryStore.add(ctx, "关键词$it") }
        val all = SearchHistoryStore.all(ctx)
        assertEquals(10, all.size)
        assertEquals("关键词12", all.first())
    }

    @Test
    fun parseSimilarAndRecentSongs() {
        val json = """{"code":200,"songs":[
            {"id":100,"name":"相似A","ar":[{"name":"歌手甲"}],"al":{"picUrl":"https://p/a"}},
            {"id":101,"name":"相似B","artists":[{"name":"歌手乙"}],"album":{"picUrl":"https://p/b"}}
        ]}"""
        val songs = NcmSongMapper.parseArray(json, "songs")
        assertEquals(2, songs.size)
        assertEquals("相似A", songs[0].title)
        assertEquals("歌手甲", songs[0].author)
        assertEquals("101", songs[1].id)
        assertEquals("歌手乙", songs[1].author)
    }

    @Test
    fun browseKindsAreRegistered() {
        assertEquals("similar", NcmBrowseRepository.KIND_SIMILAR)
        assertEquals("recent", NcmBrowseRepository.KIND_RECENT)
        assertEquals("user_record", NcmBrowseRepository.KIND_USER_RECORD)
        assertEquals("highquality", NcmBrowseRepository.KIND_HIGHQUALITY)
        assertEquals("highquality_list", NcmBrowseRepository.KIND_HIGHQUALITY_LIST)
        assertEquals("new_albums", NcmBrowseRepository.KIND_NEW_ALBUMS)
    }

    @Test
    fun scrobbleRequiresLogin() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(NcmExtraApi.scrobble(ctx, "100", 45))
    }

    @Test
    fun onlineHubShowsAllEntries() {
        val activity = Robolectric.buildActivity(OnlineHubActivity::class.java).setup().get()
        assertEquals(10, activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rv_entries).adapter?.itemCount)
    }
}
