package com.yinjue.music.data.model

/**
 * 播客分类：来自 /dj/catelist，网易云目前约 19 个（情感、音乐播客、有声书…）。
 *
 * 分类图标是网易云图片直链，用 Coil 异步加载，不打包进 App（符合「越小越好」）。
 */
data class PodcastCategory(
    val id: String = "",
    val name: String = "",
    val pic: String = ""
)
