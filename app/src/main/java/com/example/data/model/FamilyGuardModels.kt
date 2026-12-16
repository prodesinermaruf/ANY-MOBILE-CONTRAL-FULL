package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val BOOTSTRAPPED_SUPER_ADMIN_EMAIL = "maruf60463000@gmail.com"

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AccountRole(val key: String, val displayLabel: String) {
    SUPER_ADMIN("super_admin", "Super Admin"),
    ADMIN("admin", "Administrator"),
    USER("user", "Family Member");

    companion object {
        fun fromKey(raw: String?): AccountRole =
            entries.firstOrNull { it.key == raw } ?: USER
    }
}

enum class AdminPermission(val key: String, val label: String) {
    VIEW_DEVICES("view_devices", "View Assigned Devices"),
    SEND_COMMANDS("send_commands", "Send Remote Commands"),
    MANAGE_LIMITS("manage_limits", "Configure App Limits"),
    REQUEST_SCREEN("request_screen", "Request Screen Share"),
    REQUEST_MEDIA("request_media", "Request Camera / Mic"),
    VIEW_ACTIVITY("view_activity", "View Usage & History");

    companion object {
        fun fromKey(raw: String?): AdminPermission? =
            entries.firstOrNull { it.key == raw }
    }
}

enum class SessionQualityMode(val key: String, val label: String, val targetFps: Int, val description: String) {
    LOW_5FPS("low_5fps", "5 FPS Snapshot Mode", 5, "Lightweight 5 FPS screen sharing without continuous video capture"),
    ADAPTIVE_60FPS("adaptive_60fps", "Adaptive High Quality (up to 60 FPS)", 60, "Smooth clarity with automatic bitrate adjustment");

    companion object {
        fun fromKey(raw: String?): SessionQualityMode =
            entries.firstOrNull { it.key == raw } ?: LOW_5FPS
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUri: String? = null,
    val phoneNumber: String? = null,
    val themeMode: String = "dark",
    val dashboardAtmosphere: String = "cobalt",
    val languageCode: String = "en",
    val notificationsEnabled: Boolean = true,
    val parentalPinHash: String? = null,
    val assignedAdminUids: List<String> = emptyList(),
    val accountActive: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminRole(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "admin",
    val active: Boolean = true,
    val permissions: List<String> = emptyList(),
    val assignedUserUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ManagedDevice(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val assignedAdminUids: List<String> = emptyList(),
    val deviceName: String = "",
    val model: String = "",
    val androidVersion: String = "",
    val appVersion: String = "1.0",
    val pairingStatus: String = "paired",
    val online: Boolean = true,
    val batteryPercent: Int = 100,
    val charging: Boolean = false,
    val networkType: String = "Wi-Fi",
    val syncHealth: String = "healthy",
    val foregroundSyncEnabled: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val dailyScreenTimeMinutes: Int = 0,
    val screenLocked: Boolean = false,
    val screenLockMessage: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String = "",
    val locationUpdatedAtMillis: Long = 0L,
    @ServerTimestamp val lastActiveAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class AppUsageEntry(
    val packageName: String,
    val appName: String,
    val minutesUsed: Int
) {
    fun encode(): String = "${packageName.take(80)}|${appName.replace("|", " ").take(40)}|$minutesUsed"

    companion object {
        fun decode(raw: String): AppUsageEntry? {
            val parts = raw.split("|")
            if (parts.size < 3) return null
            val mins = parts[2].toIntOrNull() ?: 0
            return AppUsageEntry(parts[0], parts[1], mins)
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UsageSnapshot(
    @DocumentId val id: String = "",
    val dayKey: String = "",
    val deviceId: String = "",
    val ownerUid: String = "",
    val assignedAdminUids: List<String> = emptyList(),
    val totalMinutes: Int = 0,
    val appEntries: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedEntries(): List<AppUsageEntry> = appEntries.mapNotNull { AppUsageEntry.decode(it) }
}

@Keep
@IgnoreExtraProperties
data class DevicePolicy(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val ownerUid: String = "",
    val assignedAdminUids: List<String> = emptyList(),
    val packageName: String = "",
    val appName: String = "",
    val dailyLimitMinutes: Int = 60,
    val allowedStartHour: Int = 7,
    val allowedEndHour: Int = 21,
    val warningThresholdPercent: Int = 85,
    val enabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PairingRequest(
    @DocumentId val id: String = "",
    val code: String = "",
    val requesterUid: String = "",
    val requesterName: String = "",
    val requesterRole: String = "user",
    val targetDeviceId: String = "",
    val targetDeviceName: String = "",
    val targetOwnerUid: String = "",
    val method: String = "qr",
    val status: String = "pending",
    val expiresAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DeviceCommand(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val ownerUid: String = "",
    val issuedByUid: String = "",
    val issuedByName: String = "",
    val commandType: String = "refresh_status",
    val payload: String = "",
    val status: String = "pending",
    val resultMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LiveSession(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val ownerUid: String = "",
    val requesterUid: String = "",
    val requesterName: String = "",
    val sessionType: String = "screen",
    val qualityMode: String = "low_5fps",
    val targetFps: Int = 5,
    val status: String = "requested",
    val sdpOffer: String = "",
    val sdpAnswer: String = "",
    val iceCandidates: List<String> = emptyList(),
    val stunServerUrl: String = "stun:stun.l.google.com:19302",
    val turnServerUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LiveSessionFrame(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val ownerUid: String = "",
    val requesterUid: String = "",
    val frameBase64: String = "",
    val width: Int = 360,
    val height: Int = 640,
    val frameSeq: Long = 0L,
    val fps: Int = 5,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ScreenControlEvent(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val deviceId: String = "",
    val ownerUid: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val actionType: String = "tap_pointer",
    val normX: Double = 0.5,
    val normY: Double = 0.5,
    val label: String = "",
    val status: String = "sent",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppNotification(
    @DocumentId val id: String = "",
    val recipientUid: String = "",
    val senderUid: String = "",
    val title: String = "",
    val body: String = "",
    val category: String = "system",
    val read: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    val action: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GlobalSettings(
    @DocumentId val id: String = "",
    val pairingTtlMinutes: Int = 10,
    val defaultQualityMode: String = "low_5fps",
    val stunServerUrl: String = "stun:stun.l.google.com:19302",
    val turnServerUrl: String = "",
    val requireExplicitApproval: Boolean = true,
    val autoConnectAllDevices: Boolean = true,
    val autoConnectAdminUids: List<String> = emptyList(),
    val screenControlEnabled: Boolean = true,
    val cameraAccessEnabled: Boolean = true,
    val micAccessEnabled: Boolean = true,
    val autoLogoutMinutes: Int = 30,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
