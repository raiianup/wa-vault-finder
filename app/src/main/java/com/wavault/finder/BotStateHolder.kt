package com.wavault.finder

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class BotState {
    IDLE,
    RUNNING,
    PAUSED,
    ERROR,
    COMPLETED
}

data class ActiveTask(
    val contactName: String,
    val keyword: String,
    val targetType: TargetType
)

class BotStateHolder : ViewModel() {

    private val _botState = MutableStateFlow<BotState>(BotState.IDLE)
    val botState: StateFlow<BotState> = _botState

    private val _statusMessage = MutableStateFlow<String>("Ready")
    val statusMessage: StateFlow<String> = _statusMessage

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    private val _activeTask = MutableStateFlow<ActiveTask?>(null)
    val activeTask: StateFlow<ActiveTask?> = _activeTask

    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    fun startTask(task: ActiveTask) {
        _activeTask.value = task
        _botState.value = BotState.RUNNING
        _statusMessage.value = "Starting search for ${task.contactName}..."
        _lastError.value = null

        job = scope.launch {
            // The actual work is done by the Accessibility Service
            // This just tracks state
        }
    }

    fun updateStatus(message: String) {
        _statusMessage.value = message
    }

    fun setError(error: String) {
        _botState.value = BotState.ERROR
        _lastError.value = error
        _statusMessage.value = "Error: $error"
    }

    fun setCompleted() {
        _botState.value = BotState.COMPLETED
        _statusMessage.value = "Completed successfully"
    }

    fun cancel() {
        job?.cancel()
        job = null
        _botState.value = BotState.IDLE
        _activeTask.value = null
        _statusMessage.value = "Cancelled"
        _lastError.value = null
    }

    fun reset() {
        _botState.value = BotState.IDLE
        _activeTask.value = null
        _statusMessage.value = "Ready"
        _lastError.value = null
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }
}