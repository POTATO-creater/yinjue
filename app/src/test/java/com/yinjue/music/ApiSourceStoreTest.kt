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
    fun defaultChainIsLegacyThenSelfThenDoc() {
        ctx.getSharedPreferences("yinjue_api_source", 0).edit().clear().commit()
        check(ApiSourceStore.chain(ctx) == listOf(ApiSourceStore.LEGACY, ApiSourceStore.SELF, ApiSourceStore.DOC)) {
            "默认链路应为 最早签名源 → 自建 → 文档接口"
        }
        check(ApiSourceStore.chainLabel(ctx).startsWith("最早签名源")) { "链路文案不对" }
        check(ApiSourceStore.selfBase(ctx) == ApiSourceStore.DEFAULT_SELF_BASE) { "默认自建地址错误" }
        check(ApiSourceStore.selfCode(ctx) == ApiSourceStore.DEFAULT_SELF_CODE) { "默认分享码错误" }
    }

    @Test
    fun toggleKeepsAtLeastOneStage() {
        ctx.getSharedPreferences("yinjue_api_source", 0).edit().clear().commit()
        ApiSourceStore.toggle(ctx, ApiSourceStore.SELF)
        check(ApiSourceStore.SELF !in ApiSourceStore.chain(ctx)) { "关闭自建失败" }
        // 关到只剩一段后，再关也不生效
        ApiSourceStore.toggle(ctx, ApiSourceStore.LEGACY)
        ApiSourceStore.toggle(ctx, ApiSourceStore.DOC)
        check(ApiSourceStore.chain(ctx).size == 1) { "链路至少要保留一段" }
        ApiSourceStore.setChain(ctx, listOf(ApiSourceStore.LEGACY, ApiSourceStore.SELF, ApiSourceStore.DOC))
    }

    @Test
    fun saveSelfBaseAndCode() {
        ApiSourceStore.setSelf(ctx, "https://example.com/api/", "abc123")
        check(ApiSourceStore.selfBase(ctx) == "https://example.com/api") { "应去掉末尾斜杠" }
        check(ApiSourceStore.selfCode(ctx) == "abc123")
        ApiSourceStore.setSelf(ctx, "", "")
        check(ApiSourceStore.selfBase(ctx) == ApiSourceStore.DEFAULT_SELF_BASE) { "留空应回退默认地址" }
    }

    @Test
    fun loginGatewayStaysOnSeparateKey() {
        ctx.getSharedPreferences("yinjue_api_source", 0).edit().clear().commit()
        check(ApiSourceStore.backupBase(ctx) == ApiSourceStore.DEFAULT_BACKUP_BASE)
        check(ApiSourceStore.current(ctx) == ApiSourceStore.PRIMARY)
        ApiSourceStore.setBackupBase(ctx, "https://ncm.example.com/")
        check(ApiSourceStore.backupBase(ctx) == "https://ncm.example.com")
        ctx.getSharedPreferences("yinjue_api_source", 0).edit().clear().commit()
    }
}
