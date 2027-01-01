package com.yinjue.music

import com.yinjue.music.data.remote.MiguApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 咪咕解析回归：异或解密向量、明文透传、URL 提取、搜索结构解析 */
class MiguApiTest {

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun decryptsRealVector() {
        // 截取自真实响应前 80 字节（\xab\xcd\x01 开头）
        val raw = hex("abcd011fa66e7cc1bfbb686b6c5b428256447e47666b96a07aa43a4e473bb8dd0606c917b3dcfedcfa787253ae8c86b3484ec947b0ae9fa57da486365f778b86837c8f6361854e878b8faa68ae5f738a")
        val plain = MiguApi.decrypt(raw)
        assertTrue(plain.startsWith("""{"code":"000000","info":"操作成功"""))
    }

    @Test
    fun plainJsonPassesThrough() {
        val json = """{"code":"000000","data":{"url":"https://a/b.mp3"}}"""
        assertEquals(json, MiguApi.decrypt(json.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun extractsListenUrl() {
        val ok = MiguApi.parseListenUrl("""{"code":"000000","data":{"url":"https://freetyst.nf.migu.cn/a.mp3"}}""")
        assertEquals("https://freetyst.nf.migu.cn/a.mp3", ok)
        assertNull(MiguApi.parseListenUrl("""{"data":{"url":""}}"""))
        assertNull(MiguApi.parseListenUrl("not json"))
    }

    @Test
    fun parsesSearchWithFormats() {
        val json = """
            {"code":"000000","songResultData":{"result":[
              {"contentId":"600902000006889366","copyrightId":"60054701923","name":"晴天",
               "singers":[{"name":"周杰伦"}],"lyricUrl":"https://d.musicapp.migu.cn/lrc",
               "rateFormats":[{"resourceType":"3","formatType":"LQ"},{"resourceType":"2","formatType":"HQ"}],
               "newRateFormats":[{"resourceType":"E","formatType":"SQ"},{"resourceType":"2","formatType":"HQ"}],
               "audioFormats":[{"resourceType":"2","formatType":"Z3D"}]}
            ]}}
        """.trimIndent()
        val hits = MiguApi.parseSearch(json)
        assertEquals(1, hits.size)
        val h = hits[0]
        assertEquals("600902000006889366", h.contentId)
        assertEquals("晴天", h.name)
        assertEquals("周杰伦", h.artist)
        assertEquals("https://d.musicapp.migu.cn/lrc", h.lyricUrl)
        // 去重且过滤 Z3D，保留 LQ / HQ / SQ 三种
        assertEquals(listOf("LQ", "HQ", "SQ"), h.formats.map { it.formatType })
    }

    @Test
    fun brokenJsonIsEmpty() {
        assertTrue(MiguApi.parseSearch("<html>").isEmpty())
    }
}
