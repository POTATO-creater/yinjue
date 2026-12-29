package com.yinjue.music.data.model

/** 扫码登录轮询结果：800 过期 / 801 待扫码 / 802 已扫待确认 / 803 成功 */
data class QrCheck(
    val code: Int,
    val message: String = "",
    val cookie: String = ""
) {
    val pending: Boolean get() = code == 801 || code == 802
    val expired: Boolean get() = code == 800
    val success: Boolean get() = code == 803 && cookie.isNotBlank()
}
