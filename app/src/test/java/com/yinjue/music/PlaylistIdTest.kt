package com.yinjue.music

import com.yinjue.music.util.PlaylistId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌单 ID 提取单测：纯数字、各种链接形态、非法输入 */
class PlaylistIdTest {

    @Test
    fun `纯数字ID直接返回`() {
        assertEquals("3778678", PlaylistId.extract("3778678"))
        assertEquals("3778678", PlaylistId.extract("  3778678  "))
        assertTrue(PlaylistId.isValid("3778678"))
    }

    @Test
    fun `从歌单链接提取ID`() {
        assertEquals("3778678", PlaylistId.extract("https://music.163.com/#/playlist?id=3778678"))
        assertEquals("3778678", PlaylistId.extract("https://music.163.com/playlist?id=3778678"))
        assertEquals("60131", PlaylistId.extract("https://music.163.com/playlist/60131/"))
        assertEquals("3778678", PlaylistId.extract("分享热歌榜 https://music.163.com/#/playlist?id=3778678 快听"))
    }

    @Test
    fun `空与无数字输入返回null`() {
        assertNull(PlaylistId.extract(""))
        assertNull(PlaylistId.extract("   "))
        assertNull(PlaylistId.extract("abc"))
        assertFalse(PlaylistId.isValid("abc"))
        assertNull(PlaylistId.extract("https://music.163.com/#/playlist?id=abc"))
        assertFalse(PlaylistId.isValid("https://music.163.com/#/playlist?id=abc"))
    }
}
