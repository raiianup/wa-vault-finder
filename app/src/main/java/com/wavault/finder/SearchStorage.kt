package com.wavault.finder

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

data class RecentSearch(
    val contactName: String,
    val keyword: String,
    val targetType: TargetType,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toNaturalLanguage(): String {
        val typeStr = if (targetType == TargetType.DOCS) "docs" else "links"
        return "$contactName $keyword $typeStr"
    }
}

class SearchStorage(private val prefs: SharedPreferences) {

    private val gson = Gson()
    private val type: Type = object : TypeToken<List<RecentSearch>>() {}.type
    private const val MAX_ITEMS = 20
    private const val KEY = "recent_searches"

    companion object {
        fun create(context: Context): SearchStorage {
            val prefs = context.getSharedPreferences("WA_VAULT_FINDER_PREFS", Context.MODE_PRIVATE)
            return SearchStorage(prefs)
        }
    }

    fun getRecentSearches(): List<RecentSearch> {
        val json = prefs.getString(KEY, "[]") ?: "[]"
        try {
            return gson.fromJson(json, type)
        } catch (e: Exception) {
            return emptyList()
        }
    }

    fun addSearch(search: RecentSearch) {
        val current = getRecentSearches().toMutableList()

        // Remove duplicate if exists
        current.removeIf { it.contactName == search.contactName && it.keyword == search.keyword && it.targetType == search.targetType }

        // Add to front
        current.add(0, search)

        // Limit size
        if (current.size > MAX_ITEMS) {
            current.removeLast()
        }

        prefs.edit().putString(KEY, gson.toJson(current)).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }
}