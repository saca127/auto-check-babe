package com.babymonitor.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.babymonitor.core.security.EncryptedStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class AppVersionInfo(
    val versionCode: Long = 0,
    val versionName: String = "",
    val downloadUrl: String = "",
    val bundleUrl: String? = null,
    val releaseNotes: String? = null,
    val minSupportedVersion: Long = 1,
    val publishedAt: Long = 0
)

class AppUpdateManager(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun getCurrentVersionCode(): Long {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong()
            }
        } catch (e: Exception) {
            1L
        }
    }

    fun getCurrentVersionName(): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (e: Exception) {
            "1.0.0"
        }
    }

    suspend fun checkForUpdate(customServerUrl: String? = null): AppVersionInfo? = withContext(Dispatchers.IO) {
        val storage = EncryptedStorage(context)
        val baseUrl = customServerUrl ?: storage.getServerUrl()
        val url = "$baseUrl/api/v1/app/version"

        try {
            Log.d("AppUpdateManager", "Checking for updates at $url...")
            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()

            if (!response.isSuccessful) {
                Log.w("AppUpdateManager", "Check update failed with code: ${response.code}")
                return@withContext null
            }

            val body = response.body?.string() ?: return@withContext null
            val versionInfo = json.decodeFromString<AppVersionInfo>(body)
            val currentCode = getCurrentVersionCode()
            val currentName = getCurrentVersionName()

            Log.d("AppUpdateManager", "Current version: $currentName ($currentCode), Remote version: ${versionInfo.versionName} (${versionInfo.versionCode})")
            val isNewer = versionInfo.versionCode > currentCode || 
                (versionInfo.versionName.isNotBlank() && currentName.isNotBlank() && versionInfo.versionName != currentName && versionInfo.versionCode >= currentCode)

            if (isNewer) {
                return@withContext versionInfo
            }
        } catch (e: Exception) {
            Log.w("AppUpdateManager", "Error checking for updates", e)
        }
        return@withContext null
    }

    suspend fun downloadAndInstallApk(
        downloadUrl: String,
        onProgress: (Float) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        try {
            Log.d("AppUpdateManager", "Downloading APK from $downloadUrl...")
            val request = Request.Builder().url(downloadUrl).build()
            val response = client.newCall(request).execute()

            if (!response.isSuccessful) {
                withContext(Dispatchers.Main) { onError("Không thể tải file APK (${response.code})") }
                return@withContext
            }

            val body = response.body ?: run {
                withContext(Dispatchers.Main) { onError("Dữ liệu tải về trống") }
                return@withContext
            }

            val contentLength = body.contentLength()
            val outputFile = File(context.cacheDir, "BabyMonitor_update.apk")
            if (outputFile.exists()) outputFile.delete()

            body.byteStream().use { input ->
                FileOutputStream(outputFile).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    var totalRead = 0L

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        if (contentLength > 0) {
                            val progress = (totalRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                            withContext(Dispatchers.Main) {
                                onProgress(progress)
                            }
                        }
                    }
                    output.flush()
                }
            }

            Log.d("AppUpdateManager", "APK downloaded successfully: ${outputFile.absolutePath} (${outputFile.length()} bytes)")
            withContext(Dispatchers.Main) {
                onProgress(1f)
                installApk(outputFile)
            }
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Download error", e)
            withContext(Dispatchers.Main) {
                onError(e.message ?: "Lỗi tải file cập nhật")
            }
        }
    }

    fun installApk(apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(settingsIntent)
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Error launching APK installer", e)
        }
    }
}
