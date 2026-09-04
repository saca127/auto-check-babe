package com.babymonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.babymonitor.core.model.DeviceRole
import com.babymonitor.core.security.EncryptedStorage
import com.babymonitor.core.update.AppUpdateManager
import com.babymonitor.core.update.AppVersionInfo
import com.babymonitor.core.update.ui.UpdateCountdownDialog
import com.babymonitor.feature.camera.ui.CameraScreen
import com.babymonitor.feature.onboarding.OnboardingScreen
import com.babymonitor.feature.pairing.CameraPairingScreen
import com.babymonitor.feature.pairing.ParentPairingScreen
import com.babymonitor.feature.parent.ui.ParentMonitorScreen
import com.babymonitor.feature.settings.SettingsScreen
import com.babymonitor.ui.theme.BabyMonitorTheme
import com.babymonitor.ui.theme.DarkBackground
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
            android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        setContent {
            BabyMonitorTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = DarkBackground
                ) {
                    val navController = rememberNavController()
                    val storage = remember { EncryptedStorage(this) }
                    val initialRole = remember { storage.getSelectedRole() }

                    val updateManager = remember { AppUpdateManager(this@MainActivity) }
                    val scope = rememberCoroutineScope()
                    var availableUpdate by remember { mutableStateOf<AppVersionInfo?>(null) }
                    var isDownloadingUpdate by remember { mutableStateOf(false) }
                    var downloadProgress by remember { mutableFloatStateOf(0f) }
                    var downloadError by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        val update = updateManager.checkForUpdate()
                        if (update != null) {
                            availableUpdate = update
                        }
                    }

                    availableUpdate?.let { updateInfo ->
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
                                availableUpdate = null
                            },
                            isDownloading = isDownloadingUpdate,
                            downloadProgress = downloadProgress,
                            downloadError = downloadError
                        )
                    }

                    val startDestination = when (initialRole) {
                        DeviceRole.CAMERA -> "camera_pairing"
                        DeviceRole.PARENT -> "parent_pairing"
                        null -> "onboarding"
                    }

                    NavHost(
                        navController = navController,
                        startDestination = startDestination
                    ) {
                        composable("onboarding") {
                            OnboardingScreen(
                                onRoleSelected = { role ->
                                    if (role == DeviceRole.CAMERA) {
                                        navController.navigate("camera_pairing") {
                                            popUpTo("onboarding") { inclusive = true }
                                        }
                                    } else {
                                        navController.navigate("parent_pairing") {
                                            popUpTo("onboarding") { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        composable("camera_pairing") {
                            CameraPairingScreen(
                                onPairingSuccess = { sessionId ->
                                    navController.navigate("camera_active/$sessionId") {
                                        popUpTo("camera_pairing") { inclusive = true }
                                    }
                                },
                                onNavigateToSettings = {
                                    navController.navigate("settings")
                                },
                                onNavigateBack = {
                                    storage.setSelectedRole(null)
                                    navController.navigate("onboarding") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(
                            route = "camera_active/{sessionId}",
                            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val sessionId = backStackEntry.arguments?.getString("sessionId") ?: ""
                            CameraScreen(
                                sessionId = sessionId,
                                onStopMonitoring = {
                                    navController.navigate("camera_pairing") {
                                        popUpTo("camera_active/$sessionId") { inclusive = true }
                                    }
                                },
                                onNavigateToSettings = {
                                    navController.navigate("settings")
                                }
                            )
                        }

                        composable("parent_pairing") {
                            ParentPairingScreen(
                                onPairingSuccess = { sessionId ->
                                    navController.navigate("parent_active/$sessionId") {
                                        popUpTo("parent_pairing") { inclusive = true }
                                    }
                                },
                                onNavigateBack = {
                                    storage.setSelectedRole(null)
                                    navController.navigate("onboarding") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                },
                                onNavigateToSettings = {
                                    navController.navigate("settings")
                                }
                            )
                        }

                        composable(
                            route = "parent_active/{sessionId}",
                            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val sessionId = backStackEntry.arguments?.getString("sessionId") ?: ""
                            ParentMonitorScreen(
                                sessionId = sessionId,
                                onDisconnect = {
                                    navController.navigate("parent_pairing") {
                                        popUpTo("parent_active/$sessionId") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable("settings") {
                            SettingsScreen(
                                onNavigateBack = {
                                    navController.popBackStack()
                                },
                                onResetRole = {
                                    navController.navigate("onboarding") {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
