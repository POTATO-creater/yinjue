package com.yinjue.music.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 极简 ID3v2.3 标签写入（对应 musicdl 下载后的「自动补歌词 + 写标签」）。
 *
 * 只写 4 个最常见的帧，够手机本地播放器/系统相册识别：
 * - TIT2 标题、TPE1 歌手、TALB 专辑（有才写）
 * - USLT 歌词（非同步歌词，UTF-16）
 * - APIC 封面（JPEG/PNG 均可，按 MIME 原样写入）
 *
 * 不引第三方库：Hello 一段 10 字节头 + 若干 10 字节帧头，纯字节拼接，方便单测。
 * 仅在 mp3 上使用；flac/m4a 跳过（它们的元数据格式完全不同）。
 */
object TagWriter {

    data class Meta(
        val title: String,
        val artist: String,
        val album: String = "",
        val lyric: String? = null,
        val cover: ByteArray? = null,
        val coverMime: String = "image/jpeg"
    )

    private const val MAX_LYRIC_CHARS = 20_000

    /** 构造完整 ID3v2.3 标签（含 10 字节文件头），纯函数，方便单测 */
    fun buildTag(meta: Meta): ByteArray {
        val frames = ArrayList<ByteArray>()
        if (meta.title.isNotBlank()) frames += textFrame("TIT2", meta.title)
        if (meta.artist.isNotBlank()) frames += textFrame("TPE1", meta.artist)
        if (meta.album.isNotBlank()) frames += textFrame("TALB", meta.album)
        val lyric = meta.lyric?.trim().orEmpty()
        if (lyric.isNotBlank()) frames += lyricFrame(lyric.take(MAX_LYRIC_CHARS))
        meta.cover?.takeIf { it.isNotEmpty() }?.let { frames += coverFrame(it, meta.coverMime) }

        val bodySize = frames.sumOf { it.size }
        val out = ByteArray(10 + bodySize)
        // 头：ID3 + 版本 3.0 + 标志 0 + 同步安全整数大小
        out[0] = 'I'.code.toByte(); out[1] = 'D'.code.toByte(); out[2] = '3'.code.toByte()
        out[3] = 3; out[4] = 0; out[5] = 0
        writeSyncSafe(out, 6, bodySize)
        var p = 10
        for (f in frames) {
            System.arraycopy(f, 0, out, p, f.size)
            p += f.size
        }
        return out
    }

    /** 音频数据在文件里的起点：已有 ID3v2 标签则跳过，否则 0 */
    fun audioOffset(bytes: ByteArray): Int = tagSizeOfHeader(bytes).coerceAtMost(bytes.size)

    /** 只读前 10 字节头算标签长度（可能大于传入数组，调用方自己截断） */
    private fun tagSizeOfHeader(head: ByteArray): Int {
        if (head.size < 10) return 0
        if (head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return 0
        val flags = head[5].toInt() and 0xFF
        val size = ((head[6].toInt() and 0x7F) shl 21) or
            ((head[7].toInt() and 0x7F) shl 14) or
            ((head[8].toInt() and 0x7F) shl 7) or
            (head[9].toInt() and 0x7F)
        val footer = if (flags and 0x10 != 0) 10 else 0
        return 10 + size + footer
    }

    /**
     * 把标签写到 mp3 文件开头：先剥掉旧标签，再写新标签 + 音频数据。
     * 失败返回 false（不抛异常，下载流程不受影响）。
     */
    fun writeMp3(file: File, meta: Meta): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        if (!file.name.endsWith(".mp3", ignoreCase = true)) return false
        return try {
            val head = ByteArray(10)
            FileInputStream(file).use { it.read(head) }
            val offset = tagSizeOfHeader(head).toLong().coerceAtMost(file.length())
            val tmp = File(file.parentFile, file.name + ".tagtmp")
            FileOutputStream(tmp).use { out ->
                out.write(buildTag(meta))
                FileInputStream(file).use { input ->
                    var skip = offset
                    while (skip > 0) {
                        val s = input.skip(skip)
                        if (s <= 0) break
                        skip -= s
                    }
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            file.delete()
            tmp.renameTo(file)
        } catch (e: Exception) {
            false
        }
    }

    // ---------------- 内部帧构造 ----------------

    /** 文本帧：编码 0x01(UTF-16 + BOM)，内容以两个 0 字节结束 */
    private fun textFrame(id: String, text: String): ByteArray {
        val body = byteArrayOf(0x01) + utf16WithBom(text) + byteArrayOf(0, 0)
        return frame(id, body)
    }

    /** 非同步歌词：编码 + 语言 +（带 BOM 的空描述符）+ 歌词 */
    private fun lyricFrame(lyric: String): ByteArray {
        val body = byteArrayOf(0x01) +
            "chi".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, 0) +
            utf16WithBom(lyric)
        return frame("USLT", body)
    }

    /** 封面：编码 0(ISO-8859-1) + MIME + 0 + 图片类型 3(正面封面) + 空描述 + 0 + 图片字节 */
    private fun coverFrame(image: ByteArray, mime: String): ByteArray {
        val safeMime = mime.takeIf { it.startsWith("image/") } ?: "image/jpeg"
        val body = byteArrayOf(0x00) +
            safeMime.toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0x00, 0x03, 0x00) +
            image
        return frame("APIC", body)
    }

    private fun frame(id: String, body: ByteArray): ByteArray {
        val out = ByteArray(10 + body.size)
        val idBytes = id.toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(idBytes, 0, out, 0, 4)
        // v2.3 帧大小是大端 32 位整数，不是同步安全整数
        out[4] = (body.size ushr 24).toByte()
        out[5] = (body.size ushr 16).toByte()
        out[6] = (body.size ushr 8).toByte()
        out[7] = body.size.toByte()
        out[8] = 0; out[9] = 0
        System.arraycopy(body, 0, out, 10, body.size)
        return out
    }

    /** UTF-16LE 文本，前置 BOM（FF FE） */
    private fun utf16WithBom(text: String): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)

    private fun writeSyncSafe(out: ByteArray, at: Int, v: Int) {
        out[at] = ((v ushr 21) and 0x7F).toByte()
        out[at + 1] = ((v ushr 14) and 0x7F).toByte()
        out[at + 2] = ((v ushr 7) and 0x7F).toByte()
        out[at + 3] = (v and 0x7F).toByte()
    }
}
