package com.yinjue.music.util

import android.content.Context

/**
 * 解析链路与旧网关的持久化配置。
 *
 * 解析链路固定为三段，按顺序兜底（可在「我的 → 解析链路」里增删）：
 * 1. legacy —— 最早的 nxvav 签名接口（本地 HMAC 签名，v1.0.3 起就在用）
 * 2. self   —— 自建 yinjue-api（酷我 / 咪咕 / 网易云聚合，服务端可随时换源）
 * 3. doc    —— docs.nxvav.cn 文档接口（search 直接返回带 auth 的 url / lrc / pic）
 *
 * 自建服务地址与分享码由用户保存，域名变化不必重新发版。
 *
 * PRIMARY / BACKUP / current 是旧版「登录网关」开关，只为旧代码兼容保留：
 * 登录相关能力依赖已停服的 altare 网关，默认仍为 PRIMARY（关闭）。
 */
object ApiSourceStore {

    private const val PREFS = "yinjue_api_source"
    private const val KEY_SOURCE = "source"
    private const val KEY_SELF_BASE = "self_base"
    private const val KEY_SELF_CODE = "self_code"
    private const val KEY_CHAIN = "chain"
    private const val KEY_BACKUP = "backup_base"

    const val PRIMARY = "primary"
    const val BACKUP = "backup"

    const val LEGACY = "legacy"
    const val SELF = "self"
    const val DOC = "doc"

    /** 沙箱托管地址（可能失效，失效就在 App 里改成自己的域名） */
    const val DEFAULT_SELF_BASE = "https://aedcb33e076d9a206.app.workbuddy.host"
    const val DEFAULT_SELF_CODE = "E77ZF757GY"

    /** 登录用的旧 NCM 网关 */
    const val DEFAULT_BACKUP_BASE = "https://t-x5hy5w5y.go.altare.global"

    const val DEFAULT_CHAIN = "$LEGACY,$SELF,$DOC"

    data class Option(val id: String, val label: String, val summary: String)

    val chainOptions: List<Option> = listOf(
        Option(LEGACY, "最早签名源", "nxvav 接口 + 本地 HMAC 签名，第一顺位"),
        Option(SELF, "自建 yinjue-api", "酷我 / 咪咕 / 网易云聚合，服务端换源"),
        Option(DOC, "nxvav 文档接口", "search 返回自带签名的直链，最后兜底")
    )

    // ---------------- 解析链路 ----------------

    /** 当前启用的链路，按顺序；空或非法时回退默认 */
    fun chain(context: Context): List<String> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CHAIN, DEFAULT_CHAIN).orEmpty()
        val picked = raw.split(",").map { it.trim().lowercase() }
            .filter { id -> chainOptions.any { it.id == id } }
        picked.ifEmpty { DEFAULT_CHAIN.split(",") }
    }.getOrDefault(DEFAULT_CHAIN.split(","))

    fun setChain(context: Context, ids: List<String>) {
        val clean = ids.filter { id -> chainOptions.any { it.id == id } }
        if (clean.isEmpty()) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_CHAIN, clean.joinToString(",")).apply()
        }
    }

    /** 启用 / 关闭某一段；最后一段不允许关闭 */
    fun toggle(context: Context, id: String) {
        val cur = chain(context).toMutableList()
        if (id in cur) {
            if (cur.size > 1) cur.remove(id)
        } else {
            cur.add(id)
        }
        setChain(context, cur)
    }

    /** 形如「最早签名源 → 自建 yinjue-api → nxvav 文档接口」 */
    fun chainLabel(context: Context): String =
        chain(context).map { id ->
            chainOptions.firstOrNull { it.id == id }?.label ?: id
        }.joinToString(" → ")

    // ---------------- 自建服务 ----------------

    fun selfBase(context: Context): String = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELF_BASE, "").orEmpty().trim().trimEnd('/')
        if (raw.startsWith("http")) raw else DEFAULT_SELF_BASE
    }.getOrDefault(DEFAULT_SELF_BASE)

    fun selfCode(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELF_CODE, DEFAULT_SELF_CODE).orEmpty().trim()
    }.getOrDefault(DEFAULT_SELF_CODE)

    fun setSelf(context: Context, base: String, code: String) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SELF_BASE, base.trim().trimEnd('/'))
                .putString(KEY_SELF_CODE, code.trim())
                .apply()
        }
    }

    // ---------------- 旧版登录网关（兼容保留） ----------------

    fun current(context: Context): String = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SOURCE, PRIMARY) ?: PRIMARY
    }.getOrDefault(PRIMARY)

    fun set(context: Context, id: String) {
        if (id != PRIMARY && id != BACKUP) return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SOURCE, id).apply()
        }
    }

    fun backupBase(context: Context): String = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BACKUP, "").orEmpty().trim().trimEnd('/')
        if (raw.startsWith("http")) raw else DEFAULT_BACKUP_BASE
    }.getOrDefault(DEFAULT_BACKUP_BASE)

    fun setBackupBase(context: Context, url: String) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_BACKUP, url.trim().trimEnd('/')).apply()
        }
    }
}
