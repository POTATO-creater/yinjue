package com.yinjue.music.data.model

/** 下载状态 */
enum class DownloadState {
    QUEUED,       // 排队中
    DOWNLOADING,  // 下载中
    PAUSED,       // 已暂停
    DONE,         // 已完成
    FAILED        // 失败
}

/**
 * 一个下载任务。
 * audioDone / lrcDone 分开记录，因为音乐和歌词是两次下载。
 */
data class DownloadTask(
    val song: Song,
    val state: DownloadState = DownloadState.QUEUED,
    val progress: Int = 0,          // 0..100
    val downloaded: Long = 0L,      // 已下载字节
    val total: Long = 0L,           // 总字节，0 表示未知
    val speed: Long = 0L,           // 字节/秒
    val audioDone: Boolean = false,
    val lrcDone: Boolean = false,
    val audioPath: String = "",
    val lrcPath: String = "",
    val error: String? = null
) {
    val key: String get() = song.key

    /** 已下载大小（含歌词），用于列表展示 */
    val sizeText: String get() = when {
        total > 0 -> "${progress}%"
        else -> "--"
    }
}
