package com.yinjue.music

import com.yinjue.music.util.ApiSourceStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ApiSourceStoreTest {

    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test
    fun defaultsToPrimary() {
        ctx.getSharedPreferences("yinjue_api_source", 0).edit().clear().commit()
        check(ApiSourceStore.current(ctx) == ApiSourceStore.PRIMARY) { "默认应为主源" }
        check(ApiSourceStore.backupBase(ctx) == ApiSourceStore.DEFAULT_BACKUP_BASE) { "默认备用源地址错误" }
    }

    @Test
    fun switchAndRememberBackupBase() {
        ApiSourceStore.set(ctx, ApiSourceStore.BACKUP)
        check(ApiSourceStore.current(ctx) == ApiSourceStore.BACKUP) { "切换备用源失败" }
        check(ApiSourceStore.labelOf(ctx).contains("备用源")) { "标签应显示备用源" }

        ApiSourceStore.setBackupBase(ctx, "https://example.com/ncm/")
        check(ApiSourceStore.backupBase(ctx) == "https://example.com/ncm") { "应去掉末尾斜杠" }

        ApiSourceStore.setBackupBase(ctx, "")
        check(ApiSourceStore.backupBase(ctx) == ApiSourceStore.DEFAULT_BACKUP_BASE) { "清空应恢复默认" }

        ApiSourceStore.set(ctx, "unknown")
        check(ApiSourceStore.current(ctx) == ApiSourceStore.BACKUP) { "非法值不应覆盖" }
        ApiSourceStore.set(ctx, ApiSourceStore.PRIMARY)
        check(ApiSourceStore.current(ctx) == ApiSourceStore.PRIMARY) { "切回主源失败" }
    }
}
