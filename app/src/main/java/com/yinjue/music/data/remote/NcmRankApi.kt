package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.NcmHit

/**
 * 排行榜与歌手/专辑简介接口。
 * 榜单曲目直接用 /playlist/track/all（榜单 ID 即歌单 ID），避免 /top/list 偶发网关超时。
 */
object NcmRankApi {

    /** 官方榜单列表：/toplist → list[] */
    suspend fun toplist(context: Context): List<NcmHit> {
        val body = NcmClient.get(context, "/toplist") ?: return emptyList()
        return NcmParsers.ranks(body)
    }

    /** 歌手简介：/artists → artist.name / artist.briefDesc */
    suspend fun artistIntro(context: Context, id: String): Pair<String, String> {
        val body = NcmClient.get(context, "/artists", mapOf("id" to id)) ?: return "" to ""
        val a = obj(body)?.obj("artist") ?: return "" to ""
        return a.str("name") to a.str("briefDesc")
    }

    /** 专辑简介：/album → name / description / publishTime */
    suspend fun albumIntro(context: Context, id: String): Pair<String, String> {
        val body = NcmClient.get(context, "/album", mapOf("id" to id)) ?: return "" to ""
        val a = obj(body) ?: return "" to ""
        val desc = a.str("description").ifBlank { a.str("subTitle") }
        return a.str("name") to desc
    }
}
