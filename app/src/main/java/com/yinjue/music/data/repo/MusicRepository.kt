package com.yinjue.music.data.repo

import android.content.Context
import com.yinjue.music.App
import com.yinjue.music.data.local.FileStore
import com.yinjue.music.data.local.PlaylistStore
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.Song
import com.yinjue.music.data.remote.AuthSigner
import com.yinjue.music.data.remote.BackupMusicApi
import com.yinjue.music.data.remote.BackupMusicParser
import com.yinjue.music.data.remote.DiscoverApi
import com.yinjue.music.data.remote.MusicApi
import com.yinjue.music.data.remote.NcmPlaylistApi
import com.yinjue.music.util.ApiSourceStore
import java.io.File

/**
 * 仓库层：把「网络接口」和「本地文件」收在一处，
 * 上层（ViewModel / 播放器）只跟这里打交道，不关心数据从哪来。
 *
 * 数据源由「我的 → 数据源」决定，只影响搜索、播放链接与歌词：
 * - 主源（默认）：api.nxvav.cn，HMAC 签名
 * - 备用源：自建 NeteaseCloudMusicApi，网易云原始接口
 */
object MusicRepository {

    private fun appContext(): Context? = runCatching { App.instance.applicationContext }.getOrNull()

    suspend fun search(server: String, keyword: String): List<Song> {
        val ctx = appContext()
        if (ctx != null && ApiSourceStore.current(ctx) == ApiSourceStore.BACKUP) {
            return BackupMusicApi.search(ctx, keyword)
        }
        return MusicApi.search(server, keyword)
    }

    /**
     * 解析可播放地址。
     * 接口返回的 url 已经带好 auth（或来自自建服务的 /song/url），优先直接用；
     * 万一缺失（比如自己按 ID 构造的 Song），就用本地签名补一个。
     */
    fun playUrl(song: Song): String {
        if (song.url.isNotBlank()) return song.url
        if (song.id.isBlank()) return ""
        return AuthSigner.audioUrl(song.server, song.id)
    }

    /**
     * 取歌词文本。
     * 本地歌曲直接读文件；备用源歌曲用 ncm://lyric?id= 标记走自建 /lyric，
     * 失败回退主源签名链接；其余走主源。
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
                BackupMusicApi.lyricText(ctx, id)?.let { return it }
            }
            if (song.id.isBlank()) return null
            return MusicApi.lyric(AuthSigner.lrcUrl(song.server, song.id))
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
