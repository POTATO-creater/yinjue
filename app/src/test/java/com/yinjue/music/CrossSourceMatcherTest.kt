package com.yinjue.music

import com.yinjue.music.data.remote.CrossSourceMatcher
import com.yinjue.music.data.remote.KuwoApi
import com.yinjue.music.data.remote.MiguApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 跨平台换源匹配回归：挑对同名歌，不把不相干的歌配错 */
class CrossSourceMatcherTest {

    private fun hit(rid: String, name: String, artist: String) =
        KuwoApi.Hit(rid = rid, name = name, artist = artist, album = "", durationSec = 200)

    @Test
    fun picksSameTitleAndArtist() {
        val hits = listOf(
            hit("1", "天气预报", "周杰伦"),
            hit("2", "晴天 (Live)", "周杰伦"),
            hit("3", "晴天", "周杰伦")
        )
        val best = CrossSourceMatcher.pickBest(hits, "晴天", "周杰伦")
        assertEquals("3", best?.rid)
    }

    @Test
    fun toleratesLiveOrCoverSuffix() {
        val hits = listOf(hit("2", "晴天（现场版）", "周杰伦"))
        val best = CrossSourceMatcher.pickBest(hits, "晴天", "周杰伦")
        assertEquals("2", best?.rid)
    }

    @Test
    fun rejectsUnrelatedSong() {
        val hits = listOf(hit("9", "完全不一样的歌", "别的歌手"))
        assertNull(CrossSourceMatcher.pickBest(hits, "晴天", "周杰伦"))
    }

    @Test
    fun prefersMatchingArtistAmongSameTitle() {
        val hits = listOf(
            hit("a", "晴天", "翻唱歌手甲"),
            hit("b", "晴天", "周杰伦")
        )
        val best = CrossSourceMatcher.pickBest(hits, "晴天", "周杰伦")
        assertEquals("b", best?.rid)
    }

    @Test
    fun miguCandidatesUseSameMatching() {
        val hits = listOf(
            MiguApi.Hit("2", "2", "晴天", "翻唱歌手甲", emptyList()),
            MiguApi.Hit("1", "1", "晴天", "周杰伦", emptyList())
        )
        assertEquals("1", CrossSourceMatcher.pickBestMigu(hits, "晴天", "周杰伦")?.contentId)
        assertNull(CrossSourceMatcher.pickBestMigu(hits, "夜曲", "周杰伦"))
    }

    @Test
    fun normalizeStripsBracketsAndPunctuation() {
        assertEquals("晴天", CrossSourceMatcher.normalize("晴天（现场版）"))
        assertEquals("fans的time", CrossSourceMatcher.normalize("Fans 的 Time!"))
    }
}
