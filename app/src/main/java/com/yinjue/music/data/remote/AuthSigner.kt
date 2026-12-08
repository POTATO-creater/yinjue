package com.yinjue.music.data.remote

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 接口鉴权签名器。
 *
 * 该 API 的签名公式是 HMAC-SHA1(secret, server + type + id)，
 * 密钥是公开的 "token"（文档里明写），所以客户端可以本地算签名，
 * 不必依赖服务端下发的链接 —— 这样「直接按歌曲 ID 下载」才可行。
 *
 * 说明：search / song 两类不需要签名；url / lrc / pic 需要。
 */
object AuthSigner {

    private const val SECRET = "token"
    private const val BASE = "https://api.nxvav.cn/api/music/"

    /** 计算签名，返回 40 位十六进制小写字符串 */
    fun sign(server: String, type: String, id: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(SECRET.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        val raw = mac.doFinal("$server$type$id".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(raw.size * 2)
        for (b in raw) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** 音频直链（请求后返回 302） */
    fun audioUrl(server: String, id: String): String = build(server, "url", id)

    /** 歌词直链（请求后返回纯文本） */
    fun lrcUrl(server: String, id: String): String = build(server, "lrc", id)

    /** 封面直链（请求后返回 302） */
    fun picUrl(server: String, id: String): String = build(server, "pic", id)

    private fun build(server: String, type: String, id: String): String =
        "$BASE?server=$server&type=$type&id=${encode(id)}&auth=${sign(server, type, id)}"

    /** 歌曲 ID 一般是数字或十六进制串，个别平台可能带特殊字符 */
    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private val HEX = "0123456789abcdef".toCharArray()
}
