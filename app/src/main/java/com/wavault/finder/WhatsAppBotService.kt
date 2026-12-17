package com.wavault.finder

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.os.buildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class BotPhase {
    IDLE,
    LAUNCHING_WHATSAPP,
    SEARCH_CONTACT,
    SELECT_CONTACT,
    OPEN_CONTACT_INFO,
    OPEN_MEDIA_SECTION,
    SELECT_TAB,
    FIND_AND_OPEN
}

class WhatsAppBotService : AccessibilityService() {

    companion object {
        const val TAG = "WhatsAppBotService"
        const val ACTION_START_SEARCH = "com.wavault.finder.START_SEARCH"
        const val ACTION_CANCEL = "com.wavault.finder.CANCEL"
        const val EXTRA_CONTACT = "contact"
        const val EXTRA_KEYWORD = "keyword"
        const val EXTRA_TARGET_TYPE = "target_type"
    }

    private var currentPhase: BotPhase = BotPhase.IDLE
    private var targetContact = ""
    private var targetKeyword = ""
    private var targetType: TargetType = TargetType.DOCS

    private val handler = Handler(Looper.getMainLooper())
    private val clickDebounceMs = 800L
    private val stateTimeoutMs = 12000L
    private val maxScrolls = 40
    private val maxUnchangedScrolls = 3

    private var lastClickTime = 0L
    private var scrollCount = 0
    private var unchangedScrollCount = 0
    private var lastVisibleTextSignature = ""
    private var currentTaskId = 0

