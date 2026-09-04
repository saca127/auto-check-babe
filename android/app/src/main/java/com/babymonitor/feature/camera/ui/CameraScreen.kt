package com.babymonitor.feature.camera.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.babymonitor.core.model.CameraFacing
import com.babymonitor.core.model.QRPairingPayload
import com.babymonitor.core.model.RegeneratePairingResponse
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.feature.camera.service.CameraMonitoringService
import com.babymonitor.feature.pairing.QRGeneratorHelper
import com.babymonitor.ui.theme.AccentGreen
import com.babymonitor.ui.theme.AccentRed
import com.babymonitor.ui.theme.CardBackground
import com.babymonitor.ui.theme.DarkBackground
import com.babymonitor.ui.theme.Purple80
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.webrtc.SurfaceViewRenderer
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    sessionId: String,
    onStopMonitoring: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current
    val storage = remember { EncryptedStorage(context) }
    val scope = rememberCoroutineScope()
    val json = remember { Json { ignoreUnknownKeys = true } }

    val service = CameraMonitoringService.getInstance()
    val isScreenFlashOn by (service?.isScreenFlashOn?.collectAsState() ?: remember { mutableStateOf(false) })
    val serviceState by (service?.serviceState?.collectAsState() ?: remember { mutableStateOf("IDLE") })

    var isScreenDimmed by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var localRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var showPairingModal by remember { mutableStateOf(false) }
    var pairingCode by remember { mutableStateOf(service?.getCurrentPairingCode() ?: "------") }
    var currentResolution by remember { mutableStateOf(service?.getWebRTCManager()?.getCurrentResolution() ?: "1080p") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isTorchOn by remember { mutableStateOf(false) }
    var showCustomPassInDialog by remember { mutableStateOf(false) }

    LaunchedEffect(serviceState) {
        if (serviceState == "STREAMING") {
            showPairingModal = false
            isScreenDimmed = true
        }
    }

    BackHandler {
        showExitDialog = true
    }

    fun cycleResolution() {
        val next = when (currentResolution) {
            "1080p" -> "720p"
            "720p" -> "480p"
            else -> "1080p"
        }
        currentResolution = next
        service?.getWebRTCManager()?.changeResolution(next)
    }

    // Fetch / Regenerate QR and PIN for in-call display
    fun loadSessionDetails() {
        scope.launch(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).build()
                val serverUrl = storage.getServerUrl()
                val requestBody = json.encodeToString(mapOf("sessionId" to sessionId))
                    .toRequestBody("application/json".toMediaType())
                val request = Request.Builder()
                    .url("$serverUrl/api/v1/pairing/regenerate")
                    .post(requestBody)
                    .build()
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val bodyStr = response.body?.string() ?: ""
                    val res = json.decodeFromString<RegeneratePairingResponse>(bodyStr)
                    val code = res.pairingCode
                    CameraMonitoringService.getInstance()?.setCurrentPairingCode(code)
                    val qrPayload = QRPairingPayload(
                        version = 1,
                        sessionId = sessionId,
                        pairingCode = code,
                        customPass = res.customPass ?: (if (storage.isCustomPassEnabled()) storage.getCustomParentPass() else null),
                        cameraId = storage.getDeviceId(),
                        serverUrl = serverUrl,
                        token = "",
                        expiresAt = res.expiresAt
                    )
                    val bitmap = QRGeneratorHelper.generateQRCodeBitmap(json.encodeToString(qrPayload), 400)
                    withContext(Dispatchers.Main) {
                        pairingCode = code
                        qrBitmap = bitmap
                    }
                }
            } catch (e: Exception) {
                Log.e("CameraScreen", "Failed to load session details", e)
                val activeCode = CameraMonitoringService.getInstance()?.getCurrentPairingCode() ?: pairingCode
                val effectiveCode = if (activeCode.isNotBlank() && activeCode != "------") activeCode else pairingCode
                val qrPayload = QRPairingPayload(
                    version = 1,
                    sessionId = sessionId,
                    pairingCode = effectiveCode,
                    customPass = if (storage.isCustomPassEnabled()) storage.getCustomParentPass() else null,
                    cameraId = storage.getDeviceId(),
                    serverUrl = storage.getServerUrl(),
                    token = "",
                    expiresAt = System.currentTimeMillis() + 300000L
                )
                val bitmap = QRGeneratorHelper.generateQRCodeBitmap(json.encodeToString(qrPayload), 400)
                withContext(Dispatchers.Main) {
                    if (effectiveCode != "------") {
                        pairingCode = effectiveCode
                    }
                    qrBitmap = bitmap
                }
            }
        }
    }

    LaunchedEffect(showPairingModal) {
        if (showPairingModal) {
            val cur = CameraMonitoringService.getInstance()?.getCurrentPairingCode() ?: ""
            if (cur.isNotBlank() && cur != "------") {
                pairingCode = cur
            }
            loadSessionDetails()
        }
    }

    // Keep screen awake while this screen is active
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Toggle screen brightness and system bars for power saving & stealth screen off
    LaunchedEffect(isScreenDimmed, isScreenFlashOn) {
        val activity = context as? Activity
        val window = activity?.window
        val layoutParams = window?.attributes
        if (layoutParams != null) {
            layoutParams.screenBrightness = when {
                isScreenFlashOn -> 1.0f
                isScreenDimmed -> 0.001f
                else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = layoutParams
        }
        if (isScreenDimmed) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                window?.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                window?.decorView?.systemUiVisibility = (
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
            }
        } else {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                window?.insetsController?.show(android.view.WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                window?.decorView?.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    // Exit Confirmation Dialog
    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = {
                Text(
                    text = "Dừng Truyền Camera?",
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = "Bạn có chắc chắn muốn dừng camera phòng bé và quay lại không?",
                    color = Color.LightGray
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExitDialog = false
                        CameraMonitoringService.stop(context)
                        onStopMonitoring()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Dừng & Quay Lại", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showExitDialog = false }) {
                    Text("Tiếp Tục Truyền")
                }
            },
            containerColor = CardBackground
        )
    }

    // Modal Dialog to display QR and PIN while camera is active
    if (showPairingModal) {
        AlertDialog(
            onDismissRequest = { showPairingModal = false },
            title = {
                Text(
                    text = "Mã Kết Nối Thêm Thiết Bị",
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Quét mã QR hoặc nhập mã PIN bên dưới từ điện thoại/máy tính khác:",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (qrBitmap != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            modifier = Modifier.size(200.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap!!.asImageBitmap(),
                                contentDescription = "QR Code",
                                modifier = Modifier.fillMaxSize().padding(8.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (pairingCode.length == 6) "${pairingCode.substring(0, 3)} ${pairingCode.substring(3)}" else pairingCode,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 30.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        ),
                        color = Purple80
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
                                    text = "🔑 Mật khẩu Ba Mẹ: ${if (showCustomPassInDialog) storage.getCustomParentPass() else "••••••"}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Purple80
                                )
                                IconButton(
                                    onClick = { showCustomPassInDialog = !showCustomPassInDialog },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (showCustomPassInDialog) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showCustomPassInDialog) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                        tint = Purple80,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showPairingModal = false }) {
                    Text("Đóng")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { loadSessionDetails() }) {
                    Text("Tạo Mã Mới")
                }
            },
            containerColor = CardBackground
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        // Camera Preview Surface
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).also { renderer ->
                    renderer.setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    renderer.setMirror(false)
                    localRenderer = renderer
                    CameraMonitoringService.getInstance()?.getWebRTCManager()?.attachRenderers(local = renderer)
                }
            },
            update = { renderer ->
                CameraMonitoringService.getInstance()?.getWebRTCManager()?.attachRenderers(local = renderer)
            },
            modifier = Modifier.fillMaxSize()
        )

        // Dimmed Power-Save / Stealth Screen Off Overlay (0 nits AMOLED Black)
        if (isScreenDimmed) {
            var lastTapTime by remember { mutableLongStateOf(0L) }
            var showWakeHint by remember { mutableStateOf(false) }

            LaunchedEffect(showWakeHint) {
                if (showWakeHint) {
                    kotlinx.coroutines.delay(2500L)
                    showWakeHint = false
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 500L) {
                            isScreenDimmed = false
                        } else {
                            lastTapTime = now
                            showWakeHint = true
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (showWakeHint) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .background(Color(0xFF1E1E1E).copy(alpha = 0.90f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TouchApp,
                            contentDescription = "Double Tap",
                            tint = Purple80,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Chạm nhanh 2 lần để mở màn hình",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Camera & âm thanh vẫn đang truyền ngầm 24/7",
                            color = AccentGreen,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        // Soft Screen Flash Light Overlay for Front Camera (Illuminates baby with gentle bright white screen)
        if (isScreenFlashOn) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.90f))
                    .clickable { service?.toggleScreenFlash() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Lightbulb,
                        contentDescription = "Front Soft Light",
                        tint = Color(0xFFFFA000),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Đang Bật Trợ Sáng Màn Hình",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Chạm bất kỳ đâu để tắt trợ sáng",
                        color = Color.DarkGray,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // Top Status Bar Overlay (hidden if dimmed or screen flash on)
        if (!isScreenDimmed && !isScreenFlashOn) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Status Pill (Click to open QR Modal)
                    Surface(
                        color = CardBackground.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable {
                            if (qrBitmap == null) loadSessionDetails()
                            showPairingModal = true
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(AccentGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$currentResolution Live (QR/PIN)",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Default.QrCode, contentDescription = "Show QR", tint = Purple80, modifier = Modifier.size(14.dp))
                        }
                    }

                    // Battery Indicator
                    Surface(
                        color = CardBackground.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Wifi, contentDescription = "Wi-Fi", tint = AccentGreen, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.BatteryChargingFull, contentDescription = "Battery", tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = "Live", color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Bottom Floating Controls
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .align(Alignment.BottomCenter),
                colors = CardDefaults.cardColors(containerColor = CardBackground.copy(alpha = 0.92f)),
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Dim Screen (Power Saver)
                    IconButton(onClick = { isScreenDimmed = true }) {
                        Icon(Icons.Default.Bedtime, contentDescription = "Dim Screen", tint = Color.LightGray)
                    }

                    // Switch Front/Back Camera
                    IconButton(onClick = {
                        service?.getWebRTCManager()?.switchCamera { isTorchOn = false }
                    }) {
                        Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Flip Camera", tint = Color.LightGray)
                    }

                    // Toggle Flashlight / Screen Light
                    IconButton(onClick = {
                        val facing = service?.getWebRTCManager()?.getCurrentFacing() ?: CameraFacing.BACK
                        if (facing == CameraFacing.FRONT) {
                            service?.toggleScreenFlash()
                        } else {
                            val state = service?.getWebRTCManager()?.toggleTorch() ?: false
                            isTorchOn = state
                        }
                    }) {
                        val facing = service?.getWebRTCManager()?.getCurrentFacing() ?: CameraFacing.BACK
                        val isActive = if (facing == CameraFacing.FRONT) isScreenFlashOn else isTorchOn
                        Icon(
                            if (isActive) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                            contentDescription = "Torch",
                            tint = if (isActive) Purple80 else Color.LightGray
                        )
                    }

                    // Dynamic Resolution Cycle (1080p / 720p / 480p)
                    IconButton(onClick = { cycleResolution() }) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Purple80.copy(alpha = 0.2f),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = currentResolution.replace("p", ""),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Purple80
                                )
                            }
                        }
                    }

                    // Show QR / PIN Code Modal
                    IconButton(onClick = {
                        if (qrBitmap == null) loadSessionDetails()
                        showPairingModal = true
                    }) {
                        Icon(Icons.Default.QrCode, contentDescription = "Mã Kết Nối", tint = Purple80)
                    }

                    // Settings
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.LightGray)
                    }

                    // Stop Service Button
                    IconButton(
                        onClick = {
                            CameraMonitoringService.stop(context)
                            onStopMonitoring()
                        }
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "Stop", tint = AccentRed)
                    }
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
                    text = "Baby Monitor v1.2.1 • Babe Host",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color.DarkGray
                )
            }
        }
    }
}
