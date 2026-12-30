package com.yinjue.music.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 手机号验证码登录与 Cookie 导入校验。
 *
 * 作为扫码登录的兜底：网易云 App 扫码确认有时会触发客户端风控，
 * 这两条路都直接走自建 API，不依赖网易云 App。
 *
 * 接口来自 nooblong/NeteaseCloudMusicApiBackup：
 * - /captcha/sent?phone=          发送短信验证码
 * - /captcha/verify?phone=&captcha= 校验验证码（可省略，登录接口会校验）
 * - /login/cellphone?phone=&captcha=&countrycode=86
 * - /login/status                 带指定 Cookie 校验登录态
 */
object NcmPhoneAuthApi {

    private fun codeOf(json: String?): Long = obj(json ?: "")?.num("code", -1) ?: -1
    private fun messageOf(json: String?): String = obj(json ?: "")?.str("message").orEmpty()

    /** 发送短信验证码；失败时返回服务端提示 */
    suspend fun sendCaptcha(context: Context, phone: String): Result<Unit> {
        val normalized = normalizePhone(phone)
        val error = phoneError(normalized)
        if (error != null) return Result.failure(IllegalArgumentException(error))
        val body = NcmClient.getAnonymous(context, "/captcha/sent", mapOf("phone" to normalized))
        val code = codeOf(body)
        return if (code == 200L) Result.success(Unit)
        else Result.failure(IllegalStateException(messageOf(body).ifBlank { "发送失败，稍后再试" }))
    }

    /** 手机号 + 验证码登录，成功返回服务端下发的 Cookie */
    suspend fun loginByCaptcha(context: Context, phone: String, captcha: String): Result<String> {
        val normalized = normalizePhone(phone)
        val error = phoneError(normalized)
        if (error != null) return Result.failure(IllegalArgumentException(error))
        if (captcha.length < 4) return Result.failure(IllegalArgumentException("请输入验证码"))
        val body = NcmClient.getAnonymous(
            context,
            "/login/cellphone",
            mapOf("phone" to normalized, "captcha" to captcha, "countrycode" to "86")
        )
        val o = obj(body ?: "")
        val cookie = o?.str("cookie").orEmpty()
        return if (codeOf(body) == 200L && cookie.contains("MUSIC_U=")) {
            Result.success(cookie)
        } else {
            Result.failure(IllegalStateException(messageOf(body).ifBlank { "登录失败，检查验证码" }))
        }
    }

    /**
     * 用用户粘贴的 Cookie 调 /login/status 验证是否真的登录。
     * 返回昵称与 uid；匿名账号或无效 Cookie 返回 null。
     */
    suspend fun verifyCookie(context: Context, rawCookie: String): Pair<String, String>? {
        val cookie = normalizeCookie(rawCookie)
        if (cookie.isBlank()) return null
        val url = NcmClient.url(context, "/login/status", emptyMap())
        val body = withContext(Dispatchers.IO) {
            NcmClient.getText(url, withCookie = true, cookie = cookie)
        }
        val data = obj(body ?: "")?.obj("data") ?: return null
        val profile = data.obj("profile") ?: return null
        val nickname = profile.str("nickname")
        if (nickname.isBlank()) return null
        val uid = profile.num("uid", 0).toString().takeIf { it != "0" }.orEmpty()
        return nickname to uid
    }

    /** 把「MUSIC_U=xxx」或「只粘贴 MUSIC_U 的值」统一成可直接使用的 Cookie 串 */
    fun normalizeCookie(raw: String): String {
        val text = raw.trim().replace("\r", " ").replace("\n", " ")
        if (text.isBlank()) return ""
        val match = Regex("""(?:^|;\s*)MUSIC_U=([^;\s]+)""").find(text)
        if (match != null) return "MUSIC_U=${match.groupValues[1]}"
        val parts = text.split(";").map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size != 1) return ""
        val value = parts.first()
        return if (value.isBlank() || value.contains("=") || value.contains(" ")) "" else "MUSIC_U=$value"
    }

    /**
     * 归一化手机号：全角数字转半角，去掉空格、横杠、括号与 +86 / 86 区号。
     * 网易云短信接口只接受 11 位大陆号码，区号由 ctcode / countrycode 单独传。
     */
    fun normalizePhone(raw: String): String {
        val half = raw.map { c -> if (c in '０'..'９') (c - '０' + '0'.code).toChar() else c }.joinToString("")
        var s = half.filter { it.isDigit() || it == '+' }
        if (s.startsWith("+86")) s = s.removePrefix("+86")
        else if (s.startsWith("86")) s = s.removePrefix("86")
        return s.filter { it.isDigit() }
    }

    /** 返回具体的不合规原因；null 表示格式合法 */
    fun phoneError(raw: String): String? {
        val cleaned = normalizePhone(raw)
        return when {
            cleaned.isEmpty() -> "请输入手机号"
            cleaned.length != 11 -> "手机号应为 11 位，当前识别到 ${cleaned.length} 位（已自动去掉空格和 86 区号）"
            cleaned[0] != '1' -> "大陆手机号应以 1 开头，请核对号码"
            cleaned[1] !in '3'..'9' -> "手机号第 2 位应为 3~9，请核对号码"
            else -> null
        }
    }

    fun isPhoneValid(phone: String): Boolean = phoneError(phone) == null
}
