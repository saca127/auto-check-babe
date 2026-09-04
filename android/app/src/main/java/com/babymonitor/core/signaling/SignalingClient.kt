package com.babymonitor.core.signaling

import android.util.Log
import com.babymonitor.core.model.SignalingMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class SignalingClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var webSocket: WebSocket? = null
    private val pendingMessages = java.util.concurrent.ConcurrentLinkedQueue<String>()
    @Volatile private var isConnectedOpen = false

    private val _incomingMessages = MutableSharedFlow<SignalingMessage>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<SignalingMessage> = _incomingMessages.asSharedFlow()

    private val _isConnected = MutableSharedFlow<Boolean>(replay = 1)
    val isConnected: SharedFlow<Boolean> = _isConnected.asSharedFlow()

    private var serverUrl: String = ""
    private var isIntentionalClose = false
    private var reconnectAttempts = 0

    fun connect(url: String) {
        this.serverUrl = url
        isIntentionalClose = false
        val wsUrl = if (url.startsWith("http://")) {
            url.replace("http://", "ws://") + "/ws"
        } else if (url.startsWith("https://")) {
            url.replace("https://", "wss://") + "/ws"
        } else {
            url
        }

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d("SignalingClient", "Connected to signaling server")
                isConnectedOpen = true
                reconnectAttempts = 0
                // Flush all pending messages
                while (!pendingMessages.isEmpty()) {
                    val msg = pendingMessages.poll()
                    if (msg != null) {
                        Log.d("SignalingClient", "Flushing queued message: $msg")
                        webSocket.send(msg)
                    }
                }
                scope.launch { _isConnected.emit(true) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val message = json.decodeFromString<SignalingMessage>(text)
                    scope.launch { _incomingMessages.emit(message) }
                } catch (e: Exception) {
                    Log.e("SignalingClient", "Failed to parse message: $text", e)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                isConnectedOpen = false
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d("SignalingClient", "Signaling connection closed: $reason ($code)")
                isConnectedOpen = false
                scope.launch { _isConnected.emit(false) }
                if (!isIntentionalClose) {
                    attemptReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e("SignalingClient", "Signaling connection failure", t)
                isConnectedOpen = false
                scope.launch { _isConnected.emit(false) }
                if (!isIntentionalClose) {
                    attemptReconnect()
                }
            }
        })
    }

    fun sendMessage(message: SignalingMessage) {
        val messageStr = json.encodeToString(message)
        if (isConnectedOpen && webSocket != null) {
            val sent = webSocket?.send(messageStr) ?: false
            if (!sent) {
                Log.d("SignalingClient", "Failed to send immediately, queuing: $messageStr")
                pendingMessages.offer(messageStr)
            }
        } else {
            Log.d("SignalingClient", "Socket not open yet, queuing: $messageStr")
            pendingMessages.offer(messageStr)
        }
    }

    private fun attemptReconnect() {
        scope.launch {
            if (isIntentionalClose) return@launch
            reconnectAttempts++
            val delayMs = calculateBackoff(reconnectAttempts)
            Log.d("SignalingClient", "Reconnecting in ${delayMs}ms (Attempt #$reconnectAttempts)")
            delay(delayMs)
            if (!isIntentionalClose) {
                connect(serverUrl)
            }
        }
    }

    private fun calculateBackoff(attempt: Int): Long {
        return when (attempt) {
            1 -> 1000L
            2 -> 2000L
            3 -> 4000L
            4 -> 8000L
            5 -> 16000L
            else -> 30000L
        }
    }

    fun disconnect() {
        isIntentionalClose = true
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        reconnectAttempts = 0
    }
}
