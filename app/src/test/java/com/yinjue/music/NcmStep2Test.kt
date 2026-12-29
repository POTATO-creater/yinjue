package com.yinjue.music

import com.yinjue.music.data.remote.BackupMusicParser
import com.yinjue.music.data.remote.NcmSongMapper
import com.yinjue.music.data.remote.NcmUserApi
import com.yinjue.music.data.repo.NcmBrowseRepository
import com.yinjue.music.ui.ncm.OnlineHubActivity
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

/** 第二步（账号与内容发现）回归测试 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class NcmStep2Test {

    private val dailySample = """{"code":200,"data":{"dailySongs":[
        {"id":1357375695,"name":"海阔天空","ar":[{"name":"Beyond"}],"al":{"picUrl":"https://p/1"}},
        {"id":1372188635,"name":"光辉岁月","artists":[{"name":"Beyond"}],"album":{"picUrl":"https://p/2"}}
    ]}}"""

    @Test
    fun parseDailySongsWithBothFieldStyles() {
        val songs = NcmSongMapper.parseArray(dailySample, "data", "dailySongs")
        assertEquals(2, songs.size)
        assertEquals("海阔天空", songs[0].title)
        assertEquals("Beyond", songs[0].author)
        assertEquals("https://p/1", songs[0].pic)
        assertTrue(BackupMusicParser.isLyricRef(songs[0].lrc))
        assertEquals("光辉岁月", songs[1].title)
        assertEquals("https://p/2", songs[1].pic)
    }

    @Test
    fun parseTopListAndRank() {
        val json = """{"code":200,"list":[
            {"id":19723756,"name":"飙升榜","updateFrequency":"刚刚更新"},
            {"id":3778678,"name":"热歌榜","description":"热门"}
        ]}"""
        val items = com.yinjue.music.data.remote.NcmParsers.ranks(json)
        assertEquals(listOf("19723756" to "飙升榜", "3778678" to "热歌榜"), items.map { it.id to it.title })
        assertEquals("rank_tracks", items[0].kind)
        assertEquals("rank", NcmBrowseRepository.KIND_RANK)
        assertEquals("daily", NcmBrowseRepository.KIND_DAILY)
    }

    @Test
    fun writeOperationsRequireLogin() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(NcmUserApi.like(ctx, "1357375695", true))
        assertFalse(NcmUserApi.subscribePlaylist(ctx, "3778678", true))
    }

    @Test
    fun onlineHubOpens() {
        val activity = Robolectric.buildActivity(OnlineHubActivity::class.java).setup().get()
        assertEquals(10, activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rv_entries).adapter?.itemCount)
    }
}
