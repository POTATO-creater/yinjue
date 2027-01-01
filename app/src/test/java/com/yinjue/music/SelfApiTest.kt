package com.yinjue.music

import com.yinjue.music.data.remote.SelfApi
import org.junit.Test

/** 自建 yinjue-api 响应解析（纯函数） */
class SelfApiTest {

    @Test
    fun parsesSearchItems() {
        val json = """{"ok":true,"data":{"query":"晴天","total":2,"items":[
            {"source":"kuwo","id":"228908","title":"晴天","artist":"周杰伦","album":"叶惠美","duration":269,"cover":"","qualities":["flac","mp3"]},
            {"source":"migu","id":"600575000","title":"晴天","artist":"周杰伦"},
            {"source":"","id":"","title":"脏数据"}
        ]}}"""
        val list = SelfApi.parseItems(json)
        check(list.size == 2) { "应解析出 2 条有效结果" }
        check(list[0].title == "晴天" && list[0].author == "周杰伦")
        check(list[0].server == "self" && list[0].id == "kuwo:228908") { "自建结果 id 应保留 源:id" }
        check(list[0].url.isEmpty()) { "自建搜索结果不带直链" }
    }

    @Test
    fun parsesChosenUrlAndRejectsNull() {
        val ok = """{"ok":true,"data":{"chosen":{"source":"kuwo","url":"https://example.com/a.flac"},"tried":[]}}"""
        check(SelfApi.parseChosenUrl(ok) == "https://example.com/a.flac")
        val none = """{"ok":true,"data":{"chosen":null,"tried":[]}}"""
        check(SelfApi.parseChosenUrl(none) == null)
        val fail = """{"ok":false,"error":{"code":"rate_limited","message":"busy"}}"""
        check(SelfApi.parseChosenUrl(fail) == null)
        check(SelfApi.parseLyric(fail) == null)
    }

    @Test
    fun parsesLyric() {
        val ok = """{"ok":true,"data":{"lrc":"[00:00.00]晴天\n[00:01.00]周杰伦","source":"kuwo","id":"1"}}"""
        check(SelfApi.parseLyric(ok)?.contains("晴天") == true)
    }
}
