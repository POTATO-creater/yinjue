package com.yinjue.music.data.remote

import com.yinjue.music.data.model.Song

/**
 * docs.nxvav.cn 文档接口（解析链路第三段，最后兜底）。
 *
 * 文档协议的要点：
 * - `?server=&type=search&id=关键词` 直接返回数组，每条自带 `url / lrc / pic`
 *   （链接里已经带好 auth 签名，不需要客户端再算 HMAC）；
 * - 可用的平台只有 netease / kugou，其余平台上游已失效（id 返回 undefined）。
 *
 * 因为网易云搜索结果里翻唱很多，这里搜完必须过一遍匹配打分 + 歌手一致性校验，
 * 宁可返回 null 让上层继续兜底，也不要把翻唱当原唱播出去。
 */
object DocMusicApi {

    private val servers = listOf("netease", "kugou")

    /** 搜索：合并 netease 与 kugou 的结果 */
    suspend fun search(keyword: String, limit: Int = 20): List<Song> {
        if (keyword.isBlank()) return emptyList()
        val out = ArrayList<Song>(limit)
        for (server in servers) {
            if (out.size >= limit) break
            val list = runCatching { MusicApi.search(server, keyword) }.getOrNull().orEmpty()
            for (s in list) {
                if (out.size >= limit) break
                // 文档接口的链接只在「自带 auth」时可用，缺 url 的条目直接丢
                if (s.url.isBlank()) continue
                if (out.none { it.key == s.key }) out.add(s)
            }
        }
        return out
    }

    /** 按歌名 + 歌手搜一次，只认歌手对得上的同名条目，返回其带签名的直链 */
    suspend fun resolve(title: String, artist: String): String? {
        if (title.isBlank()) return null
        val keyword = if (artist.isBlank()) title else "$title $artist"
        val hits = search(keyword)
        if (hits.isEmpty()) return null
        val best = CrossSourceMatcher.pickBestSong(hits, title, artist) ?: return null
        if (!CrossSourceMatcher.artistMatches(artist, best.author)) return null
        return best.url.takeIf { it.startsWith("http") }
    }
}
