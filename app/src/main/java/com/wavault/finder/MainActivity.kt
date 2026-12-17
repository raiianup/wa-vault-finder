package com.wavault.finder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.keyboard.KeyboardType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                // Permission denied - handled in UI
            }
        }

    private val requestSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // Settings returned
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WAVaultFinderTheme {
                MainScreen(
                    requestPermissionLauncher = requestPermissionLauncher,
                    requestSettingsLauncher = requestSettingsLauncher
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // BotStateHolder will be refreshed via observeAsState
    }
}

@Composable
fun MainScreen(
    requestPermissionLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    requestSettingsLauncher: androidx.activity.result.ActivityResultLauncher<Intent>
) {
    val botStateHolder: BotStateHolder = viewModel()
    val searchStorage = remember { SearchStorage.create(LocalContext.current) }

    val botState by botStateHolder.botState.observeAsState()
    val statusMessage by botStateHolder.statusMessage.observeAsState()
    val lastError by botStateHolder.lastError.observeAsState()
    val activeTask by botStateHolder.activeTask.observeAsState()

    var voiceInput by rememberSaveable { mutableStateOf("") }
    var contactName by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var targetType by rememberSaveable { mutableStateOf(TargetType.DOCS) }
    var isListening by remember { mutableStateOf(false) }
    var showAccessibilityDialog by remember { mutableStateOf(false) }
    var recentSearches by remember { mutableStateOf(searchStorage.getRecentSearches()) }

    val speechRecognizer = remember {
        SpeechRecognizer.createSpeechRecognizer(LocalContext.current)
    }

    val accessibilityEnabled = remember {
        mutableStateOf(checkAccessibilityEnabled(LocalContext.current))
    }

    // Check accessibility on resume
    androidx.compose.runtime.LaunchedEffect(Unit) {
        accessibilityEnabled.value = checkAccessibilityEnabled(LocalContext.current)
    }

    // Update recent searches when they change
    androidx.compose.runtime.LaunchedEffect(key1 = recentSearches) {
        recentSearches = searchStorage.getRecentSearches()
    }

    // Handle voice recognition
    val recognitionListener = remember {
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: Array<Byte>) {}

            override fun onEndOfSpeech() {
                isListening = false
            }

            override fun onError(error: Int) {
                isListening = false
                val errorMsg = when (error) {
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                    SpeechRecognizer.ERROR_NETWORK -> "Network error"
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                    SpeechRecognizer.ERROR_SERVER -> "Server error"
                    SpeechRecognizer.ERROR_CLIENT -> "Client error"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Speech timeout"
                    SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permission denied"
                    else -> "Speech recognition error: $error"
                }
                botStateHolder.setError(errorMsg)
            }

            override fun onResults(results: Bundle) {
                isListening = false
                val matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (matches != null && matches.isNotEmpty()) {
                    val recognized = matches[0]
                    voiceInput = recognized
                    parseAndFill(recognized)
                }
            }

            override fun onPartialResults(partialResults: Bundle) {}

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    speechRecognizer.setRecognitionListener(recognitionListener)

    fun checkAccessibilityEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        return enabledServices.contains("com.wavault.finder/.WhatsAppBotService")
    }

    fun parseAndFill(input: String) {
        val task = CommandParser.parse(input)
        if (task != null) {
            contactName = task.contactName
            keyword = task.keyword
            targetType = task.targetType
        } else {
            botStateHolder.setError("Could not understand command. Try manual entry.")
        }
    }

    fun startVoiceInput() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                return
            }
        } else {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your command")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        try {
            speechRecognizer.startListening(intent)
        } catch (e: Exception) {
            botStateHolder.setError("Speech service unavailable. ${LocalContext.current.getString(R.string.error_speech_unavailable)}")
        }
    }

    fun startSearch() {
        val finalContact = contactName.trim()
        val finalKeyword = keyword.trim()

        if (finalContact.isBlank() || finalKeyword.isBlank()) {
            botStateHolder.setError("Please enter both contact name and keyword")
            return
        }

        if (!accessibilityEnabled.value) {
            showAccessibilityDialog = true
            return
        }

        // Save to recent searches
        val recent = RecentSearch(finalContact, finalKeyword, targetType)
        searchStorage.addSearch(recent)
        recentSearches = searchStorage.getRecentSearches()

        // Start the accessibility service
        val intent = Intent(LocalContext.current, WhatsAppBotService::class.java).apply {
            action = WhatsAppBotService.ACTION_START_SEARCH
            putExtra(WhatsAppBotService.EXTRA_CONTACT, finalContact)
            putExtra(WhatsAppBotService.EXTRA_KEYWORD, finalKeyword)
            putExtra(WhatsAppBotService.EXTRA_TARGET_TYPE, targetType.ordinal)
        }
        LocalContext.current.startService(intent)

        botStateHolder.startTask(ActiveTask(finalContact, finalKeyword, targetType))
    }

    fun cancelSearch() {
        val intent = Intent(LocalContext.current, WhatsAppBotService::class.java).apply {
            action = WhatsAppBotService.ACTION_CANCEL
        }
        LocalContext.current.startService(intent)
        botStateHolder.cancel()
    }

    fun reRunSearch(search: RecentSearch) {
        contactName = search.contactName
        keyword = search.keyword
        targetType = search.targetType
        startSearch()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Top
    ) {
        TopAppBar(
            title = { Text("WA Vault Finder", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { showAccessibilityDialog = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
            )
        )

        // Accessibility Status Banner
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = if (accessibilityEnabled.value)
                    androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
                else
                    androidx.compose.material3.MaterialTheme.colorScheme.errorContainer
            )
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (accessibilityEnabled.value) Icons.Default.PlayArrow else Icons.Default.Stop,
                    contentDescription = if (accessibilityEnabled.value) "Enabled" else "Disabled",
                    tint = if (accessibilityEnabled.value)
                        androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
                    else
                        androidx.compose.material3.MaterialTheme.colorScheme.onErrorContainer
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(end = 12.dp))
                Text(
                    text = if (accessibilityEnabled.value)
                        stringResource(R.string.accessibility_status_enabled)
                    else
                        stringResource(R.string.accessibility_status_disabled),
                    color = if (accessibilityEnabled.value)
                        androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
                    else
                        androidx.compose.material3.MaterialTheme.colorScheme.onErrorContainer
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))
                if (!accessibilityEnabled.value) {
                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            requestSettingsLauncher.launch(intent)
                        }
                    ) {
                        Text(stringResource(R.string.enable_accessibility))
                    }
                }
            }
        }

        // Voice Input Section
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = voiceInput,
                        onValueChange = { voiceInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 12.dp),
                        placeholder = { Text("Type or speak: \"Rahul ke chat se physics pdf open karo\"") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                    FloatingActionButton(
                        onClick = { startVoiceInput() },
                        modifier = Modifier.size(56.dp),
                        containerColor = if (isListening)
                            androidx.compose.material3.MaterialTheme.colorScheme.error
                        else
                            androidx.compose.material3.MaterialTheme.colorScheme.primary
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop listening" else "Start voice input",
                            tint = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }

                if (voiceInput.isNotBlank()) {
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))
                    Text(
                        text = "Recognized: $voiceInput",
                        fontSize = 12.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Manual Entry Section
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Manual Entry", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 12.dp))

                TextField(
                    value = contactName,
                    onValueChange = { contactName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.contact_name_hint)) },
                    singleLine = true
                )

                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 12.dp))

                TextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.keyword_hint)) },
                    singleLine = true
                )

                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 16.dp))

                Text("Target Type", fontWeight = FontWeight.Medium)
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))

                SegmentedButton(
                    selectedIndex = if (targetType == TargetType.DOCS) 0 else 1,
                    onClick = { index ->
                        targetType = if (index == 0) TargetType.DOCS else TargetType.LINKS
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SegmentedButtonItem(
                        label = { Text(stringResource(R.string.tab_docs)) },
                        selected = targetType == TargetType.DOCS,
                        onClick = { targetType = TargetType.DOCS }
                    )
                    SegmentedButtonItem(
                        label = { Text(stringResource(R.string.tab_links)) },
                        selected = targetType == TargetType.LINKS,
                        onClick = { targetType = TargetType.LINKS }
                    )
                }
            }
        }

        // Action Buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = { startSearch() },
                modifier = Modifier.weight(1f),
                icon = { Icon(Icons.Default.PlayArrow, contentDescription = "Find & Open") },
                text = { Text(stringResource(R.string.find_and_open), fontWeight = FontWeight.Bold) },
                enabled = botState == BotState.IDLE && contactName.isNotBlank() && keyword.isNotBlank()
            )

            ExtendedFloatingActionButton(
                onClick = { cancelSearch() },
                modifier = Modifier.weight(1f),
                icon = { Icon(Icons.Default.Stop, contentDescription = "Stop") },
                text = { Text(stringResource(R.string.stop_cancel), fontWeight = FontWeight.Bold) },
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.errorContainer,
                contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onErrorContainer,
                enabled = botState != BotState.IDLE
            )
        }

        // Status Display
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row {
                    Text("Status: ", fontWeight = FontWeight.Bold)
                    Text(statusMessage)
                }
                if (lastError != null) {
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))
                    Text(
                        text = "Error: $lastError",
                        color = androidx.compose.material3.MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // Recent Searches
        if (recentSearches.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Recent Searches", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        TextButton(onClick = { searchStorage.clear(); recentSearches = emptyList() }) {
                            Text(stringResource(R.string.clear_history))
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(recentSearches) { search ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { reRunSearch(search) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(search.contactName, fontWeight = FontWeight.Medium)
                                    Text("${search.keyword} • ${search.targetType.name}",
                                        fontSize = 12.sp,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Accessibility Dialog
    if (showAccessibilityDialog) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDialog = false },
            title = { Text("Accessibility Service Required") },
            text = {
                Text("WA Vault Finder needs the Accessibility Service enabled to automate WhatsApp. " +
                    "Go to Settings > Accessibility > WA Vault Bot and turn it on.")
            },
            confirmButton = {
                TextButton(onClick = {
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    requestSettingsLauncher.launch(intent)
                    showAccessibilityDialog = false
                }) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityDialog = false }) {
                    Text("Later")
                }
            }
        )
    }
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = modifier,
        content = content
    )
}