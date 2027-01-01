package com.yinjue.music

import com.yinjue.music.util.TagWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** ID3v2.3 标签写入回归：结构正确、重复写入不叠加、音频数据不丢 */
class TagWriterTest {

    private val meta = TagWriter.Meta(
        title = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        lyric = "[00:00.00]晴天 - 周杰伦",
        cover = byteArrayOf(1, 2, 3, 4, 5),
        coverMime = "image/jpeg"
    )

    @Test
    fun headerAndSizeAreValid() {
        val tag = TagWriter.buildTag(meta)
        assertEquals('I'.code.toByte(), tag[0])
        assertEquals('D'.code.toByte(), tag[1])
        assertEquals('3'.code.toByte(), tag[2])
        assertEquals(3, tag[3].toInt())
        assertEquals(0, tag[4].toInt())
        // 同步安全大小 = 总长 - 10
        val size = ((tag[6].toInt() and 0x7F) shl 21) or ((tag[7].toInt() and 0x7F) shl 14) or
            ((tag[8].toInt() and 0x7F) shl 7) or (tag[9].toInt() and 0x7F)
        assertEquals(tag.size - 10, size)
        assertEquals(tag.size, TagWriter.audioOffset(tag))
    }

    @Test
    fun framesContainTitleArtistLyricAndCover() {
        val tag = TagWriter.buildTag(meta)
        val ids = frameIds(tag)
        assertEquals(listOf("TIT2", "TPE1", "TALB", "USLT", "APIC"), ids)

        val tit2 = frameBody(tag, "TIT2")
        assertEquals(1, tit2[0].toInt()) // UTF-16
        val text = String(tit2, 3, tit2.size - 3 - 2, Charsets.UTF_16LE)
        assertEquals("晴天", text)

        val apic = frameBody(tag, "APIC")
        assertTrue(String(apic, 1, 10, Charsets.ISO_8859_1).startsWith("image/jpeg"))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), apic.copyOfRange(apic.size - 5, apic.size))
    }

    @Test
    fun noCoverOrLyricStillBuildsTextFrames() {
        val tag = TagWriter.buildTag(TagWriter.Meta(title = "A", artist = "B"))
        assertEquals(listOf("TIT2", "TPE1"), frameIds(tag))
    }

    @Test
    fun audioOffsetHandlesMissingTag() {
        assertEquals(0, TagWriter.audioOffset("plain audio".toByteArray()))
        assertEquals(0, TagWriter.audioOffset(ByteArray(0)))
    }

    @Test
    fun writeMp3ReplacesOldTagAndKeepsAudio() {
        val dir = createTempDir()
        val file = File(dir, "晴天@1.mp3")
        val audio = "AUDIO-DATA-1234567890".toByteArray()
        // 先造一个「已带有旧标签」的 mp3
        file.writeBytes(TagWriter.buildTag(TagWriter.Meta(title = "旧标题", artist = "旧歌手")) + audio)

        assertTrue(TagWriter.writeMp3(file, meta))
        val bytes = file.readBytes()
        val offset = TagWriter.audioOffset(bytes)
        assertArrayEquals(audio, bytes.copyOfRange(offset, bytes.size))
        assertEquals(listOf("TIT2", "TPE1", "TALB", "USLT", "APIC"), frameIds(bytes))

        // 再写一次，标签不叠加、音频仍完好
        assertTrue(TagWriter.writeMp3(file, TagWriter.Meta(title = "新标题", artist = "周杰伦")))
        val again = file.readBytes()
        assertEquals(listOf("TIT2", "TPE1"), frameIds(again))
        assertArrayEquals(audio, again.copyOfRange(TagWriter.audioOffset(again), again.size))
    }

    @Test
    fun skipsNonMp3() {
        val dir = createTempDir()
        val file = File(dir, "a.flac")
        file.writeBytes("x".toByteArray())
        assertFalse(TagWriter.writeMp3(file, meta))
    }

    // ---------------- 测试用解析 ----------------

    private fun tagEnd(tag: ByteArray): Int =
        10 + (((tag[6].toInt() and 0x7F) shl 21) or ((tag[7].toInt() and 0x7F) shl 14) or
            ((tag[8].toInt() and 0x7F) shl 7) or (tag[9].toInt() and 0x7F))

    private fun frameIds(tag: ByteArray): List<String> {
        val out = ArrayList<String>()
        var p = 10
        val end = tagEnd(tag)
        while (p + 10 <= end) {
            val id = String(tag, p, 4, Charsets.ISO_8859_1)
            val size = ((tag[p + 4].toInt() and 0xFF) shl 24) or ((tag[p + 5].toInt() and 0xFF) shl 16) or
                ((tag[p + 6].toInt() and 0xFF) shl 8) or (tag[p + 7].toInt() and 0xFF)
            out += id
            p += 10 + size
        }
        return out
    }

    private fun frameBody(tag: ByteArray, want: String): ByteArray {
        var p = 10
        val end = tagEnd(tag)
        while (p + 10 <= end) {
            val id = String(tag, p, 4, Charsets.ISO_8859_1)
            val size = ((tag[p + 4].toInt() and 0xFF) shl 24) or ((tag[p + 5].toInt() and 0xFF) shl 16) or
                ((tag[p + 6].toInt() and 0xFF) shl 8) or (tag[p + 7].toInt() and 0xFF)
            if (id == want) return tag.copyOfRange(p + 10, p + 10 + size)
            p += 10 + size
        }
        error("frame $want not found")
    }
}
