package com.yinjue.music.data.model

/**
 * 用户设置的「我的歌单」。
 *
 * 只保存一份（单歌单），来自网易云歌单详情接口 /playlist/detail。
 * 元信息和曲目分开存进 SharedPreferences（见 PlaylistStore）：
 * 元信息是小对象，曲目用 Song[] 数组反序列化 —— 与 SongStore 同一套
 * R8 安全写法，避免泛型签名被裁掉后解析成 LinkedTreeMap。
 */
data class MyPlaylist(
    val id: String = "",
    val name: String = "",
    val trackCount: Int = 0,
    val coverUrl: String = "",
    val songs: List<Song> = emptyList()
) {
    val displayName: String get() = name.ifBlank { "我的歌单" }
}

/** 歌单元信息（不含曲目），持久化用 */
data class MyPlaylistMeta(
    val id: String = "",
    val name: String = "",
    val trackCount: Int = 0,
    val coverUrl: String = ""
)

/**
 * 拉取歌单的结果。
 * 用 sealed class 而不是抛异常，让界面能区分「歌单不存在」和「网络不好」，
 * 给出准确的提示，而不是笼统的「加载失败」。
 */
sealed class PlaylistLoadResult {
    data class Ok(val playlist: MyPlaylist) : PlaylistLoadResult()
    object NotFound : PlaylistLoadResult()
    object NetworkError : PlaylistLoadResult()
}
