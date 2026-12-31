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
    private fun messageOf(json: String?): String {
        val o = obj(json ?: "") ?: return ""
        return o.str("message").ifBlank { o.str("msg") }
    }

    /** 把服务端错误体转成明确提示；body 为空说明遇到网关 502 / 网络异常 */
    fun errorText(body: String?, fallback: String): String {
        if (body == null) return "服务器暂时不可用，请稍后重试"
        val code = codeOf(body)
        val msg = messageOf(body).ifBlank { fallback }
        return if (code >= 0) "$msg（错误码 $code）" else msg
    }

    /** 发送短信验证码；不做本地格式校验，失败时原样返回服务端提示 */
    suspend fun sendCaptcha(context: Context, phone: String): Result<Unit> {
        val normalized = normalizePhone(phone)
        if (normalized.isEmpty()) return Result.failure(IllegalArgumentException("请输入手机号"))
        val body = NcmClient.getAnonymous(
            context, "/captcha/sent", mapOf("phone" to normalized), attempts = 3
        )
        val code = codeOf(body)
        return if (code == 200L) Result.success(Unit)
        else Result.failure(IllegalStateException(errorText(body, "发送失败，稍后再试")))
    }

    /** 手机号 + 验证码登录；成功返回服务端下发的 Cookie */
    suspend fun loginByCaptcha(context: Context, phone: String, captcha: String): Result<String> {
        val normalized = normalizePhone(phone)
        if (normalized.isEmpty()) return Result.failure(IllegalArgumentException("请输入手机号"))
        if (captcha.isBlank()) return Result.failure(IllegalArgumentException("请输入验证码"))
        val body = NcmClient.getAnonymous(
            context,
            "/login/cellphone",
            mapOf(
                "phone" to normalized,
                "captcha" to captcha,
                "countrycode" to "86",
                "crypto" to "weapi"
            ),
            attempts = 4
        )
        val cookie = obj(body ?: "")?.str("cookie").orEmpty()
        return if (codeOf(body) == 200L && cookie.contains("MUSIC_U=")) {
            Result.success(cookie)
        } else {
            val msg = if (codeOf(body) == 200L) "服务端未返回登录态，请重试"
            else errorText(body, "登录失败，检查验证码")
            Result.failure(IllegalStateException(msg))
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
     * 只整理输入，不判断位数或号段；格式是否正确交给服务端提示。
     */
    fun normalizePhone(raw: String): String {
        val half = raw.map { c -> if (c in '０'..'９') (c - '０' + '0'.code).toChar() else c }.joinToString("")
        var s = half.filter { it.isDigit() || it == '+' }
        if (s.startsWith("+86")) s = s.removePrefix("+86")
        else if (s.startsWith("86")) s = s.removePrefix("86")
        return s.filter { it.isDigit() }
    }
}
