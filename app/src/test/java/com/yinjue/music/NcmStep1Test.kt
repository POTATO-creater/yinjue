package com.yinjue.music

import com.yinjue.music.data.model.QrCheck
import com.yinjue.music.data.remote.NcmClient
import com.yinjue.music.data.remote.NcmParsers
import com.yinjue.music.util.AudioQualityStore
import com.yinjue.music.util.AuthCookieStore
import com.yinjue.music.util.LyricParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 第一步 8 项功能的纯解析与持久化回归测试 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class NcmStep1Test {

    @Test
    fun parseSuggestions() {
        val json = """{"result":{"songs":[{"name":"海阔天空","artists":[{"name":"Beyond"}]},
            |{"name":"海阔天空","artists":[{"name":"Beyond"}]}],"artists":[{"name":"海阔天空乐队"}]}}""".trimMargin()
        val list = NcmParsers.suggestions(json)
        assertEquals(listOf("海阔天空 - Beyond", "海阔天空乐队"), list)
    }

    @Test
    fun parseHotWords() {
        val json = """{"code":200,"data":[{"searchWord":"年度报告"},{"searchWord":"晴天"}]}"""
        assertEquals(listOf("年度报告", "晴天"), NcmParsers.hotWords(json))
    }

    @Test
    fun parseSearchHitsByType() {
        val json = """{"result":{
            |"songs":[{"id":1357,"name":"海阔天空","artists":[{"name":"Beyond"}],"album":{"picUrl":"https://p"}}],
            |"albums":[{"id":42,"name":"专辑","artist":{"name":"Beyond"},"picUrl":"https://a"}],
            |"artists":[{"id":11127,"name":"Beyond","picUrl":"https://ar"}],
            |"playlists":[{"id":3778678,"name":"热歌榜","creator":{"nickname":"网易云"},"coverImgUrl":"https://pl"}],
            |"djRadios":[{"id":99,"name":"电台","dj":{"nickname":"主播"},"picUrl":"https://dj"}]
            |}}""".trimMargin()
        assertEquals("song", NcmParsers.hits(json, 1).first().kind)
        assertEquals("album", NcmParsers.hits(json, 10).first().kind)
        assertEquals("artist", NcmParsers.hits(json, 100).first().kind)
        assertEquals("playlist", NcmParsers.hits(json, 1000).first().kind)
        assertEquals("radio", NcmParsers.hits(json, 1009).first().kind)
        assertEquals("Beyond", NcmParsers.hits(json, 1).first().subtitle)
    }

    @Test
    fun parseCommentsHotFirstAndDedup() {
        val json = """{"hotComments":[{"commentId":"1","user":{"nickname":"热评用户"},
            |"content":{"content":"好好听"},"time":1700000000000,"likedCount":88}],
            |"comments":[{"commentId":"1","user":{"nickname":"热评用户"},
            |"content":{"content":"好好听"},"time":1700000000000,"likedCount":88},
            |{"commentId":"2","user":{"nickname":"路人"},"content":{"content":"打卡"},"likedCount":0}]}""".trimMargin()
        val list = NcmParsers.comments(json)
        assertEquals(2, list.size)
        assertTrue(list[0].isHot)
        assertEquals("热评用户", list[0].author)
        assertEquals("好好听", list[0].content)
        assertFalse(list[1].isHot)
    }

    @Test
    fun parseLyricBundleAndMergeTranslation() {
        val json = """{"lrc":{"lyric":"[00:01.00]Hello\n[00:02.00]World"},
            |"tlyric":{"lyric":"[00:01.00]你好\n[00:02.05]世界"}}""".trimMargin()
        val bundle = NcmParsers.lyricBundle(json)
        val merged = LyricParser.mergeTranslation(LyricParser.parse(bundle.original), bundle.translation)
        assertEquals(2, merged.size)
        assertEquals("你好", merged[0].translation)
        assertEquals("世界", merged[1].translation)
        assertEquals("Hello", merged[0].text)
    }

    @Test
    fun qrCheckStates() {
        assertTrue(QrCheck(801, "等待扫码").pending)
        assertTrue(QrCheck(802, "已扫码").pending)
        assertTrue(QrCheck(800, "过期").expired)
        assertTrue(QrCheck(803, "成功", "MUSIC_U=abc").success)
        assertFalse(QrCheck(803, "无 cookie").success)
    }

    @Test
    fun cookieAndQualityPersistence() {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(AuthCookieStore.isLoggedIn(ctx))
        AuthCookieStore.save(ctx, "MUSIC_U=token123; NMTID=abc", "音掘用户", "42")
        assertTrue(AuthCookieStore.isLoggedIn(ctx))
        assertEquals("音掘用户", AuthCookieStore.nickname(ctx))
        assertEquals("token123", AuthCookieStore.musicU(AuthCookieStore.cookie(ctx)))
        AuthCookieStore.clear(ctx)
        assertFalse(AuthCookieStore.isLoggedIn(ctx))

        assertEquals(AudioQualityStore.EXHIGH, AudioQualityStore.current(ctx))
        AudioQualityStore.set(ctx, AudioQualityStore.LOSSLESS)
        assertEquals("无损", AudioQualityStore.labelOf(ctx))
    }

    @Test
    fun urlBuilderEncodesParams() {
        val ctx = RuntimeEnvironment.getApplication()
        val url = NcmClient.url(ctx, "/search", mapOf("keywords" to "海阔天空", "type" to "1", "empty" to ""))
        assertTrue(url.contains("keywords=%E6%B5%B7%E9%98%94%E5%A4%A9%E7%A9%BA"))
        assertTrue(url.contains("type=1"))
        assertFalse(url.contains("empty="))
    }
}
