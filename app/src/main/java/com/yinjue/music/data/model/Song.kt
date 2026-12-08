package com.yinjue.music.data.model

/**
 * 一首歌。
 *
 * 接口返回的 url / pic / lrc 是**已经带好 auth 的完整链接**，
 * 所以客户端不需要自己算签名就能直接播放、取封面、取歌词。
 */
data class Song(
    val title: String = "",
    val author: String = "",
    val url: String = "",
    val pic: String = "",
    val lrc: String = "",
    val server: String = "netease",
    val id: String = ""
) {
    val displayTitle: String get() = title.ifBlank { "未知歌曲" }

    val displayAuthor: String get() = author.ifBlank { "未知歌手" }

    /** 唯一标识，用于下载去重、收藏判断 */
    val key: String get() = "$server:$id"

    fun hasPlayUrl(): Boolean = url.isNotBlank()
}
