package com.yinjue.music.util

import android.content.Context

/** 「换源解析」开关：播放/下载拿到空链接时，要不要去酷我、咪咕找同款。默认开 */
object ResolvePrefs {

    private const val PREFS = "yinjue_resolve"
    private const val KEY = "cross_source"

    fun enabled(context: Context): Boolean = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    }.getOrDefault(true)

    fun set(context: Context, on: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY, on).apply()
        }
    }
}
