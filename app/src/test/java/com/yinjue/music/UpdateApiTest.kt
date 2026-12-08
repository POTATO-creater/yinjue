package com.yinjue.music

import com.yinjue.music.data.remote.UpdateApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新清单解析。
 *
 * 这份清单是人工维护的（放在 GitHub / 对象存储上），
 * 少个字段、多写个逗号都是常事。规则只有一条：**解析失败就返回 null，绝不抛异常**。
 * 抛异常的话，点一下「检查更新」就把 App 弄崩了，比没有更新功能还糟。
 */
class UpdateApiTest {

    @Test
    fun parsesNormalManifest() {
        val json = """
            {
              "versionCode": 6,
              "versionName": "1.0.5",
              "url": "https://example.com/yinjue-1.0.5.apk",
              "size": 3709750,
              "changelog": "修复启动闪退\n新增应用内更新",
              "force": false
            }
        """.trimIndent()

        val info = UpdateApi.parse(json)
        assertNotNull(info)
        assertEquals(6, info!!.versionCode)
        assertEquals("1.0.5", info.versionName)
        assertEquals(3709750L, info.size)
        assertTrue(info.changelog.contains("应用内更新"))
        assertEquals("3.5 MB", info.sizeText())
    }

    @Test
    fun toleratesMissingFields() {
        // 最简清单：只有版本号和下载地址也应该能认
        val info = UpdateApi.parse("""{"versionCode":9,"url":"https://example.com/a.apk"}""")
        assertNotNull(info)
        assertEquals(9, info!!.versionCode)
        assertEquals("", info.versionName)
        assertEquals(0L, info.size)
        assertEquals("未知大小", info.sizeText())
    }

    @Test
    fun rejectsGarbage() {
        assertNull(UpdateApi.parse(null))
        assertNull(UpdateApi.parse(""))
        assertNull(UpdateApi.parse("not a json"))
        assertNull(UpdateApi.parse("[1,2,3]"))
    }
}
