package com.yinjue.music

import com.yinjue.music.data.remote.BackupMusicParser
import org.junit.Test

/** 自建 NeteaseCloudMusicApi 原始 JSON → Song 的解析回归 */
class BackupMusicParserTest {

    private val searchJson = """
        {
          "result": {
            "songs": [
              {
                "id": 1357375695,
                "name": "海阔天空",
                "artists": [{"name": "Beyond"}, {"name": "其他"}],
                "album": {"picId": 109951163984013010}
              },
              {
                "id": 1372188635,
                "name": "Test Song",
                "artists": [{"name": "Seredris"}]
              }
            ]
          },
          "code": 200
        }
    """.trimIndent()

    private val detailJson = """
        {
          "songs": [
            {"id": 1357375695, "al": {"picUrl": "https://p1.music.126.net/abc.jpg"}},
            {"id": 1372188635, "al": {"picUrl": ""}}
          ]
        }
    """.trimIndent()

    private val urlJson = """
        {
          "data": [
            {"id": 1357375695, "code": 404, "url": null},
            {"id": 1372188635, "code": 200, "url": "http://m801.music.126.net/a.mp3"}
          ]
        }
    """.trimIndent()

    @Test
    fun parseSearchExtractsTitleArtistAndLyricRef() {
        val songs = BackupMusicParser.parseSearch(searchJson)
        check(songs.size == 2) { "应解析出 2 首，实际 ${songs.size}" }
        check(songs[0].id == "1357375695") { "ID 错误" }
        check(songs[0].title == "海阔天空") { "标题错误" }
        check(songs[0].author == "Beyond") { "歌手应取第一位" }
        check(BackupMusicParser.isLyricRef(songs[0].lrc)) { "歌词应为自建服务标记" }
        check(BackupMusicParser.idFromLyricRef(songs[0].lrc) == "1357375695") { "歌词标记 ID 错误" }
    }

    @Test
    fun mergeDetailsAndUrls() {
        val songs = BackupMusicParser.mergeDetails(
            BackupMusicParser.parseSearch(searchJson), detailJson
        )
        check(songs[0].pic == "https://p1.music.126.net/abc.jpg") { "封面未补齐" }
        check(songs[1].pic.isEmpty()) { "空封面应保持空" }

        val withUrls = BackupMusicParser.mergeUrls(songs, urlJson)
        check(withUrls[0].url.isEmpty()) { "code=404 不应有 url" }
        check(withUrls[1].url == "http://m801.music.126.net/a.mp3") { "播放链接未补齐" }
    }

    @Test
    fun parseLyricAndBadJson() {
        val lyric = BackupMusicParser.parseLyric("""{"lrc":{"lyric":"[00:01.00]你好"}}""")
        check(lyric == "[00:01.00]你好") { "歌词提取错误" }
        check(BackupMusicParser.parseLyric("""{"lrc":{"lyric":""}}""") == null) { "空歌词应返回 null" }
        check(BackupMusicParser.parseSearch("<html>502</html>").isEmpty()) { "HTML 错误页应解析为空" }
        check(BackupMusicParser.mergeUrls(emptyList(), urlJson).isEmpty()) { "空列表应保持空" }
    }
}
