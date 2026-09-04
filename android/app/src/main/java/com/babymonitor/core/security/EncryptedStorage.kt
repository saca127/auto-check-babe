package com.babymonitor.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.babymonitor.core.model.DeviceRole
import java.util.UUID

class EncryptedStorage(context: Context) {

    private val sharedPreferences: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        sharedPreferences = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    companion object {
        private const val PREFS_NAME = "baby_monitor_secure_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_SELECTED_ROLE = "selected_role"
        private const val KEY_PAIRED_DEVICE_ID = "paired_device_id"
        private const val KEY_PAIRED_DEVICE_NAME = "paired_device_name"
        private const val KEY_PAIRED_TOKEN = "paired_token"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_VIDEO_QUALITY = "video_quality"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_BATTERY_THRESHOLD = "battery_threshold"
        private const val KEY_CUSTOM_PARENT_PASS = "custom_parent_pass"
        private const val KEY_USE_CUSTOM_PASS = "use_custom_pass"

        const val DEFAULT_SERVER_URL = "https://auto-check-babe.onrender.com"
        const val LOCAL_SERVER_URL = "http://192.168.2.119:8080"
    }

    fun getDeviceId(): String {
        var id = sharedPreferences.getString(KEY_DEVICE_ID, null)
        if (id == null) {
            id = "DEV-" + UUID.randomUUID().toString().substring(0, 8).uppercase()
            sharedPreferences.edit().putString(KEY_DEVICE_ID, id).apply()
        }
        return id
    }

    fun getDeviceName(): String {
        return sharedPreferences.getString(KEY_DEVICE_NAME, "Baby Phone") ?: "Baby Phone"
    }

    fun setDeviceName(name: String) {
        sharedPreferences.edit().putString(KEY_DEVICE_NAME, name).apply()
    }

    fun getSelectedRole(): DeviceRole? {
        val roleStr = sharedPreferences.getString(KEY_SELECTED_ROLE, null) ?: return null
        return try {
            DeviceRole.valueOf(roleStr)
        } catch (e: Exception) {
            null
        }
    }

    fun setSelectedRole(role: DeviceRole?) {
        if (role == null) {
            sharedPreferences.edit().remove(KEY_SELECTED_ROLE).apply()
        } else {
            sharedPreferences.edit().putString(KEY_SELECTED_ROLE, role.name).apply()
        }
    }

    fun getPairedDeviceId(): String? = sharedPreferences.getString(KEY_PAIRED_DEVICE_ID, null)

    fun getPairedDeviceName(): String? = sharedPreferences.getString(KEY_PAIRED_DEVICE_NAME, null)

    fun getPairedToken(): String? = sharedPreferences.getString(KEY_PAIRED_TOKEN, null)

    fun setPairedDevice(deviceId: String, deviceName: String, token: String) {
        sharedPreferences.edit()
            .putString(KEY_PAIRED_DEVICE_ID, deviceId)
            .putString(KEY_PAIRED_DEVICE_NAME, deviceName)
            .putString(KEY_PAIRED_TOKEN, token)
            .apply()
    }

    fun savePairedDevice(deviceId: String, deviceName: String, token: String) {
        setPairedDevice(deviceId, deviceName, token)
    }

    fun clearPairedDevice() {
        sharedPreferences.edit()
            .remove(KEY_PAIRED_DEVICE_ID)
            .remove(KEY_PAIRED_DEVICE_NAME)
            .remove(KEY_PAIRED_TOKEN)
            .apply()
    }

    fun getServerUrl(): String {
        val saved = sharedPreferences.getString(KEY_SERVER_URL, null)
        if (saved == null || saved == "http://192.168.1.100:8080" || saved == "http://192.168.2.119:8080") {
            return DEFAULT_SERVER_URL
        }
        return saved
    }

    fun setServerUrl(url: String) {
        sharedPreferences.edit().putString(KEY_SERVER_URL, url).apply()
    }

    fun getVideoQuality(): String = sharedPreferences.getString(KEY_VIDEO_QUALITY, "1080p") ?: "1080p"

    fun setVideoQuality(quality: String) {
        sharedPreferences.edit().putString(KEY_VIDEO_QUALITY, quality).apply()
    }

    fun isKeepScreenOn(): Boolean = sharedPreferences.getBoolean(KEY_KEEP_SCREEN_ON, true)

    fun setKeepScreenOn(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
    }

    fun getBatteryThreshold(): Int = sharedPreferences.getInt(KEY_BATTERY_THRESHOLD, 20)

    fun setBatteryThreshold(threshold: Int) {
        sharedPreferences.edit().putInt(KEY_BATTERY_THRESHOLD, threshold).apply()
    }

    fun isCustomPassEnabled(): Boolean = sharedPreferences.getBoolean(KEY_USE_CUSTOM_PASS, false)

    fun setCustomPassEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_USE_CUSTOM_PASS, enabled).apply()
    }

    fun getCustomParentPass(): String = sharedPreferences.getString(KEY_CUSTOM_PARENT_PASS, "") ?: ""

    fun setCustomParentPass(pass: String) {
        sharedPreferences.edit().putString(KEY_CUSTOM_PARENT_PASS, pass.trim()).apply()
    }
}
