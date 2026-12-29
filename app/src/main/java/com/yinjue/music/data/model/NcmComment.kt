package com.yinjue.music.data.model

/** 网易云评论条目（歌曲 / 歌单 / 电台节目共用） */
data class NcmComment(
    val id: String,
    val author: String,
    val avatar: String,
    val content: String,
    val timeText: String,
    val likedCount: Int,
    val isHot: Boolean = false
)
