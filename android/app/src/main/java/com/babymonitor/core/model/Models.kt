package com.babymonitor.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
enum class DeviceRole {
    CAMERA,
    PARENT
}

@Serializable
enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    AUTHENTICATING,
    CONNECTED,
    POOR_CONNECTION,
    RECONNECTING,
    FAILED
}

@Serializable
enum class CameraFacing {
    BACK,
    FRONT
}

@Serializable
enum class NetworkQuality {
    EXCELLENT,
    GOOD,
    POOR,
    DISCONNECTED
}

@Serializable
data class QRPairingPayload(
    val version: Int = 1,
    val sessionId: String,
    val pairingCode: String,
    val customPass: String? = null,
    val cameraId: String,
    val serverUrl: String,
    val token: String,
    val expiresAt: Long
)

@Serializable
data class CreatePairingResponse(
    val sessionId: String,
    val pairingCode: String,
    val customPass: String? = null,
    val expiresAt: Long,
    val qrPayload: QRPairingPayload? = null,
    val authToken: String = ""
)

@Serializable
data class RegeneratePairingResponse(
    val sessionId: String,
    val pairingCode: String,
    val customPass: String? = null,
    val expiresAt: Long
)

@Serializable
data class VerifyPairingResponse(
    val sessionId: String,
    val cameraId: String = "",
    val cameraName: String = "Baby Room Camera",
    val expiresAt: Long = 0L
)

@Serializable
data class SignalingMessage(
    val type: String,
    val sessionId: String,
    val senderRole: String,
    val senderId: String,
    val targetId: String? = null,
    val payload: JsonElement? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    val payloadString: String?
        get() = when (payload) {
            null -> null
            is JsonPrimitive -> if (payload.isString) payload.content else payload.toString()
            else -> payload.toString()
        }

    companion object {
        fun create(
            type: String,
            sessionId: String,
            senderRole: String,
            senderId: String,
            targetId: String? = null,
            payload: String? = null,
            timestamp: Long = System.currentTimeMillis()
        ): SignalingMessage {
            val element = payload?.let {
                try {
                    Json.parseToJsonElement(it)
                } catch (e: Exception) {
                    JsonPrimitive(it)
                }
            }
            return SignalingMessage(type, sessionId, senderRole, senderId, targetId, element, timestamp)
        }
    }
}

@Serializable
data class DeviceStatusPayload(
    val batteryLevel: Int,
    val isCharging: Boolean,
    val temperatureCelsius: Float? = null,
    val networkQuality: String,
    val isMicMuted: Boolean,
    val isStreaming: Boolean,
    val activeCamera: String
)

@Serializable
data class ControlCommandPayload(
    val action: String, // "SWITCH_CAMERA", "TOGGLE_TORCH", "SET_AUDIO", "SET_RESOLUTION"
    val value: String? = null
)

@Serializable
data class IceServerModel(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
)

data class DiagnosticsStats(
    val rttMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val jitterMs: Double = 0.0,
    val fps: Int = 0,
    val bitrateKbps: Double = 0.0,
    val resolution: String = "1280x720",
    val videoCodec: String = "VP8",
    val audioCodec: String = "Opus",
    val networkType: String = "Wi-Fi"
)
