package com.yinjue.music

import com.yinjue.music.data.remote.KuwoApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 酷我搜索/歌词响应解析回归 */
class KuwoApiParseTest {

    @Test
    fun parsesSearchList() {
        val json = """
            {"abslist":[
              {"MUSICRID":"MUSIC_228908","SONGNAME":"晴天","ARTIST":"周杰伦","ALBUM":"叶惠美","DURATION":"269"},
              {"DC_TARGETID":"12345","NAME":"晴天","ARTIST":"某人","ALBUM":"","DURATION":"200"},
              {"MUSICRID":"MUSIC_0","SONGNAME":"","ARTIST":"x"}
            ]}
        """.trimIndent()
        val hits = KuwoApi.parseSearch(json)
        assertEquals(2, hits.size)
        assertEquals("228908", hits[0].rid)
        assertEquals("晴天", hits[0].name)
        assertEquals("周杰伦", hits[0].artist)
        assertEquals(269, hits[0].durationSec)
        assertEquals("12345", hits[1].rid)
    }

    @Test
    fun toleratesBrokenJson() {
        assertTrue(KuwoApi.parseSearch("not json").isEmpty())
    }

    @Test
    fun parsesLyricToLrc() {
        val json = """
            {"data":{"lrclist":[
              {"lineLyric":"晴天 - 周杰伦","time":"0.0"},
              {"lineLyric":"词：周杰伦","time":"2.25"}
            ]}}
        """.trimIndent()
        val lrc = KuwoApi.parseLyric(json)
        assertTrue(lrc!!.contains("[00:00.00]晴天 - 周杰伦"))
        assertTrue(lrc.contains("[00:02.25]词：周杰伦"))
    }

    @Test
    fun emptyLyricReturnsNull() {
        assertNull(KuwoApi.parseLyric("""{"data":{"lrclist":[]}}"""))
        assertNull(KuwoApi.parseLyric("oops"))
    }
}
