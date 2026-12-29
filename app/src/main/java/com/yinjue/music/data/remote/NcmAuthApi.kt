package com.yinjue.music.data.remote

import android.content.Context
import com.yinjue.music.data.model.QrCheck
import com.yinjue.music.util.AuthCookieStore

/**
 * 网易云扫码登录（login/qr/key、create、check）与登录态维护。
 *
 * 流程：qr/key → qr/create(qrimg=true) → 每 2 秒 qr/check 轮询，
 * 803 成功时把 cookie 持久化；后续需登录接口自动带上。
 */
object NcmAuthApi {

    /** 获取二维码 unikey */
    suspend fun qrKey(context: Context): String? {
        val body = NcmClient.getAnonymous(context, "/login/qr/key") ?: return null
        return obj(body)?.obj("data")?.str("unikey")?.takeIf { it.isNotBlank() }
    }

    /** 生成二维码图片（data:image/png;base64,...） */
    suspend fun qrImage(context: Context, key: String): String? {
        val body = NcmClient.getAnonymous(context, "/login/qr/create", mapOf("key" to key, "qrimg" to "true"))
            ?: return null
        return obj(body)?.obj("data")?.str("qrimg")?.takeIf { it.startsWith("data:image") }
    }

    /** 轮询扫码状态 */
    suspend fun qrCheck(context: Context, key: String): QrCheck {
        val body = NcmClient.getAnonymous(context, "/login/qr/check", mapOf("key" to key))
            ?: return QrCheck(-1, "网络异常")
        val o = obj(body) ?: return QrCheck(-1, "返回异常")
        return QrCheck(
            code = o.num("code", -1).toInt(),
            message = o.str("message"),
            cookie = o.str("cookie")
        )
    }

    /** 登录成功后拉取昵称，便于「我的」页展示 */
    suspend fun refreshProfile(context: Context): String {
        val body = NcmClient.get(context, "/login/status") ?: return ""
        val o = obj(body)?.obj("data") ?: return ""
        val profile = o.obj("profile")
        val nickname = profile?.str("nickname").orEmpty()
        val uid = profile?.num("uid", 0)?.toString().orEmpty()
        if (nickname.isNotBlank()) AuthCookieStore.saveNickname(context, nickname, uid)
        return nickname
    }

    /** 退出登录：本地清除 cookie，并通知服务端 */
    suspend fun logout(context: Context) {
        runCatching { NcmClient.get(context, "/logout") }
        AuthCookieStore.clear(context)
    }
}
