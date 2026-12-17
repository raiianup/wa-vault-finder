package com.wavault.finder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

object BotStateHolder {

    private val _botState = MutableStateFlow(BotState.IDLE)
    val botState: StateFlow<BotState> = _botState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Ready")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _activeTask = MutableStateFlow<ActiveTask?>(null)
    val activeTask: StateFlow<ActiveTask?> = _activeTask.asStateFlow()

    fun startTask(task: ActiveTask) {
        _activeTask.value = task
        _botState.value = BotState.RUNNING
        _statusMessage.value = "Starting search for ${task.contactName}..."
        _lastError.value = null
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
}