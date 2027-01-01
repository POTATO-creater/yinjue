package com.yinjue.music.data.repo

import android.content.Context
import com.yinjue.music.App
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.PlaylistStore
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.AuthSigner
import com.yinjue.music.data.remote.BackupMusicParser
import com.yinjue.music.data.remote.DiscoverApi
import com.yinjue.music.data.remote.MusicApi
import com.yinjue.music.data.remote.NcmLyricApi
import com.yinjue.music.data.remote.NcmPlaylistApi
import com.yinjue.music.data.remote.SourceChain
import com.yinjue.music.util.ApiSourceStore
import java.io.File

/**
 * 仓库层：把「网络接口」和「本地文件」收在一处，
 * 上层（ViewModel / 播放器）只跟这里打交道，不关心数据从哪来。
 *
 * 搜索、播放直链与歌词统一走 [SourceChain]（最早签名源 → 自建 yinjue-api → 文档接口），
 * 顺序与开关在「我的 → 解析链路」里配置。
 */
object MusicRepository {

    private fun appContext(): Context? = runCatching { App.instance.applicationContext }.getOrNull()

    /** 搜索：按「我的 → 解析链路」顺序兜底（最早签名源 → 自建 → 文档接口） */
    suspend fun search(server: String, keyword: String): List<Song> {
        return SourceChain.search(appContext(), keyword, server)
    }

    /**
     * 解析可播放地址（同步版本）。
     * 搜索返回的 url 已经带好 auth，直接用；自建源返回的歌没有 url，
     * 由播放队列异步补链（见 PlayerHolder.fillMissingUrls）；其余用本地签名补一个。
     */
    fun playUrl(song: Song): String {
        if (song.url.isNotBlank()) return song.url
        if (song.id.isBlank() || song.server == "self") return ""
        return AuthSigner.audioUrl(song.server, song.id)
    }

    /**
     * 取歌词文本。
     * 本地歌曲直接读文件；网络歌曲交给 [SourceChain.lyric] 走同一条链路。
     */
    suspend fun lyricText(song: Song): String? {
        if (song.server == "local") {
            val p = song.lrc
            if (p.isBlank()) return null
            return runCatching { File(p).readText() }.getOrNull()
        }
        if (BackupMusicParser.isLyricRef(song.lrc)) {
            val ctx = appContext()
            val id = BackupMusicParser.idFromLyricRef(song.lrc)
            if (ctx != null && id.isNotBlank()) {
                NcmLyricApi.lyric(ctx, id).original?.let { return it }
            }
            if (song.id.isBlank()) return null
            return MusicApi.lyric(AuthSigner.lrcUrl(song.server, song.id))
        }
        val ctx = appContext() ?: return MusicApi.lyric(song.lrc)
        return SourceChain.lyric(ctx, song)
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

    /** 歌单全量曲目：备用源走 /playlist/track/all，主源仍用详情接口 */
    suspend fun playlistTracks(id: String): List<Song> {
        val ctx = appContext()
        if (ctx != null && ApiSourceStore.current(ctx) == ApiSourceStore.BACKUP) {
            return NcmPlaylistApi.tracks(ctx, id)
        }
        return (playlist(id) as? com.yinjue.music.data.model.PlaylistLoadResult.Ok)
            ?.playlist?.songs.orEmpty()
    }

    /** 已设置的「我的歌单」，来自本地持久化 */
    val myPlaylist get() = PlaylistStore.myPlaylist

    fun saveMyPlaylist(playlist: MyPlaylist) = PlaylistStore.save(playlist)

    fun clearMyPlaylist() = PlaylistStore.clear()

    /** 本地文件列表 */
    fun localTracks() = FileStore.scan()
}
