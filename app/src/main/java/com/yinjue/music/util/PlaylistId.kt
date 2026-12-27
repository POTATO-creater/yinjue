package com.yinjue.music.util

/**
 * 从用户输入里提取网易云歌单 ID。
 *
 * 既接受纯数字 ID（如 `3778678`），也接受直接粘贴的歌单链接：
 * - https://music.163.com/#/playlist?id=3778678
 * - https://music.163.com/playlist/3778678/
 * - 或任何含有 `id=数字` 的分享文本
 *
 * 抽成纯函数放在 util，方便 JVM 单测覆盖各种输入形态。
 */
object PlaylistId {

    private val LINK_ID = Regex("""(?:[?&]id=|/playlist/)(\d+)""")
    private val PURE_NUMBER = Regex("""\d+""")

    fun extract(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // 纯数字 ID 直接认；否则只认明确出现在 id= / playlist/ 后面的数字。
        // 不要用「任意连续数字」兜底，否则 music.163.com 里的 163 会被误当成歌单 ID。
        if (text.matches(PURE_NUMBER)) return text
        return LINK_ID.find(text)?.groupValues?.getOrNull(1)
    }

    fun isValid(raw: String): Boolean = extract(raw) != null
}
