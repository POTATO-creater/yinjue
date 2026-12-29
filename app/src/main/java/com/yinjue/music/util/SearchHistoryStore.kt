package com.yinjue.music.util

import android.content.Context

/** 搜索历史本地持久化：最近 10 条，按时间倒序，可单条删除或清空 */
object SearchHistoryStore {

    private const val PREFS = "yinjue_search_history"
    private const val KEY_LIST = "words"
    private const val MAX = 10

    fun all(context: Context): List<String> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LIST, "").orEmpty()
        if (raw.isBlank()) emptyList()
        else raw.split("\n").filter { it.isNotBlank() }.take(MAX)
    }.getOrDefault(emptyList())

    fun add(context: Context, word: String) {
        val w = word.trim()
        if (w.isBlank()) return
        val next = (listOf(w) + all(context).filter { it != w }).take(MAX)
        save(context, next)
    }

    fun remove(context: Context, word: String) {
        save(context, all(context).filter { it != word })
    }

    fun clear(context: Context) {
        save(context, emptyList())
    }

    private fun save(context: Context, list: List<String>) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_LIST, list.joinToString("\n")).apply()
        }
    }
}
