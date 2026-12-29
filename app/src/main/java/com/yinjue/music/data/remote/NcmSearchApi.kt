package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.NcmHit

/**
 * 自建 API 搜索增强：联想建议、热搜榜、全类型搜索（cloudsearch）。
 * 纯解析逻辑在 [NcmParsers]，这里只负责发请求。
 */
object NcmSearchApi {

    /** 搜索建议：/search/suggest → 歌名 + 歌手名，去重、最多 10 条 */
    suspend fun suggest(context: Context, keyword: String): List<String> {
        if (keyword.isBlank()) return emptyList()
        val body = NcmClient.get(context, "/search/suggest", mapOf("keywords" to keyword)) ?: return emptyList()
        return NcmParsers.suggestions(body)
    }

    /** 热搜榜：/search/hot/detail → searchWord 列表 */
    suspend fun hotSearch(context: Context): List<String> {
        val body = NcmClient.get(context, "/search/hot/detail") ?: return emptyList()
        return NcmParsers.hotWords(body)
    }

    /** 全类型搜索：type 1=单曲 10=专辑 100=歌手 1000=歌单 1009=播客 */
    suspend fun searchType(context: Context, keyword: String, type: Int): List<NcmHit> {
        if (keyword.isBlank()) return emptyList()
        val body = NcmClient.get(
            context,
            "/cloudsearch",
            mapOf("keywords" to keyword, "type" to type.toString(), "limit" to "30")
        ) ?: return emptyList()
        return NcmParsers.hits(body, type)
    }
}
