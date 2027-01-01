package com.yinjue.music.data.remote

/**
 * 跨平台换源的「结果匹配」纯逻辑：拿歌名 + 歌手，从别的平台的候选里挑最像的那首。
 *
 * 不做任何 IO，方便单测。策略：
 * 1. 歌名归一化后算相似度（完全相同 1.0，包含 0.9，否则二元组 Dice 系数）
 * 2. 歌名相似度低于 0.5 直接淘汰（避免「晴天」配到「天气预报」）
 * 3. 综合分 = 歌名 * 0.75 + 歌手 * 0.25，低于 0.6 不认
 */
object CrossSourceMatcher {

    fun pickBest(hits: List<KuwoApi.Hit>, title: String, artist: String): KuwoApi.Hit? {
        val idx = bestIndex(hits.map { it.name to it.artist }, title, artist)
        return hits.getOrNull(idx)
    }

    fun pickBestMigu(hits: List<MiguApi.Hit>, title: String, artist: String): MiguApi.Hit? {
        val idx = bestIndex(hits.map { it.name to it.artist }, title, artist)
        return hits.getOrNull(idx)
    }

    /** 通用版：任意带 title / author 的条目列表 */
    fun pickBestSong(hits: List<com.yinjue.music.data.model.Song>, title: String, artist: String): com.yinjue.music.data.model.Song? {
        val idx = bestIndex(hits.map { it.title to it.author }, title, artist)
        return hits.getOrNull(idx)
    }

    /** 歌手是否沾边：用于「给了歌手却不匹配就淘汰」的硬门槛 */
    fun artistMatches(artist: String, candArtist: String): Boolean {
        val want = normalize(artist)
        val got = normalize(candArtist)
        if (want.isEmpty()) return true
        return artistScore(want, got) >= 0.35
    }

    /** 候选统一打分，返回最合适的那条下标；没有合格返回 -1 */
    private fun bestIndex(cands: List<Pair<String, String>>, title: String, artist: String): Int {
        val nt = normalize(title)
        val na = normalize(artist)
        if (nt.isEmpty()) return -1
        var bestIdx = -1
        var bestScore = 0.0
        cands.forEachIndexed { i, (name, art) ->
            val titleScore = similarity(nt, normalize(name))
            if (titleScore < 0.5) return@forEachIndexed
            var score = titleScore * 0.75 + artistScore(na, normalize(art)) * 0.25
            // 歌名原文完全一致的优先（「晴天 (Live)」归一化后也会变「晴天」，需要靠这点区分）
            if (name.trim() == title.trim()) score += 0.05
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return if (bestScore >= 0.6) bestIdx else -1
    }

    /** 归一化：小写、去掉括号里的内容（伴奏/Remix 等标注）、只保留中英文与数字 */
    fun normalize(raw: String): String {
        var s = raw.lowercase()
        s = Regex("[(（\\[【][^)）\\]】]*[)）\\]】]").replace(s, "")
        val sb = StringBuilder()
        for (c in s) {
            if (c.isLetterOrDigit()) sb.append(c)
        }
        return sb.toString()
    }

    /** 0~1 的文本相似度 */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) {
            val short = minOf(a.length, b.length).toDouble()
            val long = maxOf(a.length, b.length).toDouble()
            return 0.8 + 0.15 * (short / long)
        }
        if (a.length < 2 || b.length < 2) {
            return if (a.any { it in b }) 0.5 else 0.0
        }
        val ma = bigrams(a)
        val mb = bigrams(b)
        var hit = 0
        for ((k, v) in ma) {
            val other = mb[k] ?: 0
            hit += minOf(v, other)
        }
        val total = (a.length - 1) + (b.length - 1)
        val dice = if (total == 0) 0.0 else 2.0 * hit / total
        return dice.coerceIn(0.0, 1.0)
    }

    private fun artistScore(want: String, got: String): Double {
        if (want.isEmpty() || got.isEmpty()) return 0.0
        if (want == got) return 1.0
        if (want.contains(got) || got.contains(want)) return 0.9
        // 候选里常有「周杰伦/费玉清」这种合唱拼接
        val parts = got.split('/', '&', ',', '、', '，')
        var best = similarity(want, got) * 0.8
        for (p in parts) {
            if (p.isBlank()) continue
            val s = similarity(want, p)
            if (s > best) best = s
        }
        return best
    }

    private fun bigrams(s: String): Map<String, Int> {
        val m = HashMap<String, Int>()
        for (i in 0 until s.length - 1) {
            val k = s.substring(i, i + 2)
            m[k] = (m[k] ?: 0) + 1
        }
        return m
    }
}
