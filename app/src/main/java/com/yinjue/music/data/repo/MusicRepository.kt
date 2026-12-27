package com.yinjue.music.data.repo

import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.PlaylistStore
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.AuthSigner
import com.yinjue.music.data.remote.DiscoverApi
import com.yinjue.music.data.remote.MusicApi
import java.io.File

/**
 * 仓库层：把「网络接口」和「本地文件」收在一处，
 * 上层（ViewModel / 播放器）只跟这里打交道，不关心数据从哪来。
 */
object MusicRepository {

    suspend fun search(server: String, keyword: String): List<Song> =
        MusicApi.search(server, keyword)

    /**
     * 解析可播放地址。
     * 接口返回的 url 已经带 auth，优先用它；
     * 万一缺失（比如自己按 ID 构造的 Song），就用本地签名补一个。
     */
    fun playUrl(song: Song): String {
        if (song.url.isNotBlank()) return song.url
        if (song.id.isBlank()) return ""
        return AuthSigner.audioUrl(song.server, song.id)
    }

    /**
     * 取歌词文本。
     * 本地歌曲直接读文件；网络歌曲走接口。
     */
    suspend fun lyricText(song: Song): String? {
        if (song.server == "local") {
            val p = song.lrc
            if (p.isBlank()) return null
            return runCatching { File(p).readText() }.getOrNull()
        }
        val url = song.lrc.ifBlank {
            if (song.id.isBlank()) "" else AuthSigner.lrcUrl(song.server, song.id)
        }
        return MusicApi.lyric(url)
    }

    /** 每日推荐歌曲（发现页） */
    suspend fun dailyRecommend(): List<Song> = DiscoverApi.dailySongs()

    /** 推荐新歌（发现页） */
    suspend fun newSongs(): List<Song> = DiscoverApi.newSongs()

    /** 推荐播客节目（播客页） */
    suspend fun podcasts(): List<Song> = DiscoverApi.podcastPrograms()

    /** 播客全部分类 */
    suspend fun podcastCategories() = DiscoverApi.podcastCategories()

    /** 某分类下的热门电台 */
    suspend fun podcastRadios(cateId: String) = DiscoverApi.radiosByCategory(cateId)

    /** 某电台的节目列表（可直接播放/下载） */
    suspend fun podcastProgramsOf(rid: String) = DiscoverApi.programsOfRadio(rid)

    /** 网易云歌单详情（设为我的歌单时用） */
    suspend fun playlist(id: String) = DiscoverApi.playlistDetail(id)

    /** 已设置的「我的歌单」，来自本地持久化 */
    val myPlaylist get() = PlaylistStore.myPlaylist

    fun saveMyPlaylist(playlist: MyPlaylist) = PlaylistStore.save(playlist)

    fun clearMyPlaylist() = PlaylistStore.clear()

    /** 本地文件列表 */
    fun localTracks() = FileStore.scan()
}
