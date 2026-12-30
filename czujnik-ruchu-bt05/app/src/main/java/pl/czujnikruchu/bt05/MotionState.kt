package pl.czujnikruchu.bt05

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UiState(
    val status: String = "Rozłączony",
    val isServiceRunning: Boolean = false,
    val isConnected: Boolean = false,
    val isAlertActive: Boolean = false,
    val lastAlertTime: String? = null,
    val logs: List<String> = listOf("Gotowe.")
)

object MotionState {
    private const val MAX_LOGS = 12
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun setStatus(status: String, isConnected: Boolean? = null, isServiceRunning: Boolean? = null) {
        _state.update { current ->
            current.copy(
                status = status,
                isConnected = isConnected ?: current.isConnected,
                isServiceRunning = isServiceRunning ?: current.isServiceRunning
            )
        }
    }

    fun triggerAlert(rawMessage: String) {
        val now = currentTime()
        _state.update { current ->
            current.copy(
                isAlertActive = true,
                lastAlertTime = now,
                logs = appendLog(current.logs, "[$now] ALERT: $rawMessage")
            )
        }
    }

    fun clearAlert() {
        _state.update { current ->
            current.copy(isAlertActive = false)
        }
    }

    fun addLog(message: String) {
        val line = "[${currentTime()}] $message"
        _state.update { current ->
            current.copy(logs = appendLog(current.logs, line))
        }
    }

    private fun appendLog(existing: List<String>, line: String): List<String> {
        val base = if (existing.size == 1 && existing[0] == "Gotowe.") emptyList() else existing
        return (listOf(line) + base).take(MAX_LOGS)
    }

    fun currentTime(): String = timeFormat.format(Date())
}
