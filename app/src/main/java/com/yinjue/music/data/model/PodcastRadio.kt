package com.yinjue.music.data.model

/**
 * 播客电台：来自 /dj/radio/hot?cateId=，是某个分类下的节目集合。
 * 点进电台后调 /dj/program?rid= 拿节目列表（节目转成 Song 直接播放/下载）。
 */
data class PodcastRadio(
    val id: String = "",
    val name: String = "",
    val pic: String = "",
    val desc: String = "",
    val programCount: Int = 0
) {
    val displayName: String get() = name.ifBlank { "未命名电台" }
    val programCountText: String get() = "$programCount 期节目"
}
