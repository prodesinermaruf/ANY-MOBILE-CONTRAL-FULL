package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.util.UUID

private val Context.familyGuardDataStore by preferencesDataStore(name = "familyguard_prefs")

class LocalPreferencesManager(private val context: Context) {

    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val LEGACY_DEVICE_OWNER_UID = stringPreferencesKey("legacy_device_owner_uid")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val FOREGROUND_SYNC = booleanPreferencesKey("foreground_sync_enabled")
        val LAST_SYNC_MILLIS = longPreferencesKey("last_sync_millis")
        val RECONNECT_ATTEMPTS = longPreferencesKey("reconnect_attempts")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val HARDWARE_SALT = stringPreferencesKey("hardware_device_salt")

        fun scopedDeviceIdKey(ownerUid: String) =
            stringPreferencesKey("device_id_hw_v2_${ownerUid.replace(Regex("[^a-zA-Z0-9]"), "").take(16)}")
    }

    val onboardingCompleted: Flow<Boolean> =
        context.familyGuardDataStore.data.map { it[Keys.ONBOARDING_DONE] ?: false }

    val foregroundSyncEnabled: Flow<Boolean> =
        context.familyGuardDataStore.data.map { it[Keys.FOREGROUND_SYNC] ?: false }

    val lastSyncMillis: Flow<Long> =
        context.familyGuardDataStore.data.map { it[Keys.LAST_SYNC_MILLIS] ?: 0L }

    val reconnectAttempts: Flow<Long> =
        context.familyGuardDataStore.data.map { it[Keys.RECONNECT_ATTEMPTS] ?: 0L }

    @SuppressLint("HardwareIds")
    suspend fun getOrCreateDeviceId(ownerUid: String? = null): String {
        val prefsData = context.familyGuardDataStore.data.first()
        val existingSalt = prefsData[Keys.HARDWARE_SALT]
        val hwSalt = if (!existingSalt.isNullOrBlank()) {
            existingSalt
        } else {
            val androidId = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull().orEmpty().replace(Regex("[^a-zA-Z0-9]"), "").lowercase()
            val freshSalt = androidId.takeIf { it.length >= 6 }?.take(8)
                ?: UUID.randomUUID().toString().replace("-", "").take(8)
            context.familyGuardDataStore.edit { it[Keys.HARDWARE_SALT] = freshSalt }
            freshSalt
        }

        val cleanUid = ownerUid?.trim().orEmpty()
        if (cleanUid.isNotEmpty()) {
            val scopedKey = Keys.scopedDeviceIdKey(cleanUid)
            val existingScoped = prefsData[scopedKey]
            if (!existingScoped.isNullOrBlank()) return existingScoped

            // Unique per-physical-device ID scoped to user + hardware salt so two phones
            // signed into the same Google account NEVER collide or control each other!
            val uidPart = cleanUid.replace(Regex("[^a-zA-Z0-9]"), "").take(10).lowercase().ifBlank { "usr" }
            val uniqueHwId = "fg_${uidPart}_${hwSalt}"
            context.familyGuardDataStore.edit { it[scopedKey] = uniqueHwId }
            return uniqueHwId
        }

        val existing = prefsData[Keys.DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "fg_${hwSalt}_${UUID.randomUUID().toString().replace("-", "").take(6)}"
        context.familyGuardDataStore.edit { it[Keys.DEVICE_ID] = generated }
        return generated
    }

    suspend fun adoptDeviceIdForUser(ownerUid: String, deviceId: String) {
        val cleanUid = ownerUid.trim()
        val cleanDev = deviceId.trim()
        if (cleanUid.isNotEmpty() && cleanDev.isNotEmpty()) {
            context.familyGuardDataStore.edit { it[Keys.scopedDeviceIdKey(cleanUid)] = cleanDev }
        }
    }

    suspend fun getDeviceName(): String {
        val saved = context.familyGuardDataStore.data.first()[Keys.DEVICE_NAME]
        if (!saved.isNullOrBlank()) return saved
        val defaultName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim().take(60)
        context.familyGuardDataStore.edit { it[Keys.DEVICE_NAME] = defaultName }
        return defaultName
    }

    suspend fun setDeviceName(name: String) {
        val clean = name.trim().take(80)
        if (clean.isNotEmpty()) {
            context.familyGuardDataStore.edit { it[Keys.DEVICE_NAME] = clean }
        }
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.familyGuardDataStore.edit { it[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun setForegroundSyncEnabled(enabled: Boolean) {
        context.familyGuardDataStore.edit { it[Keys.FOREGROUND_SYNC] = enabled }
    }

    suspend fun recordSyncHeartbeat(resetRetries: Boolean = true) {
        context.familyGuardDataStore.edit {
            it[Keys.LAST_SYNC_MILLIS] = System.currentTimeMillis()
            if (resetRetries) it[Keys.RECONNECT_ATTEMPTS] = 0L
        }
    }

    suspend fun incrementReconnectAttempts() {
        context.familyGuardDataStore.edit {
            val prev = it[Keys.RECONNECT_ATTEMPTS] ?: 0L
            it[Keys.RECONNECT_ATTEMPTS] = prev + 1L
        }
    }

    companion object {
        fun deterministicDeviceIdForUser(ownerUid: String): String {
            val clean = ownerUid.replace(Regex("[^a-zA-Z0-9]"), "").take(16).lowercase()
            return "fg_u_${clean.ifBlank { "member" }}"
        }

        fun sha256Pin(pin: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest("fg_pin_v1:$pin".toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }
}
