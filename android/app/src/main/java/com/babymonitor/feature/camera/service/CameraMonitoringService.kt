package com.babymonitor.feature.camera.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.babymonitor.MainActivity
import com.babymonitor.R
import com.babymonitor.core.model.CameraFacing
import com.babymonitor.core.model.DeviceStatusPayload
import com.babymonitor.core.model.SignalingMessage
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.core.signaling.SignalingClient
import com.babymonitor.core.webrtc.WebRTCManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription

class CameraMonitoringService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val json = Json { ignoreUnknownKeys = true }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var webRtcManager: WebRTCManager? = null
    private var signalingClient: SignalingClient? = null
    private lateinit var encryptedStorage: EncryptedStorage

    private var activeSessionId: String = ""
    private var currentPairingCode: String = "------"
    private var isStreaming = false
    private var currentBatteryLevel = 100
    private var isCharging = false

    private val _serviceState = MutableStateFlow<String>("IDLE")
    val serviceState: StateFlow<String> = _serviceState.asStateFlow()

    private val _isScreenFlashOn = MutableStateFlow<Boolean>(false)
    val isScreenFlashOn: StateFlow<Boolean> = _isScreenFlashOn.asStateFlow()

    fun getCurrentPairingCode(): String = currentPairingCode
    fun setCurrentPairingCode(code: String) { currentPairingCode = code }
    fun toggleScreenFlash(): Boolean {
        _isScreenFlashOn.value = !_isScreenFlashOn.value
        return _isScreenFlashOn.value
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0 && scale > 0) {
                currentBatteryLevel = (level * 100) / scale
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                broadcastTelemetry()
            }
        }
    }

    inner class LocalBinder : Binder() {
        fun getService(): CameraMonitoringService = this@CameraMonitoringService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        instance = this
        encryptedStorage = EncryptedStorage(this)
        createNotificationChannel()

        // Acquire WakeLock (keeps CPU running when screen is off)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "BabyMonitor::CameraWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(24 * 60 * 60 * 1000L) // 24 hours max
        }

        // Acquire WifiLock (keeps Wi-Fi high performance when screen is off/locked)
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifiLock = wifiManager?.createWifiLock(
            WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "BabyMonitor::WifiLock"
        )?.apply {
            setReferenceCounted(false)
            acquire()
        }

        // Register Battery Broadcast
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        // Monitor Thermal if API >= 29
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.addThermalStatusListener { status ->
                if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                    Log.w("CameraService", "Thermal status high: $status - lowering quality")
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopMonitoring()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_MONITORING -> {
                val sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: ""
                val pairingCode = intent.getStringExtra(EXTRA_PAIRING_CODE) ?: ""
                if (pairingCode.isNotBlank() && pairingCode != "------") {
                    currentPairingCode = pairingCode
                }
                startForegroundServiceWithNotification()
                if (sessionId.isNotEmpty()) {
                    startMonitoring(sessionId)
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundServiceWithNotification() {
        val notification = buildOngoingNotification("Camera is running & waiting for parent")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    fun startMonitoring(sessionId: String) {
        this.activeSessionId = sessionId
        _serviceState.value = "STARTING"

        signalingClient = SignalingClient()
        webRtcManager = WebRTCManager(this)

        webRtcManager?.initCameraSource(facing = CameraFacing.BACK)

        // WebRTC Multi-Peer Callbacks
        webRtcManager?.onIceCandidateGenerated = { peerId, candidate ->
            signalingClient?.sendMessage(
                SignalingMessage.create(
                    type = "ICE_CANDIDATE",
                    sessionId = activeSessionId,
                    senderRole = "CAMERA",
                    senderId = encryptedStorage.getDeviceId(),
                    targetId = peerId,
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

        webRtcManager?.onConnectionStateChanged = { peerId, state ->
            if (state == PeerConnection.PeerConnectionState.CONNECTED) {
                isStreaming = true
                _serviceState.value = "STREAMING"
                updateNotification("Parent Connected - Live Streaming")
            } else if (state == PeerConnection.PeerConnectionState.DISCONNECTED ||
                state == PeerConnection.PeerConnectionState.FAILED
            ) {
                Log.d("CameraService", "Peer $peerId disconnected or failed")
            }
        }

        // Listen for Signaling Messages
        scope.launch {
            signalingClient?.incomingMessages?.collect { msg ->
                handleSignalingMessage(msg)
            }
        }

        // Connect Signaling
        signalingClient?.connect(encryptedStorage.getServerUrl())

        // Register camera on signaling server
        signalingClient?.sendMessage(
            SignalingMessage.create(
                type = "REGISTER_CAMERA",
                sessionId = activeSessionId,
                senderRole = "CAMERA",
                senderId = encryptedStorage.getDeviceId(),
                timestamp = System.currentTimeMillis()
            )
        )

        // Start periodic telemetry broadcast (every 10s)
        scope.launch {
            while (true) {
                delay(10000L)
                broadcastTelemetry()
            }
        }
    }

    private fun handleSignalingMessage(msg: SignalingMessage) {
        when (msg.type) {
            "JOIN_PARENT" -> {
                // Multi-Peer: Parent joined -> Initialize dedicated PeerConnection & create Offer
                val defaultIceServers = listOf(
                    PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                    PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
                )
                val targetParentId = msg.targetId ?: msg.payloadString?.let {
                    try {
                        val map = json.decodeFromString<Map<String, String>>(it)
                        map["targetParentId"]
                    } catch (e: Exception) { null }
                } ?: msg.senderId

                Log.d("CameraService", "Setting up WebRTC PeerConnection for parent: $targetParentId")
                webRtcManager?.setupPeerConnection(peerId = targetParentId, defaultIceServers)
                webRtcManager?.createOffer(peerId = targetParentId) { offer ->
                    signalingClient?.sendMessage(
                        SignalingMessage.create(
                            type = "OFFER",
                            sessionId = activeSessionId,
                            senderRole = "CAMERA",
                            senderId = encryptedStorage.getDeviceId(),
                            targetId = targetParentId,
                            payload = json.encodeToString(
                                mapOf("type" to offer.type.canonicalForm(), "description" to offer.description)
                            ),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
            "ANSWER" -> {
                val parentId = msg.senderId
                msg.payloadString?.let { payloadStr ->
                    try {
                        val map = json.decodeFromString<Map<String, String>>(payloadStr)
                        val sdp = SessionDescription(SessionDescription.Type.ANSWER, map["description"] ?: map["sdp"])
                        webRtcManager?.setRemoteDescription(peerId = parentId, sdp)
                    } catch (e: Exception) {
                        Log.e("CameraService", "Failed to parse Answer SDP from parent $parentId", e)
                    }
                }
            }
            "ICE_CANDIDATE" -> {
                val parentId = msg.senderId
                msg.payloadString?.let { payloadStr ->
                    try {
                        val map = json.decodeFromString<Map<String, String>>(payloadStr)
                        val candidate = IceCandidate(
                            map["sdpMid"] ?: "",
                            map["sdpMLineIndex"]?.toIntOrNull() ?: 0,
                            map["sdp"] ?: ""
                        )
                        webRtcManager?.addIceCandidate(peerId = parentId, candidate)
                    } catch (e: Exception) {
                        Log.e("CameraService", "Failed to add ICE candidate from parent $parentId", e)
                    }
                }
            }
            "DISCONNECT" -> {
                val parentId = msg.senderId
                Log.d("CameraService", "Parent $parentId disconnected, cleaning up peer connection")
                webRtcManager?.removePeer(peerId = parentId)
            }
            "CONTROL_COMMAND" -> {
                msg.payloadString?.let { payloadStr ->
                    try {
                        val map = json.decodeFromString<Map<String, String>>(payloadStr)
                        when (map["action"]) {
                            "SWITCH_CAMERA" -> {
                                webRtcManager?.switchCamera { newFacing ->
                                    if (newFacing == CameraFacing.BACK) {
                                        _isScreenFlashOn.value = false
                                    }
                                }
                            }
                            "TOGGLE_TORCH" -> {
                                if (webRtcManager?.getCurrentFacing() == CameraFacing.FRONT) {
                                    toggleScreenFlash()
                                } else {
                                    webRtcManager?.toggleTorch()
                                }
                            }
                            "SET_AUDIO" -> {
                                val muted = map["value"] == "muted"
                                webRtcManager?.setMicrophoneMuted(muted)
                            }
                            "SET_RESOLUTION" -> {
                                val res = map["value"] ?: "1080p"
                                webRtcManager?.changeResolution(res)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("CameraService", "Failed to handle command", e)
                    }
                }
            }
        }
    }

    private fun broadcastTelemetry() {
        if (!isStreaming) return
        val payload = DeviceStatusPayload(
            batteryLevel = currentBatteryLevel,
            isCharging = isCharging,
            networkQuality = "EXCELLENT",
            isMicMuted = false,
            isStreaming = isStreaming,
            activeCamera = "BACK"
        )
        signalingClient?.sendMessage(
            SignalingMessage.create(
                type = "DEVICE_STATUS",
                sessionId = activeSessionId,
                senderRole = "CAMERA",
                senderId = encryptedStorage.getDeviceId(),
                payload = json.encodeToString(payload)
            )
        )
    }

    fun getWebRTCManager(): WebRTCManager? = webRtcManager

    fun stopMonitoring() {
        webRtcManager?.release()
        webRtcManager = null
        signalingClient?.disconnect()
        signalingClient = null
        isStreaming = false
        _serviceState.value = "STOPPED"
    }

    private fun buildOngoingNotification(contentText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, CameraMonitoringService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.camera_service_notification_title))
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(openAppPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.stop_service), stopPendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, buildOngoingNotification(contentText))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Baby Monitor Camera Service",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Ongoing notification for baby monitoring camera stream"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance == this) instance = null
        stopMonitoring()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {}

        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
        if (wifiLock?.isHeld == true) {
            wifiLock?.release()
        }
        scope.cancel()
    }

    companion object {
        private var instance: CameraMonitoringService? = null
        fun getInstance(): CameraMonitoringService? = instance

        const val CHANNEL_ID = "baby_monitor_camera_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_MONITORING = "com.babymonitor.ACTION_START_MONITORING"
        const val ACTION_STOP_SERVICE = "com.babymonitor.ACTION_STOP_SERVICE"
        const val EXTRA_SESSION_ID = "EXTRA_SESSION_ID"
        const val EXTRA_PAIRING_CODE = "EXTRA_PAIRING_CODE"

        fun start(context: Context, sessionId: String, pairingCode: String = "") {
            val intent = Intent(context, CameraMonitoringService::class.java).apply {
                action = ACTION_START_MONITORING
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_PAIRING_CODE, pairingCode)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, CameraMonitoringService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }
    }
}
