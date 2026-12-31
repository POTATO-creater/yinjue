package com.yinjue.music.data.remote

import java.util.Base64

/**
 * 酷我 mobi 接口的参数加密（DES 变种），逻辑对齐 musicdl 的 KuwoMusicClientUtils。
 *
 * 只被 [KuwoApi] 用来拼 `mobi.kuwo.cn/mobi.s?f=kuwo&q=` 的 q 参数：
 * 明文 query → 8 字节分组加密 → Base64。
 * 位运算全部按 64 位无符号语义处理（Kotlin 的 Long 是二进制补码，用 ushr 保证一致）。
 */
object KuwoCrypto {

    private val KEY_SONG = "ylzsxkwm".toByteArray(Charsets.UTF_8)

    /** 第 i 位是 1L shl i；第 63 位即 Long.MIN_VALUE，与 Python 的 -2^63 位模式一致 */
    private val MASKS = LongArray(64) { 1L shl it }

    private val ARRAY_LS = intArrayOf(
        1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1
    )

    private val ARRAY_LSMASK = longArrayOf(0L, 0x100001L, 0x300003L)

    private val ARRAY_E = intArrayOf(
        31, 0, 1, 2, 3, 4, -1, -1, 3, 4, 5, 6, 7, 8, -1, -1,
        7, 8, 9, 10, 11, 12, -1, -1, 11, 12, 13, 14, 15, 16, -1, -1,
        15, 16, 17, 18, 19, 20, -1, -1, 19, 20, 21, 22, 23, 24, -1, -1,
        23, 24, 25, 26, 27, 28, -1, -1, 27, 28, 29, 30, 31, 30, -1, -1
    )

    private val ARRAY_IP1 = intArrayOf(
        39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30,
        37, 5, 45, 13, 53, 21, 61, 29, 36, 4, 44, 12, 52, 20, 60, 28,
        35, 3, 43, 11, 51, 19, 59, 27, 34, 2, 42, 10, 50, 18, 58, 26,
        33, 1, 41, 9, 49, 17, 57, 25, 32, 0, 40, 8, 48, 16, 56, 24
    )

    private val ARRAY_IP2 = intArrayOf(
        57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
        61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7,
        56, 48, 40, 32, 24, 16, 8, 0, 58, 50, 42, 34, 26, 18, 10, 2,
        60, 52, 44, 36, 28, 20, 12, 4, 62, 54, 46, 38, 30, 22, 14, 6
    )

    private val ARRAY_P = intArrayOf(
        15, 6, 19, 20, 28, 11, 27, 16, 0, 14, 22, 25, 4, 17, 30, 9,
        1, 7, 23, 13, 31, 26, 2, 8, 18, 12, 29, 5, 21, 10, 3, 24
    )

    private val ARRAY_PC1 = intArrayOf(
        56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1,
        58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35, 62, 54, 46, 38,
        30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 60, 52, 44, 36,
        28, 20, 12, 4, 27, 19, 11, 3
    )

    private val ARRAY_PC2 = intArrayOf(
        13, 16, 10, 23, 0, 4, -1, -1, 2, 27, 14, 5, 20, 9, -1, -1,
        22, 18, 11, 3, 25, 7, -1, -1, 15, 6, 26, 19, 12, 1, -1, -1,
        40, 51, 30, 36, 46, 54, -1, -1, 29, 39, 50, 44, 32, 47, -1, -1,
        43, 48, 38, 55, 33, 52, -1, -1, 45, 41, 49, 35, 28, 31, -1, -1
    )

