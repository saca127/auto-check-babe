package com.babymonitor.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.babymonitor.core.model.DeviceRole
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.core.update.AppUpdateManager
import com.babymonitor.core.update.AppVersionInfo
import com.babymonitor.core.update.ui.UpdateCountdownDialog
import com.babymonitor.ui.theme.AccentAmber
import com.babymonitor.ui.theme.AccentGreen
import com.babymonitor.ui.theme.AccentRed
import com.babymonitor.ui.theme.CardBackground
import com.babymonitor.ui.theme.DarkBackground
import com.babymonitor.ui.theme.Purple80
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onResetRole: () -> Unit
) {
    val context = LocalContext.current
    val storage = remember { EncryptedStorage(context) }
    val scope = rememberCoroutineScope()
    val updateManager = remember { AppUpdateManager(context) }

    val currentVersionCode = remember { updateManager.getCurrentVersionCode() }
    val currentVersionName = remember { updateManager.getCurrentVersionName() }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateCheckStatus by remember { mutableStateOf("") }
    var pendingUpdateInfo by remember { mutableStateOf<AppVersionInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    var deviceName by remember { mutableStateOf(storage.getDeviceName()) }
    var serverUrl by remember { mutableStateOf(storage.getServerUrl()) }
    var selectedQuality by remember { mutableStateOf(storage.getVideoQuality()) }
    var batteryThreshold by remember { mutableStateOf(storage.getBatteryThreshold().toFloat()) }
    var keepScreenAwake by remember { mutableStateOf(storage.isKeepScreenOn()) }

    var pairedDeviceId by remember { mutableStateOf(storage.getPairedDeviceId()) }
    var pairedDeviceName by remember { mutableStateOf(storage.getPairedDeviceName()) }

    var useCustomPass by remember { mutableStateOf(storage.isCustomPassEnabled()) }
    var customParentPass by remember { mutableStateOf(storage.getCustomParentPass()) }
    var passwordVisible by remember { mutableStateOf(false) }

    var showUnpairDialog by remember { mutableStateOf(false) }

    fun saveSettings() {
        storage.setDeviceName(deviceName)
        storage.setServerUrl(serverUrl)
        storage.setVideoQuality(selectedQuality)
        storage.setBatteryThreshold(batteryThreshold.toInt())
        storage.setKeepScreenOn(keepScreenAwake)
        storage.setCustomPassEnabled(useCustomPass)
        storage.setCustomParentPass(customParentPass)
    }

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text("Unpair Device?") },
            text = { Text("This device will no longer be able to connect automatically.") },
            confirmButton = {
                Button(
                    onClick = {
                        storage.clearPairedDevice()
                        pairedDeviceId = null
                        pairedDeviceName = null
                        showUnpairDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Unpair")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showUnpairDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { saveSettings(); onNavigateBack() }) {
                        Icon(Icons.Default.Save, contentDescription = "Save", tint = Purple80)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkBackground)
            )
        },
        containerColor = DarkBackground
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Section: Device Configuration
            SettingsSectionHeader("Device Information")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = deviceName,
                        onValueChange = { deviceName = it },
                        label = { Text("Device Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Device ID", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            Text(storage.getDeviceId(), style = MaterialTheme.typography.bodyMedium, color = Color.White)
                        }

                        Button(
                            onClick = {
                                storage.setSelectedRole(null)
                                onResetRole()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CardBackground)
                        ) {
                            Text("Change Role", color = Purple80)
                        }
                    }
                }
            }

            // Section: Custom Parent Password
            SettingsSectionHeader("Mật Khẩu Riêng Cho Ba Mẹ (Parent Access Password)")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bật Mật Khẩu Cố Định", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Ba mẹ có thể nhập mật khẩu này trên Web hoặc máy khác để kết nối nhanh bất cứ lúc nào.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                        Switch(
                            checked = useCustomPass,
                            onCheckedChange = { useCustomPass = it }
                        )
                    }

                    if (useCustomPass) {
                        HorizontalDivider(color = Color.DarkGray)
                        OutlinedTextField(
                            value = customParentPass,
                            onValueChange = { customParentPass = it },
                            label = { Text("Mật khẩu riêng (Ví dụ: 123456 hoặc babe2026)") },
                            placeholder = { Text("Nhập mật khẩu...") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = if (passwordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                        tint = Purple80
                                    )
                                }
                            }
                        )
                    }
                }
            }

            // Section: Paired Devices
            SettingsSectionHeader("Paired Devices")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (pairedDeviceId != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(pairedDeviceName ?: "Paired Camera", fontWeight = FontWeight.Bold, color = Color.White)
                                Text("ID: $pairedDeviceId", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                            IconButton(onClick = { showUnpairDialog = true }) {
                                Icon(Icons.Default.Delete, contentDescription = "Unpair", tint = AccentRed)
                            }
                        }
                    } else {
                        Text("No paired device saved.", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Section: Signaling Server URL
            SettingsSectionHeader("Signaling Server")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Chọn nhanh máy chủ:", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = serverUrl == "https://auto-check-babe.onrender.com",
                            onClick = { serverUrl = "https://auto-check-babe.onrender.com" },
                            label = { Text("🌐 Cloud (Render)") }
                        )
                        FilterChip(
                            selected = serverUrl == "http://192.168.2.119:8080",
                            onClick = { serverUrl = "http://192.168.2.119:8080" },
                            label = { Text("🏠 Local (LAN)") }
                        )
                    }

                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("Server Base URL") },
                        placeholder = { Text("https://auto-check-babe.onrender.com") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            // Section: Video & Battery Preferences
            SettingsSectionHeader("Streaming & Battery Preferences")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Video Quality Preset", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("480p", "720p", "1080p").forEach { quality ->
                            FilterChip(
                                selected = selectedQuality == quality,
                                onClick = { selectedQuality = quality },
                                label = { Text(quality) }
                            )
                        }
                    }

                    HorizontalDivider(color = Color.DarkGray)

                    Column {
                        Text("Low Battery Warning: ${batteryThreshold.toInt()}%", color = Color.White)
                        Slider(
                            value = batteryThreshold,
                            onValueChange = { batteryThreshold = it },
                            valueRange = 10f..30f,
                            steps = 3
                        )
                    }

                    HorizontalDivider(color = Color.DarkGray)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Keep Screen On while streaming", color = Color.White)
                        Switch(
                            checked = keepScreenAwake,
                            onCheckedChange = { keepScreenAwake = it }
                        )
                    }
                }
            }

            // Section: App Version & OTA Update
            SettingsSectionHeader("Phiên Bản & Cập Nhật Ứng Dụng")
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Phiên bản hiện tại", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("v$currentVersionName (Mã: $currentVersionCode)", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }

                    if (updateCheckStatus.isNotBlank()) {
                        Text(
                            text = updateCheckStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateCheckStatus.contains("mới nhất")) AccentGreen else AccentAmber
                        )
                    }

                    Button(
                        onClick = {
                            isCheckingUpdate = true
                            updateCheckStatus = "Đang kiểm tra máy chủ..."
                            scope.launch {
                                val info = updateManager.checkForUpdate(serverUrl)
                                isCheckingUpdate = false
                                if (info != null) {
                                    updateCheckStatus = "Có bản mới: v${info.versionName}! Đang chuẩn bị cập nhật..."
                                    pendingUpdateInfo = info
                                } else {
                                    updateCheckStatus = "Bạn đang sử dụng phiên bản mới nhất (v$currentVersionName)."
                                }
                            }
                        },
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Purple80)
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Đang kiểm tra...", color = Color.Black)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.Black)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Kiểm Tra Cập Nhật Ngay", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Baby Monitor v1.2.1 • Build 2026.09",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.DarkGray
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        pendingUpdateInfo?.let { updateInfo ->
            UpdateCountdownDialog(
                versionInfo = updateInfo,
                onAccept = {
                    if (!isDownloadingUpdate) {
                        isDownloadingUpdate = true
                        downloadError = null
                        scope.launch {
                            updateManager.downloadAndInstallApk(
                                downloadUrl = updateInfo.downloadUrl,
                                onProgress = { p -> downloadProgress = p },
                                onError = { err ->
                                    isDownloadingUpdate = false
                                    downloadError = err
                                }
                            )
                        }
                    }
                },
                onDismiss = {
                    pendingUpdateInfo = null
                },
                isDownloading = isDownloadingUpdate,
                downloadProgress = downloadProgress,
                downloadError = downloadError
            )
        }
    }
}

@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = Purple80,
        fontWeight = FontWeight.Bold
    )
}