    private val isProcessing = AtomicBoolean(false)
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var timeoutRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        setupAccessibilityServiceInfo()
    }

    private fun setupAccessibilityServiceInfo() {
        val info = AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.flags = AccessibilityServiceInfo.FLAG_DEFAULT or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = 100
        info.packageNames = arrayOf("com.whatsapp")
        info.canRetrieveWindowContent = true
        setServiceInfo(info)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (currentPhase == BotPhase.IDLE) return

        Log.d(TAG, "Event: ${event.eventType}, Package: ${event.packageName}, Class: ${event.className}")

        // Process the event on the main thread
        handler.post {
            processEvent(event)
        }
    }

    private fun processEvent(event: AccessibilityEvent) {
        when (currentPhase) {
            BotPhase.LAUNCHING_WHATSAPP -> handleLaunchingWhatsApp(event)
            BotPhase.SEARCH_CONTACT -> handleSearchContact(event)
            BotPhase.SELECT_CONTACT -> handleSelectContact(event)
            BotPhase.OPEN_CONTACT_INFO -> handleOpenContactInfo(event)
            BotPhase.OPEN_MEDIA_SECTION -> handleOpenMediaSection(event)
            BotPhase.SELECT_TAB -> handleSelectTab(event)
            BotPhase.FIND_AND_OPEN -> handleFindAndOpen(event)
            else -> {}
        }
    }

    override fun onInterrupt() {
        Log.i(TAG, "Service interrupted")
        cleanup()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) {
            when (intent.action) {
                ACTION_START_SEARCH -> {
                    val contact = intent.getStringExtra(EXTRA_CONTACT) ?: ""
                    val keyword = intent.getStringExtra(EXTRA_KEYWORD) ?: ""
                    val typeOrdinal = intent.getIntExtra(EXTRA_TARGET_TYPE, 0)
                    startSearch(contact, keyword, TargetType.values()[typeOrdinal])
                }
                ACTION_CANCEL -> cancel()
            }
        }
        return START_STICKY
    }

    fun startSearch(contact: String, keyword: String, type: TargetType) {
        if (isProcessing.getAndSet(true)) {
            BotStateHolder().setError("Already running a search")
            return
        }

        targetContact = contact
        targetKeyword = keyword
        targetType = type
        currentTaskId++

        Log.i(TAG, "Starting search: contact=$contact, keyword=$keyword, type=$type")
        BotStateHolder().updateStatus("Launching WhatsApp...")

        currentPhase = BotPhase.LAUNCHING_WHATSAPP
        resetTimeout()

        // Launch WhatsApp
        val launchIntent = packageManager.getLaunchIntentForPackage("com.whatsapp")
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            handleError("WhatsApp not installed")
        }
    }

    fun cancel() {
        Log.i(TAG, "Cancelling search")
        cleanup()
        BotStateHolder().cancel()
    }

    private fun cleanup() {
        isProcessing.set(false)
        currentPhase = BotPhase.IDLE
        handler.removeCallbacksAndMessages(null)
        scope.coroutineContext.cancelChildren()
        targetContact = ""
        targetKeyword = ""
        scrollCount = 0
        unchangedScrollCount = 0
        lastVisibleTextSignature = ""
    }

    private fun resetTimeout() {
        handler.removeCallbacksAndMessages(null)
        timeoutRunnable = {
            if (isProcessing.get()) {
                handleError("Operation timed out")
            }
        }
        handler.postDelayed(timeoutRunnable!!, stateTimeoutMs)
    }

    private fun handleError(message: String) {
        Log.e(TAG, "Error: $message")
        cleanup()
        BotStateHolder().setError(message)
    }

    private fun nextPhase(phase: BotPhase) {
        currentPhase = phase
        scrollCount = 0
        unchangedScrollCount = 0
        lastVisibleTextSignature = ""
        resetTimeout()
        Log.d(TAG, "Transitioned to phase: $phase")
    }

    private fun performClick(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false

        val now = System.currentTimeMillis()
        if (now - lastClickTime < clickDebounceMs) {
            return false
        }

        var clickableNode = node
        while (clickableNode != null && !clickableNode.isClickable) {
            clickableNode = clickableNode.parent
        }

        if (clickableNode != null && clickableNode.isClickable) {
            val result = clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (result) {
                lastClickTime = now
            }
            return result
        }
        return false
    }

    private fun setText(node: AccessibilityNodeInfo?, text: String): Boolean {
        if (node == null) return false

        // Try ACTION_SET_TEXT first (API 21+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return true
            }
        }

        // Fallback: Clipboard + PASTE
        if (node.isEditable && node.isFocused) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.primaryClip = ClipData.newPlainText("search_text", text)
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        return false
    }

    private fun findNodeByText(root: AccessibilityNodeInfo?, texts: Set<String>): AccessibilityNodeInfo? {
        if (root == null) return null

        val targetTexts = texts.map { it.lowercase() }

        fun checkNode(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            val text = node.text?.toString().lowercase() ?: ""
            val desc = node.contentDescription?.toString().lowercase() ?: ""
            return targetTexts.any { text.contains(it) || desc.contains(it) }
        }

        fun dfs(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (checkNode(node)) return node
            for (i in 0 until node.childCount) {
                val found = dfs(node.getChild(i))
                if (found != null) return found
            }
            return null
        }

        return dfs(root)
    }

    private fun findNodesByText(root: AccessibilityNodeInfo?, texts: Set<String>): List<AccessibilityNodeInfo> {
        val results = mutableListOf<AccessibilityNodeInfo>()
        if (root == null) return results

        val targetTexts = texts.map { it.lowercase() }

        fun checkNode(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            val text = node.text?.toString().lowercase() ?: ""
            val desc = node.contentDescription?.toString().lowercase() ?: ""
            return targetTexts.any { text.contains(it) || desc.contains(it) }
        }

        fun dfs(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (checkNode(node)) results.add(node)
            for (i in 0 until node.childCount) {
                dfs(node.getChild(i))
            }
        }

        dfs(root)
        return results
    }

    private fun getVisibleTextSignature(root: AccessibilityNodeInfo?): String {
        if (root == null) return ""
        val builder = StringBuilder()

        fun dfs(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val text = node.text?.toString() ?: ""
            if (text.isNotBlank()) builder.append(text).append("|")
            for (i in 0 until node.childCount) {
                dfs(node.getChild(i))
            }
        }

        dfs(root)
        return builder.toString()
    }

    // Phase Handlers

    private fun handleLaunchingWhatsApp(event: AccessibilityEvent) {
        if ("com.whatsapp".equals(event.packageName?.toString())) {
            BotStateHolder().updateStatus("WhatsApp opened. Searching for contact...")
            nextPhase(BotPhase.SEARCH_CONTACT)
        }
    }

    private fun handleSearchContact(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        // Find search field
        val searchLabels = setOf(WhatsAppLabels.searchLabel(this))
        val searchNode = findNodeByText(root, searchLabels)

        if (searchNode != null && (searchNode.isFocusable || searchNode.isEditable)) {
            searchNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val success = setText(searchNode, targetContact)
            if (success) {
                BotStateHolder().updateStatus("Contact entered. Selecting chat...")
                nextPhase(BotPhase.SELECT_CONTACT)
            }
        } else if (searchNode == null) {
            // Try to find any editable text field
            val editableNodes = mutableListOf<AccessibilityNodeInfo>()
            fun collectEditable(node: AccessibilityNodeInfo?) {
                node?.let {
                    if (it.isEditable) editableNodes.add(it)
                    for (i in 0 until it.childCount) collectEditable(it.getChild(i))
                }
            }
            collectEditable(root)

            if (editableNodes.isNotEmpty()) {
                setText(editableNodes[0], targetContact)
                BotStateHolder().updateStatus("Contact entered. Selecting chat...")
                nextPhase(BotPhase.SELECT_CONTACT)
            }
        }
    }

    private fun handleSelectContact(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        // Find the contact in chat list
        val contactNodes = findNodesByText(root, setOf(targetContact.lowercase()))

        for (node in contactNodes) {
            val clickable = node
            var current = node
            while (current != null && !current.isClickable) {
                current = current.parent
            }
            if (current != null && current.isClickable) {
                if (performClick(current)) {
                    BotStateHolder().updateStatus("Chat opened. Opening contact info...")
                    nextPhase(BotPhase.OPEN_CONTACT_INFO)
                    return
                }
            }
        }
    }

    private fun handleOpenContactInfo(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        // Look for contact/group header (usually at top, clickable)
        val headerLabels = setOf(targetContact.lowercase(), "group info", "contact info", "view group")
        val headerNode = findNodeByText(root, headerLabels)

        if (headerNode != null) {
            var clickable = headerNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder().updateStatus("Opening Media, links, and docs...")
                nextPhase(BotPhase.OPEN_MEDIA_SECTION)
                return
            }
        }

        // Alternative: Look for "Media, links, and docs" directly
        val mediaLabels = setOf(WhatsAppLabels.mediaLinksAndDocsLabel(this).lowercase())
        val mediaNode = findNodeByText(root, mediaLabels)
        if (mediaNode != null) {
            var clickable = mediaNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder().updateStatus("Selecting ${targetType.name} tab...")
                nextPhase(BotPhase.SELECT_TAB)
            }
        }
    }

    private fun handleOpenMediaSection(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        val mediaLabels = setOf(WhatsAppLabels.mediaLinksAndDocsLabel(this).lowercase())
        val mediaNode = findNodeByText(root, mediaLabels)

        if (mediaNode != null) {
            var clickable = mediaNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder().updateStatus("Selecting ${targetType.name} tab...")
                nextPhase(BotPhase.SELECT_TAB)
            }
        }
    }

    private fun handleSelectTab(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        val tabLabel = if (targetType == TargetType.DOCS) {
            WhatsAppLabels.docsTabLabel(this).lowercase()
        } else {
            WhatsAppLabels.linksTabLabel(this).lowercase()
        }

        val tabNodes = findNodesByText(root, setOf(tabLabel))

        for (node in tabNodes) {
            var clickable = node
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder().updateStatus("Scanning for \"$targetKeyword\"...")
                nextPhase(BotPhase.FIND_AND_OPEN)
                return
            }
        }
    }

    private fun handleFindAndOpen(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return

        // Check for scroll loop
        val currentSignature = getVisibleTextSignature(root)
        if (currentSignature == lastVisibleTextSignature) {
            unchangedScrollCount++
            if (unchangedScrollCount >= maxUnchangedScrolls) {
                handleError("No matching ${targetType.name.toLowerCase()} found: \"$targetKeyword\"")
                return
            }
        } else {
            unchangedScrollCount = 0
            lastVisibleTextSignature = currentSignature
        }

        scrollCount++
        if (scrollCount > maxScrolls) {
            handleError("Max scrolls reached. No matching ${targetType.name.toLowerCase()} found.")
            return
        }

        // Token-based matching
        val keywordTokens = targetKeyword.lowercase().split("\\s+".toRegex()).filter { it.isNotBlank() }

        val candidateNodes = mutableListOf<AccessibilityNodeInfo>()
        fun collectCandidates(node: AccessibilityNodeInfo?) {
            node?.let {
                val text = it.text?.toString().lowercase() ?: ""
                val desc = it.contentDescription?.toString().lowercase() ?: ""
                val combined = "$text $desc"

                // Token-based match: all tokens must be present
                val matches = keywordTokens.all { token -> combined.contains(token) }

                if (matches && (it.isClickable || it.parent?.isClickable == true)) {
                    candidateNodes.add(it)
                }
                for (i in 0 until it.childCount) collectCandidates(it.getChild(i))
            }
        }
        collectCandidates(root)

        if (candidateNodes.isNotEmpty()) {
            // Click the first match
            var clickable = candidateNodes[0]
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder().setCompleted()
                cleanup()
                return
            }
        }

        // Scroll down
        val scrollableNodes = mutableListOf<AccessibilityNodeInfo>()
        fun findScrollable(node: AccessibilityNodeInfo?) {
            node?.let {
                if (it.isScrollable) scrollableNodes.add(it)
                for (i in 0 until it.childCount) findScrollable(it.getChild(i))
            }
        }
        findScrollable(root)

        for (scrollNode in scrollableNodes) {
            scrollNode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            break
        }
    }
}