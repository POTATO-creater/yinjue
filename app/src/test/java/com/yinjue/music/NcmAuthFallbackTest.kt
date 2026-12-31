package com.yinjue.music

import com.yinjue.music.data.remote.NcmPhoneAuthApi
import com.yinjue.music.util.AuthCookieStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 手机号验证码 / Cookie 导入双兜底登录回归测试 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class NcmAuthFallbackTest {

    @Test
    fun normalizeCookieHandlesRawValueAndFullHeader() {
        assertEquals("MUSIC_U=abc123", NcmPhoneAuthApi.normalizeCookie("  abc123  "))
        assertEquals(
            "MUSIC_U=abc123",
            NcmPhoneAuthApi.normalizeCookie("__csrf=xyz; MUSIC_U=abc123; __remember=true")
        )
        assertEquals("MUSIC_U=abc123", NcmPhoneAuthApi.normalizeCookie("MUSIC_U=abc123\n__csrf=xyz"))
        assertEquals("", NcmPhoneAuthApi.normalizeCookie("   "))
        assertEquals("", NcmPhoneAuthApi.normalizeCookie("MUSIC_U=; __csrf=xyz"))
    }

    @Test
    fun phoneNormalizationOnlyCleansInput() {
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("+86 138 0013 8000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("8613800138000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("138-0013-8000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("１３８００１３８０００"))
        assertEquals("", NcmPhoneAuthApi.normalizePhone("  "))
    }

    @Test
    fun serverErrorIsPassedThrough() {
        assertEquals(
            "验证码错误（错误码 503）",
            NcmPhoneAuthApi.errorText("""{"msg":"验证码错误","code":503,"message":"验证码错误"}""", "登录失败，检查验证码")
        )
        assertEquals(
            "手机号码不符合规范（错误码 400）",
            NcmPhoneAuthApi.errorText("""{"code":400,"message":"手机号码不符合规范"}""", "发送失败")
        )
        assertEquals("服务器暂时不可用，请稍后重试", NcmPhoneAuthApi.errorText(null, "登录失败，检查验证码"))
    }

    @Test
    fun emptyInputRejectedBeforeNetwork() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        assertTrue(NcmPhoneAuthApi.sendCaptcha(ctx, "  ").isFailure)
        assertTrue(NcmPhoneAuthApi.loginByCaptcha(ctx, "", "123456").isFailure)
        assertTrue(NcmPhoneAuthApi.loginByCaptcha(ctx, "13800138000", "  ").isFailure)
        assertEquals(null, NcmPhoneAuthApi.verifyCookie(ctx, "   "))
    }

    @Test
    fun importedCookiePersistsLoginState() {
        val ctx = RuntimeEnvironment.getApplication()
        AuthCookieStore.clear(ctx)
        assertFalse(AuthCookieStore.isLoggedIn(ctx))
        val cookie = NcmPhoneAuthApi.normalizeCookie("__csrf=xyz; MUSIC_U=abc123")
        AuthCookieStore.save(ctx, cookie, "测试用户", "12345")
        assertTrue(AuthCookieStore.isLoggedIn(ctx))
        assertEquals("abc123", AuthCookieStore.musicU(cookie))
        assertEquals("测试用户", AuthCookieStore.nickname(ctx))
        assertEquals("12345", AuthCookieStore.uid(ctx))
        AuthCookieStore.clear(ctx)
        assertFalse(AuthCookieStore.isLoggedIn(ctx))
    }
}
