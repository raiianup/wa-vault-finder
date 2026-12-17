package com.wavault.finder

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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

        private var instanceRef: WeakReference<WhatsAppBotService>? = null
        val activeInstance: WhatsAppBotService?
            get() = instanceRef?.get()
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

    private val isProcessing = AtomicBoolean(false)
    private var timeoutRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.flags = AccessibilityServiceInfo.DEFAULT or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.notificationTimeout = 100
        info.packageNames = arrayOf("com.whatsapp")
        serviceInfo = info
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (activeInstance === this) instanceRef = null
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeInstance === this) instanceRef = null
        cleanup()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (currentPhase == BotPhase.IDLE) return

        val eventPackage = event.packageName?.toString()
        Log.d(TAG, "Event: ${event.eventType}, Package: $eventPackage, Class: ${event.className}")

        handler.post {
            processEvent(eventPackage)
        }
    }

    private fun processEvent(eventPackage: String?) {
        when (currentPhase) {
            BotPhase.LAUNCHING_WHATSAPP -> handleLaunchingWhatsApp(eventPackage)
            BotPhase.SEARCH_CONTACT -> handleSearchContact()
            BotPhase.SELECT_CONTACT -> handleSelectContact()
            BotPhase.OPEN_CONTACT_INFO -> handleOpenContactInfo()
            BotPhase.OPEN_MEDIA_SECTION -> handleOpenMediaSection()
            BotPhase.SELECT_TAB -> handleSelectTab()
            BotPhase.FIND_AND_OPEN -> handleFindAndOpen()
            BotPhase.IDLE -> Unit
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
                    val type = TargetType.values().getOrElse(typeOrdinal) { TargetType.DOCS }
                    startSearch(contact, keyword, type)
                }
                ACTION_CANCEL -> cancel()
            }
        }
        return START_STICKY
    }

    fun startSearch(contact: String, keyword: String, type: TargetType) {
        if (isProcessing.getAndSet(true)) {
            BotStateHolder.setError("Already running a search")
            return
        }

        targetContact = contact
        targetKeyword = keyword
        targetType = type

        Log.i(TAG, "Starting search: contact=$contact, keyword=$keyword, type=$type")
        BotStateHolder.updateStatus("Launching WhatsApp...")

        currentPhase = BotPhase.LAUNCHING_WHATSAPP
        resetTimeout()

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
        BotStateHolder.cancel()
    }

    private fun cleanup() {
        isProcessing.set(false)
        currentPhase = BotPhase.IDLE
        timeoutRunnable = null
        handler.removeCallbacksAndMessages(null)
        targetContact = ""
        targetKeyword = ""
        scrollCount = 0
        unchangedScrollCount = 0
        lastVisibleTextSignature = ""
    }

    private fun resetTimeout() {
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable {
            if (isProcessing.get()) {
                handleError("Operation timed out")
            }
        }
        timeoutRunnable = runnable
        handler.postDelayed(runnable, stateTimeoutMs)
    }

    private fun handleError(message: String) {
        Log.e(TAG, "Error: $message")
        cleanup()
        BotStateHolder.setError(message)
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

        var clickableNode: AccessibilityNodeInfo? = node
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

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }

        if (node.isEditable && node.isFocused) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("search_text", text))
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        return false
    }

    private fun findNodeByText(root: AccessibilityNodeInfo?, texts: Set<String>): AccessibilityNodeInfo? {
        if (root == null) return null
        val targetTexts = texts.map { it.lowercase(Locale.ROOT) }

        fun checkNode(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            val text = node.text?.toString()?.lowercase(Locale.ROOT) ?: ""
            val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT) ?: ""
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
        val targetTexts = texts.map { it.lowercase(Locale.ROOT) }

        fun checkNode(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            val text = node.text?.toString()?.lowercase(Locale.ROOT) ?: ""
            val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT) ?: ""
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

    private fun handleLaunchingWhatsApp(eventPackage: String?) {
        if (eventPackage == "com.whatsapp") {
            BotStateHolder.updateStatus("WhatsApp opened. Searching for contact...")
            nextPhase(BotPhase.SEARCH_CONTACT)
        }
    }

    private fun handleSearchContact() {
        val root = rootInActiveWindow ?: return

        val searchLabels = setOf(WhatsAppLabels.searchLabel(this))
        val searchNode = findNodeByText(root, searchLabels)

        if (searchNode != null && (searchNode.isFocusable || searchNode.isEditable)) {
            searchNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (setText(searchNode, targetContact)) {
                BotStateHolder.updateStatus("Contact entered. Selecting chat...")
                nextPhase(BotPhase.SELECT_CONTACT)
            }
        } else if (searchNode == null) {
            val editableNodes = mutableListOf<AccessibilityNodeInfo>()
            fun collectEditable(node: AccessibilityNodeInfo?) {
                node?.let {
                    if (it.isEditable) editableNodes.add(it)
                    for (i in 0 until it.childCount) collectEditable(it.getChild(i))
                }
            }
            collectEditable(root)

            if (editableNodes.isNotEmpty() && setText(editableNodes[0], targetContact)) {
                BotStateHolder.updateStatus("Contact entered. Selecting chat...")
                nextPhase(BotPhase.SELECT_CONTACT)
            }
        }
    }

    private fun handleSelectContact() {
        val root = rootInActiveWindow ?: return
        val contactNodes = findNodesByText(root, setOf(targetContact.lowercase(Locale.ROOT)))

        for (node in contactNodes) {
            var current: AccessibilityNodeInfo? = node
            while (current != null && !current.isClickable) {
                current = current.parent
            }
            if (current != null && current.isClickable && performClick(current)) {
                BotStateHolder.updateStatus("Chat opened. Opening contact info...")
                nextPhase(BotPhase.OPEN_CONTACT_INFO)
                return
            }
        }
    }

    private fun handleOpenContactInfo() {
        val root = rootInActiveWindow ?: return

        val headerLabels = setOf(
            targetContact.lowercase(Locale.ROOT),
            "group info",
            "contact info",
            "view group"
        )
        val headerNode = findNodeByText(root, headerLabels)

        if (headerNode != null) {
            var clickable: AccessibilityNodeInfo? = headerNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder.updateStatus("Opening Media, links, and docs...")
                nextPhase(BotPhase.OPEN_MEDIA_SECTION)
                return
            }
        }

        val mediaLabels = setOf(WhatsAppLabels.mediaLinksAndDocsLabel(this).lowercase(Locale.ROOT))
        val mediaNode = findNodeByText(root, mediaLabels)
        if (mediaNode != null) {
            var clickable: AccessibilityNodeInfo? = mediaNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder.updateStatus("Selecting ${targetType.name} tab...")
                nextPhase(BotPhase.SELECT_TAB)
            }
        }
    }

    private fun handleOpenMediaSection() {
        val root = rootInActiveWindow ?: return

        val mediaLabels = setOf(WhatsAppLabels.mediaLinksAndDocsLabel(this).lowercase(Locale.ROOT))
        val mediaNode = findNodeByText(root, mediaLabels)

        if (mediaNode != null) {
            var clickable: AccessibilityNodeInfo? = mediaNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder.updateStatus("Selecting ${targetType.name} tab...")
                nextPhase(BotPhase.SELECT_TAB)
            }
        }
    }

    private fun handleSelectTab() {
        val root = rootInActiveWindow ?: return

        val tabLabel = if (targetType == TargetType.DOCS) {
            WhatsAppLabels.docsTabLabel(this).lowercase(Locale.ROOT)
        } else {
            WhatsAppLabels.linksTabLabel(this).lowercase(Locale.ROOT)
        }

        val tabNodes = findNodesByText(root, setOf(tabLabel))

        for (node in tabNodes) {
            var clickable: AccessibilityNodeInfo? = node
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder.updateStatus("Scanning for \"$targetKeyword\"...")
                nextPhase(BotPhase.FIND_AND_OPEN)
                return
            }
        }
    }

    private fun handleFindAndOpen() {
        val root = rootInActiveWindow ?: return

        val currentSignature = getVisibleTextSignature(root)
        if (currentSignature == lastVisibleTextSignature) {
            unchangedScrollCount++
            if (unchangedScrollCount >= maxUnchangedScrolls) {
                handleError("No matching ${targetType.name.lowercase(Locale.ROOT)} found: \"$targetKeyword\"")
                return
            }
        } else {
            unchangedScrollCount = 0
            lastVisibleTextSignature = currentSignature
        }

        scrollCount++
        if (scrollCount > maxScrolls) {
            handleError("Max scrolls reached. No matching ${targetType.name.lowercase(Locale.ROOT)} found.")
            return
        }

        val keywordTokens = targetKeyword.lowercase(Locale.ROOT)
            .split("\\s+".toRegex())
            .filter { it.isNotBlank() }

        val candidateNodes = mutableListOf<AccessibilityNodeInfo>()
        fun collectCandidates(node: AccessibilityNodeInfo?) {
            node?.let {
                val text = it.text?.toString()?.lowercase(Locale.ROOT) ?: ""
                val desc = it.contentDescription?.toString()?.lowercase(Locale.ROOT) ?: ""
                val combined = "$text $desc"
                val matches = keywordTokens.isNotEmpty() && keywordTokens.all { token ->
                    combined.contains(token)
                }

                if (matches && (it.isClickable || it.parent?.isClickable == true)) {
                    candidateNodes.add(it)
                }
                for (i in 0 until it.childCount) collectCandidates(it.getChild(i))
            }
        }
        collectCandidates(root)

        if (candidateNodes.isNotEmpty()) {
            var clickable: AccessibilityNodeInfo? = candidateNodes[0]
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && performClick(clickable)) {
                BotStateHolder.setCompleted()
                cleanup()
                return
            }
        }

        val scrollableNodes = mutableListOf<AccessibilityNodeInfo>()
        fun findScrollable(node: AccessibilityNodeInfo?) {
            node?.let {
                if (it.isScrollable) scrollableNodes.add(it)
                for (i in 0 until it.childCount) findScrollable(it.getChild(i))
            }
        }
        findScrollable(root)

        scrollableNodes.firstOrNull()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }
}