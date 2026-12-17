package com.wavault.finder

import java.util.Locale

enum class TargetType {
    DOCS,
    LINKS
}

data class SearchTask(
    val contactName: String,
    val keyword: String,
    val targetType: TargetType
)

object CommandParser {

    private val SEARCH_TRIGGERS = setOf(
        "open", "find", "kholo", "search", "get", "show", "khoj", "dhundho"
    )

    private val DOC_KEYWORDS = setOf(
        "pdf", "doc", "document", "file", "notes", "note", "ppt", "pptx",
        "xls", "xlsx", "txt", "csv", "zip", "rar", "apk"
    )

    private val LINK_KEYWORDS = setOf(
        "link", "url", "website", "site", "webpage", "page"
    )

    private val CONTACT_TRIGGERS = setOf(
        "ke chat se", "ki chat se", "ke chat mein", "ki chat mein",
        "se chat", "ki chat", "ke group", "ka group", "ka chat",
        "from", "in", "chat", "group"
    )

    fun parse(input: String): SearchTask? {
        if (input.isNullOrBlank()) return null

        val normalized = input.lowercase(Locale.ROOT).trim()
        val tokens = normalized.split("\\s+".toRegex()).filter { it.isNotBlank() }

        if (tokens.isEmpty()) return null

        // Check for search triggers
        val hasSearchTrigger = tokens.any { SEARCH_TRIGGERS.contains(it) }
        if (!hasSearchTrigger) return null

        // Detect target type (DOCS or LINKS)
        var targetType: TargetType = TargetType.DOCS
        var targetTypeIndex = -1

        for (i in tokens.indices) {
            if (DOC_KEYWORDS.contains(tokens[i])) {
                targetType = TargetType.DOCS
                targetTypeIndex = i
                break
            } else if (LINK_KEYWORDS.contains(tokens[i])) {
                targetType = TargetType.LINKS
                targetTypeIndex = i
                break
            }
        }

        // Extract contact name and keyword
        val (contactName, keyword) = extractContactAndKeyword(normalized, tokens, targetTypeIndex)

        if (contactName.isBlank() || keyword.isBlank()) {
            return null
        }

        return SearchTask(
            contactName = contactName,
            keyword = keyword,
            targetType = targetType
        )
    }

    private fun extractContactAndKeyword(
        normalized: String,
        tokens: List<String>,
        targetTypeIndex: Int
    ): Pair<String, String> {
        // Find contact trigger position
        var contactTriggerIndex = -1
        var contactTriggerLen = 0

        for (i in tokens.indices) {
            // Check multi-word triggers
            for (trigger in CONTACT_TRIGGERS) {
                val triggerWords = trigger.split(" ")
                if (i + triggerWords.size <= tokens.size) {
                    val slice = tokens.subList(i, i + triggerWords.size).joinToString(" ")
                    if (slice == trigger) {
                        contactTriggerIndex = i
                        contactTriggerLen = triggerWords.size
                        break
                    }
                }
            }
            if (contactTriggerIndex != -1) break
        }

        if (contactTriggerIndex == -1) {
            return Pair("", "")
        }

        // Contact name is before the trigger
        val contactTokens = tokens.subList(0, contactTriggerIndex)
            .filter { it !in SEARCH_TRIGGERS && it !in DOC_KEYWORDS && it !in LINK_KEYWORDS }
        val contactName = contactTokens.joinToString(" ")

        // Keyword is after the trigger and before target type (if found)
        var keywordStart = contactTriggerIndex + contactTriggerLen
        var keywordEnd = if (targetTypeIndex != -1) targetTypeIndex else tokens.size

        // Skip any remaining search triggers in keyword area
        val keywordTokens = tokens.subList(keywordStart, keywordEnd)
            .filter { it !in SEARCH_TRIGGERS && it !in DOC_KEYWORDS && it !in LINK_KEYWORDS }
        val keyword = keywordTokens.joinToString(" ")

        return Pair(contactName, keyword)
    }

    fun parseWithFallback(
        contactName: String,
        keyword: String,
        targetType: TargetType
    ): SearchTask {
        return SearchTask(
            contactName = contactName.trim(),
            keyword = keyword.trim(),
            targetType = targetType
        )
    }
}