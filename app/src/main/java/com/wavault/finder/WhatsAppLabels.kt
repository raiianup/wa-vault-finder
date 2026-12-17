package com.wavault.finder

import android.content.Context
import android.content.res.Resources

/**
 * Centralized WhatsApp UI label store.
 * Update these strings in one place when WhatsApp UI text changes.
 * All lookups are case-insensitive and support both text and contentDescription.
 */
object WhatsAppLabels {

    /** The main search bar text/contentDescription in WhatsApp's main screen */
    fun searchLabel(context: Context): String = getString(context, "wa_search_placeholder", "Search")

    /** The "Media, links, and docs" button in contact/group info screen */
    fun mediaLinksAndDocsLabel(context: Context): String = getString(context, "wa_media_links_docs", "Media, links, and docs")

    /** The "Docs" tab label in the Media, links, and docs screen */
    fun docsTabLabel(context: Context): String = getString(context, "wa_docs_tab", "Docs")

    /** The "Links" tab label in the Media, links, and docs screen */
    fun linksTabLabel(context: Context): String = getString(context, "wa_links_tab", "Links")

    /** The "Navigate up" / back button contentDescription */
    fun navigateUpLabel(context: Context): String = getString(context, "wa_navigate_up", "Navigate up")

    /** Generic "Tap to open" pattern for clickable items */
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

    /**
     * All labels that the service needs to find, exposed for testing.
     * This list is built from the string resources above.
     */
    fun allLabels(context: Context): Set<String> = setOf(
        searchLabel(context),
        mediaLinksAndDocsLabel(context),
        docsTabLabel(context),
        linksTabLabel(context),
        navigateUpLabel(context),
        tapToOpenLabel(context)
    ).filter { it.isNotBlank() }
}