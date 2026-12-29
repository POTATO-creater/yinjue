package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.NcmComment

/**
 * 评论接口：/comment/music、/comment/playlist、/comment/dj 结构一致，
 * 统一解析为 [NcmComment]，热门评论排前。
 */
object NcmCommentApi {

    enum class Target(val path: String, val param: String) {
        MUSIC("/comment/music", "id"),
        PLAYLIST("/comment/playlist", "id"),
        PROGRAM("/comment/dj", "id")
    }

    suspend fun load(context: Context, target: Target, id: String, limit: Int = 30): List<NcmComment> {
        if (id.isBlank()) return emptyList()
        val body = NcmClient.get(
            context,
            target.path,
            mapOf(target.param to id, "limit" to limit.toString())
        ) ?: return emptyList()
        return NcmParsers.comments(body)
    }
}
