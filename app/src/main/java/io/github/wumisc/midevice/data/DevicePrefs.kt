package io.github.wumisc.midevice.data

import android.content.Context
import android.util.Log
import io.github.wumisc.midevice.model.Device

/** 真实设备（局域网 miIO）配置持久化：Token 使用 Android Keystore 加密，不再落明文。 */
class DevicePrefs(
    context: Context,
    private val cipher: SecretCipher = AndroidKeystoreCipher(),
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRealDevices(): List<Device> {
        val raw = prefs.getString(KEY_REAL, null) ?: return emptyList()
        val decoded = DevicePrefsCodec.decode(raw, cipher)
        if (decoded.needsMigration && decoded.devices.isNotEmpty()) {
            saveRealDevices(decoded.devices)
        }
        return decoded.devices
    }

    fun saveRealDevices(devices: List<Device>) {
        val json = try {
            DevicePrefsCodec.encode(devices, cipher)
        } catch (e: Exception) {
            Log.w(TAG, "Token 加密失败，保留旧配置", e)
            return
        }
        prefs.edit().putString(KEY_REAL, json).apply()
    }

    companion object {
        private const val TAG = "DevicePrefs"
        private const val PREFS_NAME = "midevice_devices"
        private const val KEY_REAL = "real_devices_v1"
    }
}