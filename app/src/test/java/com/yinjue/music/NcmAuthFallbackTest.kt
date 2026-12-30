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
    fun phoneValidation() {
        assertTrue(NcmPhoneAuthApi.isPhoneValid("13800138000"))
        assertFalse(NcmPhoneAuthApi.isPhoneValid("12800138000"))
        assertFalse(NcmPhoneAuthApi.isPhoneValid("1380013800"))
        assertFalse(NcmPhoneAuthApi.isPhoneValid("138001380000"))
        assertFalse(NcmPhoneAuthApi.isPhoneValid("1380013800a"))
    }

    @Test
    fun phoneNormalizationAndSpecificErrors() {
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("+86 138 0013 8000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("8613800138000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("138-0013-8000"))
        assertEquals("13800138000", NcmPhoneAuthApi.normalizePhone("１３８００１３８０００"))
        assertTrue(NcmPhoneAuthApi.isPhoneValid("+86 138 0013 8000"))
        assertEquals(null, NcmPhoneAuthApi.phoneError("8613800138000"))
        assertEquals(null, NcmPhoneAuthApi.phoneError("13800138000"))
        assertTrue(NcmPhoneAuthApi.phoneError("1380013800")!!.contains("11 位"))
        assertTrue(NcmPhoneAuthApi.phoneError("12800138000")!!.contains("第 2 位"))
        assertTrue(NcmPhoneAuthApi.phoneError("23800138000")!!.contains("以 1 开头"))
        assertTrue(NcmPhoneAuthApi.phoneError("  ")!!.contains("请输入手机号"))
    }

    @Test
    fun invalidInputRejectedBeforeNetwork() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        assertTrue(NcmPhoneAuthApi.sendCaptcha(ctx, "12345").isFailure)
        assertTrue(NcmPhoneAuthApi.loginByCaptcha(ctx, "12345", "123456").isFailure)
        assertTrue(NcmPhoneAuthApi.loginByCaptcha(ctx, "13800138000", "12").isFailure)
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
