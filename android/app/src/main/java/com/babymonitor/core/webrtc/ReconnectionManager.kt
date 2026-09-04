package com.babymonitor.core.webrtc

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ReconnectState(
    val isReconnecting: Boolean = false,
    val attemptNumber: Int = 0,
    val maxAttempts: Int = 10,
    val nextRetrySeconds: Long = 0
)

class ReconnectionManager(
    private val maxAttempts: Int = 10,
    private val onExecuteReconnect: suspend () -> Boolean
) {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private var reconnectJob: Job? = null

    private val _state = MutableStateFlow(ReconnectState(maxAttempts = maxAttempts))
    val state: StateFlow<ReconnectState> = _state.asStateFlow()

    private val backoffScheduleSeconds = listOf(1L, 2L, 4L, 8L, 16L, 30L, 60L)

    fun startReconnecting() {
        if (reconnectJob?.isActive == true) return

        reconnectJob = scope.launch {
            var attempt = 1
            while (attempt <= maxAttempts) {
                val delaySec = backoffScheduleSeconds.getOrElse(attempt - 1) { 60L }

                _state.value = ReconnectState(
                    isReconnecting = true,
                    attemptNumber = attempt,
                    maxAttempts = maxAttempts,
                    nextRetrySeconds = delaySec
                )

                delay(delaySec * 1000L)

                val success = try {
                    onExecuteReconnect()
                } catch (e: Exception) {
                    false
                }

                if (success) {
                    reset()
                    return@launch
                }

                attempt++
            }

            _state.value = ReconnectState(
                isReconnecting = false,
                attemptNumber = attempt,
                maxAttempts = maxAttempts,
                nextRetrySeconds = 0
            )
        }
    }

    fun reset() {
        reconnectJob?.cancel()
        reconnectJob = null
        _state.value = ReconnectState(maxAttempts = maxAttempts)
    }
}