    private val MATRIX_SBOX = arrayOf(
        intArrayOf(14, 4, 3, 15, 2, 13, 5, 3, 13, 14, 6, 9, 11, 2, 0, 5, 4, 1, 10, 12, 15, 6, 9, 10, 1, 8, 12, 7, 8, 11, 7, 0, 0, 15, 10, 5, 14, 4, 9, 10, 7, 8, 12, 3, 13, 1, 3, 6, 15, 12, 6, 11, 2, 9, 5, 0, 4, 2, 11, 14, 1, 7, 8, 13),
        intArrayOf(15, 0, 9, 5, 6, 10, 12, 9, 8, 7, 2, 12, 3, 13, 5, 2, 1, 14, 7, 8, 11, 4, 0, 3, 14, 11, 13, 6, 4, 1, 10, 15, 3, 13, 12, 11, 15, 3, 6, 0, 4, 10, 1, 7, 8, 4, 11, 14, 13, 8, 0, 6, 2, 15, 9, 5, 7, 1, 10, 12, 14, 2, 5, 9),
        intArrayOf(10, 13, 1, 11, 6, 8, 11, 5, 9, 4, 12, 2, 15, 3, 2, 14, 0, 6, 13, 1, 3, 15, 4, 10, 14, 9, 7, 12, 5, 0, 8, 7, 13, 1, 2, 4, 3, 6, 12, 11, 0, 13, 5, 14, 6, 8, 15, 2, 7, 10, 8, 15, 4, 9, 11, 5, 9, 0, 14, 3, 10, 7, 1, 12),
        intArrayOf(7, 10, 1, 15, 0, 12, 11, 5, 14, 9, 8, 3, 9, 7, 4, 8, 13, 6, 2, 1, 6, 11, 12, 2, 3, 0, 5, 14, 10, 13, 15, 4, 13, 3, 4, 9, 6, 10, 1, 12, 11, 0, 2, 5, 0, 13, 14, 2, 8, 15, 7, 4, 15, 1, 10, 7, 5, 6, 12, 11, 3, 8, 9, 14),
        intArrayOf(2, 4, 8, 15, 7, 10, 13, 6, 4, 1, 3, 12, 11, 7, 14, 0, 12, 2, 5, 9, 10, 13, 0, 3, 1, 11, 15, 5, 6, 8, 9, 14, 14, 11, 5, 6, 4, 1, 3, 10, 2, 12, 15, 0, 13, 2, 8, 5, 11, 8, 0, 15, 7, 14, 9, 4, 12, 7, 10, 9, 1, 13, 6, 3),
        intArrayOf(12, 9, 0, 7, 9, 2, 14, 1, 10, 15, 3, 4, 6, 12, 5, 11, 1, 14, 13, 0, 2, 8, 7, 13, 15, 5, 4, 10, 8, 3, 11, 6, 10, 4, 6, 11, 7, 9, 0, 6, 4, 2, 13, 1, 9, 15, 3, 8, 15, 3, 1, 14, 12, 5, 11, 0, 2, 12, 14, 7, 5, 10, 8, 13),
        intArrayOf(4, 1, 3, 10, 15, 12, 5, 0, 2, 11, 9, 6, 8, 7, 6, 9, 11, 4, 12, 15, 0, 3, 10, 5, 14, 13, 7, 8, 13, 14, 1, 2, 13, 6, 14, 9, 4, 1, 2, 14, 11, 13, 5, 0, 1, 10, 8, 3, 0, 11, 3, 5, 9, 4, 15, 2, 7, 8, 12, 15, 10, 7, 6, 12),
        intArrayOf(13, 7, 10, 0, 6, 9, 5, 15, 8, 4, 3, 10, 11, 14, 12, 5, 2, 11, 9, 6, 15, 12, 0, 3, 4, 1, 14, 13, 1, 2, 7, 8, 1, 2, 12, 15, 10, 4, 0, 3, 13, 14, 6, 9, 7, 8, 9, 6, 15, 1, 5, 12, 3, 10, 14, 5, 8, 7, 11, 0, 4, 13, 2, 11)
    )

    /** 加密一段明文并做标准 Base64，得到可直接放进 q 参数的串 */
    fun encryptQuery(query: String): String {
        val enc = crypt(query.toByteArray(Charsets.UTF_8), KEY_SONG, 0)
        return Base64.getEncoder().encodeToString(enc)
    }

    /** 仅暴露加密后的原始字节，单测对向量用 */
    fun encryptBytes(msg: ByteArray): ByteArray = crypt(msg, KEY_SONG, 0)

    private fun bittransform(arr: IntArray, n: Int, l: Long): Long {
        var out = 0L
        for (i in 0 until n) {
            val idx = arr[i]
            if (idx >= 0 && (l and MASKS[idx]) != 0L) out = out or MASKS[i]
        }
        return out
    }

    private fun des64(sub: LongArray, l: Long): Long {
        val ip2 = bittransform(ARRAY_IP2, 64, l)
        var a = ip2 and 0xFFFFFFFFL
        var b = (ip2 ushr 32) and 0xFFFFFFFFL
        for (i in 0 until 16) {
            val r = bittransform(ARRAY_E, 64, b) xor sub[i]
            var sOut = 0L
            for (sbi in 7 downTo 0) {
                val byte = ((r ushr (sbi * 8)) and 0xFF).toInt()
                sOut = (sOut shl 4) or (MATRIX_SBOX[sbi][byte].toLong() and 0xF)
            }
            val next = (a xor bittransform(ARRAY_P, 32, sOut)) and 0xFFFFFFFFL
            a = b
            b = next
        }
        // 交换两半后拼回
        val out = (a shl 32) or (b and 0xFFFFFFFFL)
        return bittransform(ARRAY_IP1, 64, out)
    }

    private fun subkeys(l: Long, mode: Int): LongArray {
        var x = bittransform(ARRAY_PC1, 56, l)
        val states = LongArray(16)
        for (i in 0 until 16) {
            // 旋转位数取自 ARRAY_LS[i]，掩码按旋转位数选（与 Python 的 accumulate 写法一致）
            val r = ARRAY_LS[i]
            val mask = ARRAY_LSMASK[r]
            val inv = mask.inv()
            x = ((x and mask) shl (28 - r)) or ((x and inv) ushr r)
            states[i] = x
        }
        val keys = LongArray(16) { bittransform(ARRAY_PC2, 64, states[it]) }
        if (mode == 1) keys.reverse()
        return keys
    }

    private fun crypt(msg: ByteArray, key: ByteArray, mode: Int): ByteArray {
        var l = 0L
        for (i in 0 until 8) l = l or ((key[i].toLong() and 0xFF) shl (i * 8))
        val sub = subkeys(l, mode)
        val blocks = msg.size / 8
        val out = ByteArray((blocks + 1) * 8)

        for (m in 0 until blocks) {
            var v = 0L
            for (n in 0 until 8) v = v or ((msg[m * 8 + n].toLong() and 0xFF) shl (n * 8))
            writeLong(out, m * 8, des64(sub, v))
        }

        val rem = msg.size % 8
        var tail = 0L
        for (n in 0 until rem) tail = tail or ((msg[blocks * 8 + n].toLong() and 0xFF) shl (n * 8))
        val last = if (rem != 0 || mode == 0) des64(sub, tail) else 0L
        writeLong(out, blocks * 8, last)
        return out
    }

    private fun writeLong(out: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) out[off + i] = ((v ushr (i * 8)) and 0xFF).toByte()
    }
}
