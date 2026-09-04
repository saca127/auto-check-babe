package com.babymonitor.feature.parent.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.babymonitor.core.audio.AudioFocusManager
import com.babymonitor.core.model.ConnectionStatus
import com.babymonitor.core.model.DiagnosticsStats
import com.babymonitor.core.model.SignalingMessage
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.core.signaling.SignalingClient
import com.babymonitor.core.webrtc.ReconnectionManager
import com.babymonitor.core.webrtc.WebRTCManager
import com.babymonitor.feature.diagnostics.DiagnosticsBottomSheet
import com.babymonitor.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer

@Composable
fun ParentMonitorScreen(
    sessionId: String,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val storage = remember { EncryptedStorage(context) }
    val scope = rememberCoroutineScope()
    val json = remember { Json { ignoreUnknownKeys = true } }

    val signalingClient = remember { SignalingClient() }
    val webRtcManager = remember { WebRTCManager(context) }

    BackHandler {
        webRtcManager.release()
        signalingClient.disconnect()
        onDisconnect()
    }

    var assignedRole by remember { mutableStateOf("PRIMARY") }
    var remoteRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var nightModeStage by remember { mutableStateOf(0) } // 0: Off, 1: IR Boost, 2: Red Sleep
    var rotationAngle by remember { mutableStateOf(0f) }
    var currentResolution by remember { mutableStateOf("1080p") }
    var showControls by remember { mutableStateOf(true) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var connectionStatus by remember { mutableStateOf(ConnectionStatus.CONNECTING) }
    var cameraBatteryLevel by remember { mutableStateOf(85) }
    var isCameraCharging by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(DiagnosticsStats()) }

    val audioFocusManager = remember {
        AudioFocusManager(context) { hasFocus ->
            if (!hasFocus) {
                // Dim or mute audio when phone call comes in
            }
        }
    }

    // Keep screen on
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioFocusManager.requestAudioFocus()

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            audioFocusManager.abandonAudioFocus()
            webRtcManager.release()
            signalingClient.disconnect()
        }
    }

    // Controls remain visible by default; tapping screen toggles showControls

    // Connect Signaling & WebRTC
    LaunchedEffect(sessionId) {
        signalingClient.connect(storage.getServerUrl())

        // Explicitly send JOIN_PARENT to register this parent session with the Server & Camera
        signalingClient.sendMessage(
            SignalingMessage.create(
                type = "JOIN_PARENT",
                sessionId = sessionId,
                senderRole = "PARENT",
                senderId = storage.getDeviceId(),
                payload = json.encodeToString(
                    mapOf(
                        "parentId" to storage.getDeviceId(),
                        "parentName" to "Parent Device"
                    )
                ),
                timestamp = System.currentTimeMillis()
            )
        )

        webRtcManager.onIceCandidateGenerated = { _, candidate ->
            signalingClient.sendMessage(
                SignalingMessage.create(
                    type = "ICE_CANDIDATE",
                    sessionId = sessionId,
                    senderRole = "PARENT",
                    senderId = storage.getDeviceId(),
                    payload = json.encodeToString(
                        mapOf(
                            "sdp" to candidate.sdp,
                            "sdpMid" to candidate.sdpMid,
                            "sdpMLineIndex" to candidate.sdpMLineIndex.toString()
                        )
                    ),
                    timestamp = System.currentTimeMillis()
                )
            )
        }

        webRtcManager.onConnectionStateChanged = { _, state ->
            connectionStatus = when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> ConnectionStatus.CONNECTED
                PeerConnection.PeerConnectionState.CONNECTING -> ConnectionStatus.CONNECTING
                PeerConnection.PeerConnectionState.DISCONNECTED -> ConnectionStatus.RECONNECTING
                PeerConnection.PeerConnectionState.FAILED -> ConnectionStatus.FAILED
                else -> ConnectionStatus.DISCONNECTED
            }
        }

        // Listen for server messages
        signalingClient.incomingMessages.collect { msg ->
            when (msg.type) {
                "JOIN_PARENT" -> {
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val map = json.decodeFromString<Map<String, String>>(payloadStr)
                            assignedRole = map["assignedRole"] ?: "PRIMARY"
                        } catch (e: Exception) {}
                    }
                }
                "ROLE_UPDATE" -> {
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val map = json.decodeFromString<Map<String, String>>(payloadStr)
                            assignedRole = map["role"] ?: "PRIMARY"
                        } catch (e: Exception) {}
                    }
                }
                "OFFER" -> {
                    // Received Offer from Camera -> Create Answer
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val map = json.decodeFromString<Map<String, String>>(payloadStr)
                            val defaultIceServers = listOf(
                                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                                PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
                                PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer()
                            )
                            webRtcManager.setupPeerConnection(peerId = "DEFAULT", defaultIceServers)
                            val sdp = SessionDescription(SessionDescription.Type.OFFER, map["description"] ?: map["sdp"])
                            webRtcManager.setRemoteDescription(peerId = "DEFAULT", sdp) {
                                webRtcManager.createAnswer(peerId = "DEFAULT") { answer ->
                                    signalingClient.sendMessage(
                                        SignalingMessage.create(
                                            type = "ANSWER",
                                            sessionId = sessionId,
                                            senderRole = "PARENT",
                                            senderId = storage.getDeviceId(),
                                            targetId = msg.senderId,
                                            payload = json.encodeToString(
                                                mapOf("type" to answer.type.canonicalForm(), "description" to answer.description)
                                            ),
                                            timestamp = System.currentTimeMillis()
                                        )
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            Log.e("ParentMonitor", "Error processing offer", e)
                        }
                    }
                }
                "ICE_CANDIDATE" -> {
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val map = json.decodeFromString<Map<String, String>>(payloadStr)
                            val candidate = IceCandidate(
                                map["sdpMid"] ?: "",
                                map["sdpMLineIndex"]?.toIntOrNull() ?: 0,
                                map["sdp"] ?: ""
                            )
                            webRtcManager.addIceCandidate(peerId = "DEFAULT", candidate)
                        } catch (e: Exception) {}
                    }
                }
                "DEVICE_STATUS" -> {
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val statusPayload = json.decodeFromString<com.babymonitor.core.model.DeviceStatusPayload>(payloadStr)
                            cameraBatteryLevel = statusPayload.batteryLevel
                            isCameraCharging = statusPayload.isCharging
                        } catch (e: Exception) {}
                    }
                }
            }
        }
    }

    // Periodic stats polling for diagnostics
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L)
            webRtcManager.getStats("DEFAULT") { currentStats ->
                stats = currentStats
            }
        }
    }

    fun sendControlCommand(action: String, value: String? = null) {
        if (assignedRole == "VIEWER") {
            android.widget.Toast.makeText(context, "Chế độ Chỉ Xem. Chỉ thiết bị chính mới có quyền điều khiển.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val payload = json.encodeToString(mapOf("action" to action, "value" to (value ?: "")))
        signalingClient.sendMessage(
            SignalingMessage.create(
                type = "CONTROL_COMMAND",
                sessionId = sessionId,
                senderRole = "PARENT",
                senderId = storage.getDeviceId(),
                payload = payload,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                showControls = !showControls
            }
    ) {
        // Video Stream Renderer (supports 90 deg rotation)
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).also { renderer ->
                    renderer.setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    renderer.setMirror(false)
                    remoteRenderer = renderer
                    webRtcManager.attachRenderers(remote = renderer)
                }
            },
            update = { renderer ->
                webRtcManager.attachRenderers(remote = renderer)
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotationAngle }
        )

        // Multi-Stage Night Mode Filter Overlay
        if (nightModeStage == 1) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF003333).copy(alpha = 0.20f))
            )
        } else if (nightModeStage == 2) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF550A0A).copy(alpha = 0.35f))
            )
        }

        // Connecting/Reconnecting Overlay
        if (connectionStatus != ConnectionStatus.CONNECTED) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Purple80)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (connectionStatus == ConnectionStatus.CONNECTING) "Connecting to Camera..." else "Reconnecting...",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        // Top Status Header (Animated visibility)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live Status Pill
                Surface(
                    color = CardBackground.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (connectionStatus == ConnectionStatus.CONNECTED) AccentGreen else AccentAmber)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (connectionStatus == ConnectionStatus.CONNECTED) {
                                if (assignedRole == "VIEWER") "👁️ $currentResolution Chỉ Xem" else "● $currentResolution Quản Trị"
                            } else "Connecting",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Camera Battery & Diagnostics
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = CardBackground.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (isCameraCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                contentDescription = "Battery",
                                tint = if (cameraBatteryLevel < 20) AccentRed else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = "$cameraBatteryLevel%", color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = { showDiagnostics = true },
                        modifier = Modifier
                            .size(36.dp)
                            .background(CardBackground.copy(alpha = 0.85f), CircleShape)
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = "Diagnostics", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Bottom Controls Bar (Animated visibility)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val isViewer = assignedRole == "VIEWER"
            val remoteControlTint = if (isViewer) Color.DarkGray else Color.White

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 20.dp),
                colors = CardDefaults.cardColors(containerColor = CardBackground.copy(alpha = 0.92f)),
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Mute Audio Toggle (Local)
                    IconButton(onClick = { isMuted = !isMuted }) {
                        Icon(
                            if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "Audio",
                            tint = if (isMuted) AccentRed else Color.White
                        )
                    }

                    // Rotate Video 90 deg (Local)
                    IconButton(onClick = { rotationAngle = (rotationAngle + 90f) % 360f }) {
                        Icon(
                            Icons.Default.RotateRight,
                            contentDescription = "Rotate",
                            tint = if (rotationAngle != 0f) Purple80 else Color.White
                        )
                    }

                    // Flip Camera (Remote - Primary only)
                    IconButton(onClick = { sendControlCommand("SWITCH_CAMERA") }) {
                        Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Flip Camera", tint = remoteControlTint)
                    }

                    // Torch (Remote - Primary only)
                    IconButton(onClick = { sendControlCommand("TOGGLE_TORCH") }) {
                        Icon(Icons.Default.Lightbulb, contentDescription = "Torch", tint = remoteControlTint)
                    }

                    // Night Mode (Local)
                    IconButton(onClick = { nightModeStage = (nightModeStage + 1) % 3 }) {
                        Icon(
                            Icons.Default.Bedtime,
                            contentDescription = "Night Mode",
                            tint = when (nightModeStage) {
                                1 -> SoftCyan
                                2 -> AccentRed
                                else -> Color.White
                            }
                        )
                    }

                    // Dynamic Resolution Cycle (Remote - Primary only)
                    IconButton(onClick = {
                        val next = when (currentResolution) {
                            "1080p" -> "720p"
                            "720p" -> "480p"
                            else -> "1080p"
                        }
                        currentResolution = next
                        sendControlCommand("SET_RESOLUTION", next)
                    }) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isViewer) Color.DarkGray.copy(alpha = 0.2f) else Purple80.copy(alpha = 0.2f),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = currentResolution.replace("p", ""),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isViewer) Color.Gray else Purple80
                                )
                            }
                        }
                    }

                    // Disconnect
                    IconButton(
                        onClick = {
                            webRtcManager.release()
                            signalingClient.disconnect()
                            onDisconnect()
                        }
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "Disconnect", tint = AccentRed)
                    }
                }
            }
        }

        if (!showControls) {
            IconButton(
                onClick = { showControls = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .background(CardBackground.copy(alpha = 0.75f), CircleShape)
                    .size(40.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Hiện Bảng Điều Khiển",
                    tint = Color.White
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Baby Monitor v1.2.1 • Parent Monitor",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = Color.DarkGray
            )
        }

        if (showDiagnostics) {
            DiagnosticsBottomSheet(
                stats = stats,
                onDismiss = { showDiagnostics = false }
            )
        }
    }
}
