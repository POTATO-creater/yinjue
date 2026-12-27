package com.yinjue.music.update

import android.content.Context

/**
 * 安装包下载线路：GitHub 直连 / gh-proxy 中转。
 *
 * update.json 里的 url 由 CI 拼成 gh-proxy 前缀 + GitHub Release 直链。
 * 国内网络直连 GitHub 经常超时，默认走中转；网络条件好时用户可在更新弹窗里
 * 点一下切成直连，选择会被记住。
 *
 * 转换逻辑写成纯函数（[directOf] / [proxyOf] / [isApplicable]），
 * 方便单测，也避免反复叠加前缀把地址拼坏。
 */
object UpdateRoute {

    const val DIRECT = "direct"
    const val PROXY = "proxy"

    private const val PREFS = "yinjue_update"
    private const val KEY_ROUTE = "download_route"

    /** 与 CI 的 MIRROR_PREFIX、gen_update_json.py 默认前缀保持一致 */
    const val PROXY_PREFIX = "https://v4.gh-proxy.org/"

    private const val GITHUB_PREFIX = "https://github.com/"
    private val PROXY_PATTERN = Regex(
        "^https?://[^/]*(?:gh-proxy|ghproxy)[^/]*/(?=(?:https?://)?github\\.com/)",
        RegexOption.IGNORE_CASE
    )

    fun current(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROUTE, PROXY) ?: PROXY
    }.getOrDefault(PROXY)

    fun set(context: Context, route: String) {
        if (route != DIRECT && route != PROXY) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_ROUTE, route).apply()
        }
    }

    /** 去掉代理前缀，还原 GitHub 直连；已是直连则原样返回 */
    fun directOf(url: String): String {
        val s = url.trim()
        val m = PROXY_PATTERN.find(s) ?: return s
        val rest = s.substring(m.range.last + 1)
        return if (rest.startsWith("http://")) rest.replaceFirst("http://", GITHUB_PREFIX) else rest
    }

    /** 给 GitHub 直连套代理前缀；已是代理或自定义源则原样返回 */
    fun proxyOf(url: String): String {
        val s = url.trim()
        if (s.isEmpty()) return s
        if (directOf(s) != s) return s
        return if (s.startsWith(GITHUB_PREFIX)) PROXY_PREFIX + s else s
    }

    /** 只有 GitHub Release 链接才需要/支持切换线路 */
    fun isApplicable(url: String): Boolean = directOf(url).startsWith(GITHUB_PREFIX)

    /** 按用户当前选择解析出最终下载地址 */
    fun resolve(context: Context, url: String): String {
        if (!isApplicable(url)) return url.trim()
        return if (current(context) == DIRECT) directOf(url) else proxyOf(url)
    }
}
