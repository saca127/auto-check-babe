package com.babymonitor.feature.pairing

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babymonitor.core.model.CreatePairingResponse
import com.babymonitor.core.model.QRPairingPayload
import com.babymonitor.core.model.SignalingMessage
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.core.signaling.SignalingClient
import com.babymonitor.feature.camera.service.CameraMonitoringService
import com.babymonitor.ui.theme.AccentAmber
import com.babymonitor.ui.theme.CardBackground
import com.babymonitor.ui.theme.DarkBackground
import com.babymonitor.ui.theme.Purple80
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit
import android.util.Log

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraPairingScreen(
    onPairingSuccess: (sessionId: String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateBack: () -> Unit = {}
) {
    BackHandler {
        onNavigateBack()
    }

    val context = LocalContext.current
    val storage = remember { EncryptedStorage(context) }
    val scope = rememberCoroutineScope()
    val json = remember { Json { ignoreUnknownKeys = true } }

    var sessionId by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("------") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var remainingSeconds by remember { mutableStateOf(300) }
    var isGenerating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var showIpDialog by remember { mutableStateOf(false) }
    var currentServerUrl by remember { mutableStateOf(storage.getServerUrl()) }
    var pendingParentName by remember { mutableStateOf("") }
    var showCustomPassInPairing by remember { mutableStateOf(false) }

    val signalingClient = remember { SignalingClient() }

    fun generateLocalFallbackSession(serverUrl: String) {
        val randomPin = (100000 + (Math.random() * 900000).toInt()).toString()
        val randomSession = "SESSION-" + UUID.randomUUID().toString().substring(0, 8).uppercase()
        val randomToken = UUID.randomUUID().toString().replace("-", "")

        val qrPayload = QRPairingPayload(
            version = 1,
            sessionId = randomSession,
            pairingCode = randomPin,
            cameraId = storage.getDeviceId(),
            serverUrl = serverUrl,
            token = randomToken,
            expiresAt = System.currentTimeMillis() + 300000L
        )

        val qrJson = json.encodeToString(qrPayload)
        val bitmap = QRGeneratorHelper.generateQRCodeBitmap(qrJson, 512)

        sessionId = randomSession
        pairingCode = randomPin
        qrBitmap = bitmap
        remainingSeconds = 300
    }

    fun fetchAndGenerateSession() {
        scope.launch(Dispatchers.IO) {
            isGenerating = true
            errorMessage = null
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()

                val serverUrl = storage.getServerUrl()
                val payloadMap = mutableMapOf(
                    "cameraId" to storage.getDeviceId(),
                    "cameraName" to storage.getDeviceName(),
                    "serverUrl" to serverUrl
                )
                if (storage.isCustomPassEnabled() && storage.getCustomParentPass().isNotBlank()) {
                    payloadMap["customPass"] = storage.getCustomParentPass()
                }
                val requestBody = json.encodeToString(payloadMap).toRequestBody("application/json".toMediaType())

                val request = Request.Builder()
                    .url("$serverUrl/api/v1/pairing/create")
                    .post(requestBody)
                    .build()

                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val responseStr = response.body?.string() ?: ""
                    Log.d("CameraPairing", "Create session response: $responseStr")
                    val createRes = json.decodeFromString<CreatePairingResponse>(responseStr)
                    val newSessionId = createRes.sessionId
                    val newCode = createRes.pairingCode
                    val token = createRes.authToken

                    val qrPayload = createRes.qrPayload ?: QRPairingPayload(
                        version = 1,
                        sessionId = newSessionId,
                        pairingCode = newCode,
                        cameraId = storage.getDeviceId(),
                        serverUrl = serverUrl,
                        token = token,
                        expiresAt = createRes.expiresAt
                    )

                    val qrJson = json.encodeToString(qrPayload)
                    val bitmap = QRGeneratorHelper.generateQRCodeBitmap(qrJson, 512)

                    withContext(Dispatchers.Main) {
                        sessionId = newSessionId
                        pairingCode = newCode
                        qrBitmap = bitmap
                        remainingSeconds = 300
                        isGenerating = false
                        errorMessage = null

                        signalingClient.connect(serverUrl)
                        signalingClient.sendMessage(
                            SignalingMessage(
                                type = "REGISTER_CAMERA",
                                sessionId = newSessionId,
                                senderRole = "CAMERA",
                                senderId = storage.getDeviceId()
                            )
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        errorMessage = "Server phản hồi lỗi: HTTP ${response.code}"
                        generateLocalFallbackSession(serverUrl)
                        isGenerating = false
                    }
                }
            } catch (e: Exception) {
                Log.e("CameraPairing", "Error creating pairing session", e)
                withContext(Dispatchers.Main) {
                    val serverUrl = storage.getServerUrl()
                    errorMessage = "Chưa kết nối được Server tại:\n$serverUrl\n(${e.message})"
                    generateLocalFallbackSession(serverUrl)
                    isGenerating = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        fetchAndGenerateSession()
    }

    // Countdown Timer
    LaunchedEffect(remainingSeconds) {
        if (remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds--
        } else {
            fetchAndGenerateSession()
        }
    }

    // Listen for WebSocket messages
    LaunchedEffect(signalingClient) {
        signalingClient.incomingMessages.collect { msg ->
            when (msg.type) {
                "PAIRING_CONFIRMATION_REQUEST" -> {
                    msg.payloadString?.let { payloadStr ->
                        try {
                            val map = json.decodeFromString<Map<String, String>>(payloadStr)
                            pendingParentName = map["parentName"] ?: "Parent Phone"
                            showConfirmDialog = true
                        } catch (e: Exception) {
                            Log.e("CameraPairing", "Failed to parse confirmation request", e)
                        }
                    }
                }
                "JOIN_PARENT" -> {
                    CameraMonitoringService.start(context, sessionId, pairingCode)
                    onPairingSuccess(sessionId)
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("New Parent Device Detected") },
            text = { Text("Allow connection from \"$pendingParentName\" to view camera and listen to audio?") },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        signalingClient.sendMessage(
                            SignalingMessage.create(
                                type = "PAIRING_CONFIRMATION_RESPONSE",
                                sessionId = sessionId,
                                senderRole = "CAMERA",
                                senderId = storage.getDeviceId(),
                                payload = json.encodeToString(mapOf("accepted" to "true"))
                            )
                        )
                    }
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showConfirmDialog = false
                        signalingClient.sendMessage(
                            SignalingMessage.create(
                                type = "PAIRING_CONFIRMATION_RESPONSE",
                                sessionId = sessionId,
                                senderRole = "CAMERA",
                                senderId = storage.getDeviceId(),
                                payload = json.encodeToString(mapOf("accepted" to "false"))
                            )
                        )
                    }
                ) {
                    Text("Reject")
                }
            }
        )
    }

    // Quick Change Server IP Dialog
    if (showIpDialog) {
        var tempUrl by remember { mutableStateOf(currentServerUrl) }
        AlertDialog(
            onDismissRequest = { showIpDialog = false },
            title = { Text("Chọn / Đổi Máy Chủ (Server URL)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Chọn nhanh máy chủ hoặc nhập URL tùy chỉnh:", style = MaterialTheme.typography.bodySmall)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = tempUrl == "https://auto-check-babe.onrender.com",
                            onClick = { tempUrl = "https://auto-check-babe.onrender.com" },
                            label = { Text("🌐 Cloud (Render)") }
                        )
                        FilterChip(
                            selected = tempUrl == "http://192.168.2.119:8080",
                            onClick = { tempUrl = "http://192.168.2.119:8080" },
                            label = { Text("🏠 Local (LAN)") }
                        )
                    }

                    OutlinedTextField(
                        value = tempUrl,
                        onValueChange = { tempUrl = it },
                        label = { Text("Server URL") },
                        placeholder = { Text("https://auto-check-babe.onrender.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        storage.setServerUrl(tempUrl)
                        currentServerUrl = tempUrl
                        showIpDialog = false
                        fetchAndGenerateSession()
                    }
                ) {
                    Text("Lưu & Kết Nối")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showIpDialog = false }) {
                    Text("Hủy")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Baby Camera Pairing", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkBackground),
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                    }
                }
            )
        },
        containerColor = DarkBackground
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Quét mã QR từ máy Parent (hoặc Trình duyệt)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Đặt điện thoại này an toàn tại phòng của bé",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )

                // Server IP Banner with quick edit
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = CardBackground,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.clickable { showIpDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Server: $currentServerUrl",
                            color = Color.LightGray,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.Edit, contentDescription = "Edit IP", tint = Purple80, modifier = Modifier.size(14.dp))
                    }
                }
            }

            // QR Code Box
            Card(
                modifier = Modifier
                    .size(260.dp)
                    .clip(RoundedCornerShape(20.dp)),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(20.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (isGenerating && qrBitmap == null) {
                        CircularProgressIndicator(color = Purple80)
                    } else if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "Pairing QR Code",
                            modifier = Modifier.fillMaxSize().padding(14.dp)
                        )
                    }
                }
            }

            // Warning if server was unreachable
            errorMessage?.let {
                Surface(
                    color = AccentAmber.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().clickable { showIpDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = "Warning", tint = AccentAmber, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = it,
                            color = AccentAmber,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 6-digit Code Box
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Hoặc nhập mã PIN 6 chữ số:",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val formattedCode = if (pairingCode.length == 6) {
                        "${pairingCode.substring(0, 3)} ${pairingCode.substring(3)}"
                    } else {
                        pairingCode
                    }
                    Text(
                        text = formattedCode,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 32.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        ),
                        color = Purple80
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Mã tự làm mới sau: ${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (remainingSeconds < 60) Color.Red else Color.Gray
                    )

                    if (storage.isCustomPassEnabled() && storage.getCustomParentPass().isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Purple80.copy(alpha = 0.15f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "🔑 Mật khẩu Ba Mẹ: ${if (showCustomPassInPairing) storage.getCustomParentPass() else "••••••"}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Purple80
                                )
                                IconButton(
                                    onClick = { showCustomPassInPairing = !showCustomPassInPairing },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (showCustomPassInPairing) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showCustomPassInPairing) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                        tint = Purple80,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Refresh Code Button
            OutlinedButton(
                onClick = { fetchAndGenerateSession() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Tạo Mã Ghép Nối Mới")
            }

            Text(
                text = "Baby Monitor v1.2.0 • Camera Host",
                style = MaterialTheme.typography.labelSmall,
                color = Color.DarkGray
            )
        }
    }
}
