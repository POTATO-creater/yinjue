package com.yinjue.music

import com.yinjue.music.update.UpdateRoute
import org.junit.Test

/** 更新包下载线路转换的回归测试（纯函数，不依赖 Android 环境） */
class UpdateRouteTest {

    private val github = "https://github.com/POTATO-creater/yinjue/releases/download/v1.0.15/yinjue-1.0.15.apk"
    private val proxy = "https://v4.gh-proxy.org/$github"

    @Test
    fun directOfStripsProxyPrefix() {
        check(UpdateRoute.directOf(proxy) == github)
        check(UpdateRoute.directOf(github) == github)
    }

    @Test
    fun proxyOfAddsPrefixOnlyOnce() {
        check(UpdateRoute.proxyOf(github) == proxy)
        check(UpdateRoute.proxyOf(proxy) == proxy)
    }

    @Test
    fun customManifestUrlIsUntouched() {
        val custom = "https://example.com/apk/yinjue.apk"
        check(UpdateRoute.directOf(custom) == custom)
        check(UpdateRoute.proxyOf(custom) == custom)
        check(!UpdateRoute.isApplicable(custom))
    }

    @Test
    fun applicability() {
        check(UpdateRoute.isApplicable(github))
        check(UpdateRoute.isApplicable(proxy))
    }

    @Test
    fun otherProxyHostsAreRecognized() {
        val other = "https://gh-proxy.com/$github"
        check(UpdateRoute.directOf(other) == github)
    }
}
