package com.audiobox.player.data

import android.content.Context
import org.json.JSONArray

object SearchHistoryPolicy {
    fun add(history: List<String>, query: String): List<String> {
        val clean = query.trim()
        if (clean.isEmpty()) return history
        return (listOf(clean) + history.filterNot { it.equals(clean, ignoreCase = true) }).take(12)
    }
    fun remove(history: List<String>, query: String) = history.filterNot { it.equals(query, ignoreCase = true) }
}

class SearchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    fun read(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("queries", "[]"))
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())
    fun write(history: List<String>) { prefs.edit().putString("queries", JSONArray(history).toString()).apply() }
}
