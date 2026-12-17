package com.wavault.finder

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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

    companion object {
        private const val MAX_ITEMS = 20
        private const val KEY = "recent_searches"

        fun create(context: Context): SearchStorage {
            val prefs = context.getSharedPreferences("WA_VAULT_FINDER_PREFS", Context.MODE_PRIVATE)
            return SearchStorage(prefs)
        }
    }

    fun getRecentSearches(): List<RecentSearch> {
        val json = prefs.getString(KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val contactName = obj.optString("contactName", "")
                    val keyword = obj.optString("keyword", "")
                    val typeName = obj.optString("targetType", TargetType.DOCS.name)
                    val targetType = runCatching { TargetType.valueOf(typeName) }
                        .getOrDefault(TargetType.DOCS)
                    val timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    if (contactName.isNotBlank() && keyword.isNotBlank()) {
                        add(RecentSearch(contactName, keyword, targetType, timestamp))
                    }
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun addSearch(search: RecentSearch) {
        val current = getRecentSearches().toMutableList()
        current.removeAll {
            it.contactName == search.contactName &&
                it.keyword == search.keyword &&
                it.targetType == search.targetType
        }
        current.add(0, search)
        while (current.size > MAX_ITEMS) {
            current.removeAt(current.lastIndex)
        }

        val array = JSONArray()
        for (item in current) {
            val obj = JSONObject().apply {
                put("contactName", item.contactName)
                put("keyword", item.keyword)
                put("targetType", item.targetType.name)
                put("timestamp", item.timestamp)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }
}