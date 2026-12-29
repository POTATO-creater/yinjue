package com.yinjue.music.util

import android.content.Context

/**
 * 网易云账号登录态（Cookie）持久化。
 *
 * 扫码登录成功后服务端返回 MUSIC_U 等 cookie，存这里供后续需登录的接口带上。
 * 只保存 cookie 与昵称，绝不保存密码；cookie 失效后重新扫码即可覆盖。
 */
object AuthCookieStore {

    private const val PREFS = "yinjue_ncm_auth"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_USER_ID = "uid"

    fun cookie(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_COOKIE, "").orEmpty()
    }.getOrDefault("")

    fun nickname(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_NICKNAME, "").orEmpty()
    }.getOrDefault("")

    fun uid(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_USER_ID, "").orEmpty()
    }.getOrDefault("")

    fun isLoggedIn(context: Context): Boolean = cookie(context).contains("MUSIC_U=")

    fun save(context: Context, cookie: String, nickname: String = "", uid: String = "") {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_COOKIE, cookie.trim())
                .putString(KEY_NICKNAME, nickname)
                .putString(KEY_USER_ID, uid)
                .apply()
        }
    }

    fun saveNickname(context: Context, nickname: String, uid: String = "") {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_NICKNAME, nickname)
                .putString(KEY_USER_ID, uid)
                .apply()
        }
    }

    fun clear(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

    /** 从完整 Set-Cookie 串里提取 MUSIC_U 值，方便展示与诊断 */
    fun musicU(cookie: String): String {
        return cookie.split(";")
            .firstOrNull { it.trim().startsWith("MUSIC_U=") }
            ?.substringAfter("MUSIC_U=")
            ?.trim().orEmpty()
    }
}
