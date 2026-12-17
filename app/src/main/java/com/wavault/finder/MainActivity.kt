package com.wavault.finder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wavault.finder.ui.theme.WAVaultFinderTheme

class MainActivity : ComponentActivity() {

    private val accessibilityEnabled = mutableStateOf(false)

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                BotStateHolder.setError("Microphone permission denied")
            }
        }

    private val requestSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            accessibilityEnabled.value = checkAccessibilityEnabled(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accessibilityEnabled.value = checkAccessibilityEnabled(this)
        setContent {
            WAVaultFinderTheme {
                MainScreen(
                    accessibilityEnabled = accessibilityEnabled.value,
                    onRequestMicPermission = {
                        requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onOpenAccessibilitySettings = {
                        requestSettingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        accessibilityEnabled.value = checkAccessibilityEnabled(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    accessibilityEnabled: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val context = LocalContext.current
    val searchStorage = remember(context) { SearchStorage.create(context) }

    val botState by BotStateHolder.botState.collectAsState()
    val statusMessage by BotStateHolder.statusMessage.collectAsState()
    val lastError by BotStateHolder.lastError.collectAsState()

    var voiceInput by rememberSaveable { mutableStateOf("") }
    var contactName by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var targetType by rememberSaveable { mutableStateOf(TargetType.DOCS) }
    var isListening by remember { mutableStateOf(false) }
    var showAccessibilityDialog by remember { mutableStateOf(false) }
    var recentSearches by remember { mutableStateOf(searchStorage.getRecentSearches()) }

    fun parseAndFill(input: String) {
        val task = CommandParser.parse(input)
        if (task != null) {
            contactName = task.contactName
            keyword = task.keyword
            targetType = task.targetType
        } else {
            BotStateHolder.setError("Could not understand command. Try manual entry.")
        }
    }

    val speechRecognizer = remember(context) {
        SpeechRecognizer.createSpeechRecognizer(context)
    }

    val recognitionListener = remember {
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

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
                BotStateHolder.setError(errorMsg)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val recognized = matches[0]
                    voiceInput = recognized
                    parseAndFill(recognized)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    DisposableEffect(speechRecognizer) {
        speechRecognizer.setRecognitionListener(recognitionListener)
        onDispose {
            speechRecognizer.destroy()
        }
    }

    fun startVoiceInput() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            onRequestMicPermission()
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
            BotStateHolder.setError(
                "Speech service unavailable. ${context.getString(R.string.error_speech_unavailable)}"
            )
        }
    }

    fun startSearch() {
        val finalContact = contactName.trim()
        val finalKeyword = keyword.trim()

        if (finalContact.isBlank() || finalKeyword.isBlank()) {
            BotStateHolder.setError("Please enter both contact name and keyword")
            return
        }

        if (!accessibilityEnabled) {
            showAccessibilityDialog = true
            return
        }

        val service = WhatsAppBotService.activeInstance
        if (service == null) {
            BotStateHolder.setError(
                "Accessibility service not connected yet. Turn WA Vault Bot OFF and ON in Settings."
            )
            return
        }

        val recent = RecentSearch(finalContact, finalKeyword, targetType)
        searchStorage.addSearch(recent)
        recentSearches = searchStorage.getRecentSearches()

        BotStateHolder.startTask(ActiveTask(finalContact, finalKeyword, targetType))
        service.startSearch(finalContact, finalKeyword, targetType)
    }

    fun cancelSearch() {
        WhatsAppBotService.activeInstance?.cancel()
        BotStateHolder.cancel()
    }

    fun reRunSearch(search: RecentSearch) {
        contactName = search.contactName
        keyword = search.keyword
        targetType = search.targetType
        startSearch()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("WA Vault Finder", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { showAccessibilityDialog = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.Top
        ) {
            // Accessibility Status Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (accessibilityEnabled)
                        MaterialTheme.colorScheme.primaryContainer
                    else
                        MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (accessibilityEnabled) Icons.Default.PlayArrow else Icons.Default.Stop,
                        contentDescription = if (accessibilityEnabled) "Enabled" else "Disabled",
                        tint = if (accessibilityEnabled)
                            MaterialTheme.colorScheme.onPrimaryContainer
                        else
                            MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (accessibilityEnabled)
                            stringResource(R.string.accessibility_status_enabled)
                        else
                            stringResource(R.string.accessibility_status_disabled),
                        modifier = Modifier.weight(1f),
                        color = if (accessibilityEnabled)
                            MaterialTheme.colorScheme.onPrimaryContainer
                        else
                            MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (!accessibilityEnabled) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = onOpenAccessibilitySettings) {
                            Text(stringResource(R.string.enable_accessibility))
                        }
                    }
                }
            }

            // Voice Input Section
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextField(
                            value = voiceInput,
                            onValueChange = { voiceInput = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Type or speak: \"Rahul ke chat se physics pdf open karo\"") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        FloatingActionButton(
                            onClick = { startVoiceInput() },
                            modifier = Modifier.size(56.dp),
                            containerColor = if (isListening)
                                MaterialTheme.colorScheme.error
                            else
                                MaterialTheme.colorScheme.primary
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = if (isListening) "Stop listening" else "Start voice input",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    if (voiceInput.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Recognized: $voiceInput",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Manual Entry Section
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Manual Entry", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(12.dp))

                    TextField(
                        value = contactName,
                        onValueChange = { contactName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.contact_name_hint)) },
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    TextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.keyword_hint)) },
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text("Target Type", fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(8.dp))

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            onClick = { targetType = TargetType.DOCS },
                            selected = targetType == TargetType.DOCS
                        ) {
                            Text(stringResource(R.string.tab_docs))
                        }
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            onClick = { targetType = TargetType.LINKS },
                            selected = targetType == TargetType.LINKS
                        ) {
                            Text(stringResource(R.string.tab_links))
                        }
                    }
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { startSearch() },
                    modifier = Modifier.weight(1f),
                    enabled = botState != BotState.RUNNING &&
                        contactName.isNotBlank() &&
                        keyword.isNotBlank()
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.find_and_open), fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { cancelSearch() },
                    modifier = Modifier.weight(1f),
                    enabled = botState == BotState.RUNNING,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.stop_cancel), fontWeight = FontWeight.Bold)
                }
            }

            // Status Display
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row {
                        Text("Status: ", fontWeight = FontWeight.Bold)
                        Text(statusMessage)
                    }
                    if (lastError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Error: $lastError",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Recent Searches
            if (recentSearches.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent Searches", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            TextButton(onClick = {
                                searchStorage.clear()
                                recentSearches = emptyList()
                            }) {
                                Text(stringResource(R.string.clear_history))
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentSearches.forEach { search ->
                                Card(
                                    onClick = { reRunSearch(search) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(search.contactName, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = "${search.keyword} \u2022 ${search.targetType.name}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAccessibilityDialog) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDialog = false },
            title = { Text("Accessibility Service Required") },
            text = {
                Text(
                    "WA Vault Finder needs the Accessibility Service enabled to automate WhatsApp. " +
                        "Go to Settings > Accessibility > WA Vault Bot and turn it on."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccessibilityDialog = false
                    onOpenAccessibilitySettings()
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

private fun checkAccessibilityEnabled(context: Context): Boolean {
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    val fullName = "${context.packageName}/${WhatsAppBotService::class.java.name}"
    val shortName = "${context.packageName}/.WhatsAppBotService"
    return enabledServices.split(':')
        .any { it.equals(fullName, ignoreCase = true) || it.equals(shortName, ignoreCase = true) }
}