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

    private val FILLER_WORDS = setOf(
        "karo", "kro", "do", "dijiye", "please", "pls"
    )

    private val DOC_KEYWORDS = setOf(
        "pdf", "doc", "document", "file", "notes", "note", "ppt", "pptx",
        "xls", "xlsx", "txt", "csv", "zip", "rar", "apk"
    )

    private val LINK_KEYWORDS = setOf(
        "link", "url", "website", "site", "webpage", "page"
    )

    // Ordered longest-first so multi-word phrases like "ki chat se" win before shorter ones.
    private val HINGLISH_CONNECTORS = listOf(
        "ke chat se", "ki chat se", "ka chat se",
        "ke chat mein", "ki chat mein", "ka chat mein",
        "ke chat me", "ki chat me", "ka chat me",
        "ke group se", "ki group se", "ka group se",
        "ke group mein", "ki group mein", "ka group mein",
        "ke group me", "ki group me", "ka group me",
        "chat se", "chat mein", "chat me",
        "group se", "group mein", "group me",
        "ke chat", "ki chat", "ka chat",
        "ke group", "ki group", "ka group",
        "se", "mein"
    ).map { it.split(" ") }

    private val ENGLISH_CONNECTORS = listOf("from", "in")

    fun parse(input: String): SearchTask? {
        if (input.isBlank()) return null

        val normalized = input.lowercase(Locale.ROOT).trim()
        val tokens = normalized.split("\\s+".toRegex()).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        val hasSearchTrigger = tokens.any { it in SEARCH_TRIGGERS }
        if (!hasSearchTrigger) return null

        val (contactTokens, keywordTokens) = splitContactAndKeyword(tokens) ?: return null

        val contactName = contactTokens
            .filter { it !in SEARCH_TRIGGERS && it !in FILLER_WORDS }
            .joinToString(" ")
            .trim()

        var targetType = TargetType.DOCS
        var matchedTargetWord: String? = null
        for (token in keywordTokens) {
            if (token in DOC_KEYWORDS) {
                targetType = TargetType.DOCS
                matchedTargetWord = token
                break
            } else if (token in LINK_KEYWORDS) {
                targetType = TargetType.LINKS
                matchedTargetWord = token
                break
            }
        }

        val filteredKeyword = keywordTokens
            .filter {
                it !in SEARCH_TRIGGERS &&
                    it !in FILLER_WORDS &&
                    it !in DOC_KEYWORDS &&
                    it !in LINK_KEYWORDS
            }
            .joinToString(" ")
            .trim()

        val keyword = filteredKeyword.ifBlank { matchedTargetWord ?: "" }

        if (contactName.isBlank() || keyword.isBlank()) {
            return null
        }

        return SearchTask(
            contactName = contactName,
            keyword = keyword,
            targetType = targetType
        )
    }

    private fun splitContactAndKeyword(tokens: List<String>): Pair<List<String>, List<String>>? {
        // Hinglish pattern: "<contact> <connector> <keyword/type> [trigger]"
        for (connector in HINGLISH_CONNECTORS) {
            val size = connector.size
            for (i in 0..(tokens.size - size)) {
                if (tokens.subList(i, i + size) == connector) {
                    return Pair(tokens.subList(0, i), tokens.subList(i + size, tokens.size))
                }
            }
        }

        // English pattern: "<trigger> <keyword/type> from|in <contact> [chat]"
        for (connector in ENGLISH_CONNECTORS) {
            val idx = tokens.indexOf(connector)
            if (idx != -1) {
                val rawContactPart = tokens.subList(idx + 1, tokens.size)
                val contactPart = if (rawContactPart.lastOrNull() == "chat") {
                    rawContactPart.dropLast(1)
                } else {
                    rawContactPart
                }
                return Pair(contactPart, tokens.subList(0, idx))
            }
        }

        return null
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