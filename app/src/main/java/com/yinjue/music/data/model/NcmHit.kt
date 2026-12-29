package com.yinjue.music.data.model

/**
 * 自建 API 通用内容条目：用于搜索建议、热搜、专辑/歌手/歌单/榜单等列表展示。
 * kind 决定点击行为：song 直接播放，其余进入对应的内容详情页。
 */
data class NcmHit(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val pic: String = "",
    val kind: String = "song"
)
