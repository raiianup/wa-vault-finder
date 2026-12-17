package com.wavault.finder

import android.content.Context
import android.content.res.Resources

object WhatsAppLabels {

    fun searchLabel(context: Context): String = getString(context, "wa_search_placeholder", "Search")

    fun mediaLinksAndDocsLabel(context: Context): String =
        getString(context, "wa_media_links_docs", "Media, links, and docs")

    fun docsTabLabel(context: Context): String = getString(context, "wa_docs_tab", "Docs")

    fun linksTabLabel(context: Context): String = getString(context, "wa_links_tab", "Links")

    fun navigateUpLabel(context: Context): String = getString(context, "wa_navigate_up", "Navigate up")

    fun tapToOpenLabel(context: Context): String = getString(context, "wa_tap_to_open", "Tap to open")

    private fun getString(context: Context, stringName: String, fallback: String): String {
        return try {
            val res: Resources = context.resources
            val pkg = context.packageName
            val id = res.getIdentifier(stringName, "string", pkg)
            if (id != 0) res.getString(id) else fallback
        } catch (e: Exception) {
            fallback
        }
    }

    fun allLabels(context: Context): Set<String> = setOf(
        searchLabel(context),
        mediaLinksAndDocsLabel(context),
        docsTabLabel(context),
        linksTabLabel(context),
        navigateUpLabel(context),
        tapToOpenLabel(context)
    ).filter { it.isNotBlank() }.toSet()
}