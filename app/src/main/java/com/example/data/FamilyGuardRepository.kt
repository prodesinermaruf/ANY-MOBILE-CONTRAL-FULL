package com.example.data

import android.content.Context
import com.example.R
import com.example.data.model.AccountRole
import com.example.data.model.AdminRole
import com.example.data.model.AppNotification
import com.example.data.model.AppUsageEntry
import com.example.data.model.AuditLog
import com.example.data.model.DevicePolicy
import com.example.data.model.GlobalSettings
import com.example.data.model.ManagedDevice
import com.example.data.model.UsageSnapshot
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FamilyGuardRepository(
    val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun currentEmail(): String = auth.currentUser?.email.orEmpty()

    private fun <T> Flow<T>.logAndRethrow(uid: String, op: OperationType, path: String): Flow<T> =
        catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            val toLog = firestoreError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    // --- USER PROFILES ---

    fun observeUserProfile(uid: String): Flow<UserProfile?> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    fun observeUsersForRole(uid: String, isBootstrappedSuper: Boolean, role: AccountRole): Flow<List<UserProfile>> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "users"
        val query = when {
            isBootstrappedSuper || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN ->
                db.collection("users")
            else -> db.collection("users").whereEqualTo("uid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun fetchAutoConnectAdminUids(): List<String> {
        return try {
            val snap = db.collection("appSettings").document("global").get().await()
            if (!snap.exists()) return emptyList()
            val enabled = snap.getBoolean("autoConnectAllDevices") ?: true
            if (!enabled) return emptyList()
            (snap.get("autoConnectAdminUids") as? List<*>)
                ?.filterIsInstance<String>()
                ?.filter { it.isNotBlank() }
                ?.distinct()
                ?.take(10)
                .orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun bootstrapAutoConnectForSuperAdmin(superAdminUid: String): Result<Int> {
        val path = "appSettings/global"
        return try {
            requireUserId()
            val settingsRef = db.collection("appSettings").document("global")
            val existingSettings = settingsRef.get().await()
            val autoEnabled = existingSettings.getBoolean("autoConnectAllDevices") ?: true
            val existingAutoUids = (existingSettings.get("autoConnectAdminUids") as? List<*>)
                ?.filterIsInstance<String>()
                .orEmpty()

            val activeAdminUids = try {
                db.collection("adminRoles").get().await().documents
                    .filter { it.getBoolean("active") == true }
                    .mapNotNull { it.getString("uid") }
            } catch (_: Exception) {
                emptyList()
            }

            val mergedAdmins = (listOf(superAdminUid) + activeAdminUids + existingAutoUids)
                .filter { it.isNotBlank() }
                .distinct()
                .take(10)

            settingsRef.set(
                mapOf(
                    "pairingTtlMinutes" to ((existingSettings.getLong("pairingTtlMinutes")?.toInt()) ?: 10).coerceIn(2, 60),
                    "defaultQualityMode" to (existingSettings.getString("defaultQualityMode") ?: "low_5fps"),
                    "stunServerUrl" to (existingSettings.getString("stunServerUrl") ?: "stun:stun.l.google.com:19302"),
                    "turnServerUrl" to (existingSettings.getString("turnServerUrl") ?: ""),
                    "requireExplicitApproval" to (existingSettings.getBoolean("requireExplicitApproval") ?: true),
                    "autoConnectAllDevices" to autoEnabled,
                    "autoConnectAdminUids" to mergedAdmins,
                    "screenControlEnabled" to (existingSettings.getBoolean("screenControlEnabled") ?: true),
                    "cameraAccessEnabled" to (existingSettings.getBoolean("cameraAccessEnabled") ?: true),
                    "micAccessEnabled" to (existingSettings.getBoolean("micAccessEnabled") ?: true),
                    "autoLogoutMinutes" to ((existingSettings.getLong("autoLogoutMinutes")?.toInt()) ?: 30).coerceIn(0, 120),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            var linkedCount = 0
            if (autoEnabled && mergedAdmins.isNotEmpty()) {
                linkedCount = propagateAutoAdminsToAllDevicesAndUsers(mergedAdmins)
            }
            Result.success(linkedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun propagateAutoAdminsToAllDevicesAndUsers(adminUids: List<String>): Int {
        var updatedCount = 0
        val cleanAdmins = adminUids.filter { it.isNotBlank() }.distinct().take(10)
        if (cleanAdmins.isEmpty()) return 0
        try {
            val deviceSnaps = db.collection("devices").get().await()
            val ownerUidsWithDevices = mutableSetOf<String>()
            for (doc in deviceSnaps.documents) {
                val status = doc.getString("pairingStatus") ?: "paired"
                val ownerUid = doc.getString("ownerUid").orEmpty()
                if (ownerUid.isNotBlank()) ownerUidsWithDevices.add(ownerUid)
                if (status == "revoked") continue
                val existing = (doc.get("assignedAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
                val desired = (existing + cleanAdmins.filter { it != ownerUid }).distinct().take(10)
                if (desired != existing) {
                    doc.reference.update(
                        mapOf(
                            "assignedAdminUids" to desired,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    updatedCount++
                }
            }
            val userSnaps = db.collection("users").get().await()
            for (doc in userSnaps.documents) {
                val userObj = doc.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val uid = doc.getString("uid").orEmpty()
                val existing = (doc.get("assignedAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
                val desired = (existing + cleanAdmins.filter { it != uid }).distinct().take(10)
                if (desired != existing) {
                    doc.reference.update(
                        mapOf(
                            "assignedAdminUids" to desired,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                // Auto-provision a deterministic device record for any signed-up user without a device doc yet
                if (uid.isNotBlank() && uid !in ownerUidsWithDevices && userObj != null) {
                    val provisioned = ensureDeviceForUser(userObj, cleanAdmins)
                    if (provisioned.isSuccess) {
                        ownerUidsWithDevices.add(uid)
                        updatedCount++
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Non-fatal propagation fallback
        }
        return updatedCount
    }

    /**
     * Ensures the currently signed-in active Admin is linked to [device] (`assignedAdminUids` + `paired`)
     * so a single click on any device immediately connects Live Screen, Camera, Mic, GPS, and Remote Control.
     */
    suspend fun ensureAdminConnectedToDevice(device: ManagedDevice): Result<ManagedDevice> {
        val adminUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        if (device.ownerUid == adminUid) return Result.success(device)
        val alreadyLinked = adminUid in device.assignedAdminUids && device.pairingStatus == "paired"
        if (alreadyLinked) return Result.success(device)
        val path = "devices/${device.deviceId}"
        return try {
            val mergedAdmins = (device.assignedAdminUids + adminUid)
                .filter { it.isNotBlank() && it != device.ownerUid }
                .distinct()
                .take(10)
            db.collection("devices").document(device.deviceId).update(
                mapOf(
                    "assignedAdminUids" to mergedAdmins,
                    "pairingStatus" to "paired",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent(
                "ADMIN_DEVICE_CONNECTED",
                "device",
                device.deviceId,
                "Admin 1-click connected to ${device.deviceName.ifBlank { device.model }}"
            )
            Result.success(
                device.copy(
                    assignedAdminUids = mergedAdmins,
                    pairingStatus = "paired"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Links an active Admin account to every registered device & provisions any signed-up users
     * who have not synced a device document yet.
     */
    suspend fun connectAdminToAllDevices(adminUid: String): Result<Int> {
        val path = "devices"
        return try {
            requireUserId()
            var connectedCount = 0
            val deviceSnaps = db.collection("devices").get().await()
            val ownerUidsWithDevices = mutableSetOf<String>()
            for (doc in deviceSnaps.documents) {
                val ownerUid = doc.getString("ownerUid").orEmpty()
                if (ownerUid.isNotBlank()) ownerUidsWithDevices.add(ownerUid)
                if (ownerUid == adminUid) continue
                val existing = (doc.get("assignedAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
                val status = doc.getString("pairingStatus") ?: "paired"
                val desired = (existing + adminUid).filter { it.isNotBlank() && it != ownerUid }.distinct().take(10)
                if (desired != existing || status != "paired") {
                    doc.reference.update(
                        mapOf(
                            "assignedAdminUids" to desired,
                            "pairingStatus" to "paired",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    connectedCount++
                }
            }
            val userSnaps = db.collection("users").get().await()
            for (doc in userSnaps.documents) {
                val userObj = doc.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val uid = doc.getString("uid").orEmpty()
                if (uid.isNotBlank() && uid != adminUid && uid !in ownerUidsWithDevices && userObj != null) {
                    val provisioned = ensureDeviceForUser(userObj, listOf(adminUid))
                    if (provisioned.isSuccess) {
                        ownerUidsWithDevices.add(uid)
                        connectedCount++
                    }
                }
            }
            Result.success(connectedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Ensures an existing app user has a live paired ManagedDevice document so Admin can open
     * the full Device Control Cockpit (Live Screen, Camera, Location, Audio, App Manager, Pause)
     * immediately — and when the child's phone syncs, it binds to the exact same deterministic deviceId.
     */
    suspend fun ensureDeviceForUser(
        user: UserProfile,
        overrideAdminUids: List<String>? = null
    ): Result<ManagedDevice> {
        val currentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val deviceId = LocalPreferencesManager.deterministicDeviceIdForUser(user.uid)
        val path = "devices/$deviceId"
        return try {
            val docRef = db.collection("devices").document(deviceId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val dev = existing.toObject(ManagedDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (dev != null) return Result.success(dev)
            }
            val autoAdmins = (overrideAdminUids ?: (listOf(currentUid) + fetchAutoConnectAdminUids()))
                .filter { it.isNotBlank() && it != user.uid }
                .distinct()
                .take(10)
            val cleanName = user.displayName.trim()
                .ifBlank { user.email.substringBefore("@").ifBlank { "Family Device" } }
                .take(68)
            val deviceLabel = "$cleanName's Device".take(80)
            val createMap = mapOf(
                "deviceId" to deviceId,
                "ownerUid" to user.uid,
                "ownerName" to cleanName.take(80),
                "assignedAdminUids" to autoAdmins,
                "deviceName" to deviceLabel,
                "model" to "Android Phone",
                "androidVersion" to "Android",
                "appVersion" to "1.0",
                "pairingStatus" to "paired",
                "online" to false,
                "batteryPercent" to -1,
                "charging" to false,
                "networkType" to "Waiting Sync",
                "syncHealth" to "reconnecting",
                "foregroundSyncEnabled" to true,
                "usageAccessGranted" to false,
                "dailyScreenTimeMinutes" to 0,
                "screenLocked" to false,
                "screenLockMessage" to "",
                "lastActiveAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createMap).await()
            logAuditEvent("DEVICE_PROVISIONED", "device", deviceId, "Auto-linked control cockpit for ${user.displayName}")
            val created = ManagedDevice(
                deviceId = deviceId,
                ownerUid = user.uid,
                ownerName = cleanName.take(80),
                assignedAdminUids = autoAdmins,
                deviceName = deviceLabel,
                model = "Android Phone",
                androidVersion = "Android",
                appVersion = "1.0",
                pairingStatus = "paired",
                online = false,
                batteryPercent = -1,
                charging = false,
                networkType = "Waiting Sync",
                syncHealth = "reconnecting",
                foregroundSyncEnabled = true,
                usageAccessGranted = false,
                dailyScreenTimeMinutes = 0,
                screenLocked = false,
                screenLockMessage = ""
            )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val autoAdmins = fetchAutoConnectAdminUids().filter { it != uid }.take(10)
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val displayName = (user.displayName?.takeIf { it.isNotBlank() }
                    ?: user.email?.substringBefore("@")
                    ?: "FamilyGuard User").take(80)
                val payload = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "displayName" to displayName,
                    "email" to (user.email ?: "").take(160),
                    "photoUri" to user.photoUrl?.toString()?.take(600),
                    "themeMode" to "dark",
                    "dashboardAtmosphere" to "cobalt",
                    "languageCode" to "en",
                    "notificationsEnabled" to true,
                    "assignedAdminUids" to autoAdmins,
                    "accountActive" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
                logAuditEvent("ACCOUNT_CREATED", "user", uid, "Initialized FamilyGuard user profile (auto-linked admins: ${autoAdmins.size})")
            } else if (autoAdmins.isNotEmpty()) {
                val existingAdmins = (snap.get("assignedAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
                if (!existingAdmins.containsAll(autoAdmins)) {
                    docRef.update(
                        mapOf(
                            "assignedAdminUids" to autoAdmins,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserProfile(
        displayName: String,
        phoneNumber: String?,
        photoUri: String?,
        themeMode: String,
        dashboardAtmosphere: String,
        languageCode: String,
        notificationsEnabled: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val cleanName = displayName.trim().ifBlank { "FamilyGuard User" }.take(80)
            val updates = mutableMapOf<String, Any>(
                "displayName" to cleanName,
                "themeMode" to themeMode.takeIf { it in listOf("system", "light", "dark") }.orEmpty().ifBlank { "dark" },
                "dashboardAtmosphere" to dashboardAtmosphere.takeIf { it in listOf("cobalt", "emerald", "indigo", "teal", "orange") }.orEmpty().ifBlank { "cobalt" },
                "languageCode" to languageCode.trim().ifBlank { "en" }.take(12),
                "notificationsEnabled" to notificationsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!phoneNumber.isNullOrBlank()) updates["phoneNumber"] = phoneNumber.trim().take(32)
            if (!photoUri.isNullOrBlank()) updates["photoUri"] = photoUri.trim().take(600)
            db.collection("users").document(uid).update(updates).await()
            logAuditEvent("PROFILE_UPDATED", "user", uid, "Updated profile & appearance settings")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateParentalPinHash(pinHash: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "parentalPinHash" to pinHash.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent("PARENTAL_PIN_UPDATED", "user", uid, "Configured local parental security PIN")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setUserAccountActive(targetUid: String, active: Boolean): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            requireUserId()
            db.collection("users").document(targetUid).update(
                mapOf(
                    "accountActive" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent(
                if (active) "USER_ENABLED" else "USER_DISABLED",
                "user",
                targetUid,
                if (active) "Re-enabled user account" else "Disabled user account"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- ADMIN ROLES ---

    fun observeMyAdminRole(uid: String): Flow<AdminRole?> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "adminRoles/$uid"
        emitAll(
            db.collection("adminRoles").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(AdminRole::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    fun observeAdminRoles(uid: String, isBootstrappedSuper: Boolean): Flow<List<AdminRole>> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "adminRoles"
        val query = if (isBootstrappedSuper) {
            db.collection("adminRoles")
        } else {
            db.collection("adminRoles").whereEqualTo("uid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(AdminRole::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertAdminRole(
        targetUid: String,
        email: String,
        displayName: String,
        role: String,
        active: Boolean,
        permissions: List<String>,
        assignedUserUids: List<String>
    ): Result<Unit> {
        val cleanUid = targetUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
        if (cleanUid.isBlank()) return Result.failure(IllegalArgumentException("Valid Admin UID required"))
        val path = "adminRoles/$cleanUid"
        return try {
            requireUserId()
            val docRef = db.collection("adminRoles").document(cleanUid)
            val existing = docRef.get().await()
            val cleanPerms = permissions.distinct().take(12)
            val cleanAssigned = assignedUserUids.distinct().take(20)
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "email" to email.trim().take(160),
                        "displayName" to displayName.trim().ifBlank { "Administrator" }.take(80),
                        "role" to if (role == "super_admin") "super_admin" else "admin",
                        "active" to active,
                        "permissions" to cleanPerms,
                        "assignedUserUids" to cleanAssigned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                logAuditEvent("ADMIN_UPDATED", "adminRole", cleanUid, "Updated administrator permissions & scope")
            } else {
                docRef.set(
                    mapOf(
                        "uid" to cleanUid,
                        "email" to email.trim().ifBlank { "$cleanUid@familyguard.app" }.take(160),
                        "displayName" to displayName.trim().ifBlank { "Administrator" }.take(80),
                        "role" to if (role == "super_admin") "super_admin" else "admin",
                        "active" to active,
                        "permissions" to cleanPerms,
                        "assignedUserUids" to cleanAssigned,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                logAuditEvent("ADMIN_ADDED", "adminRole", cleanUid, "Added new administrator ($email)")
            }
            // Keep global auto-connect admin list synchronized
            val currentUid = auth.currentUser?.uid
            if (currentUid != null) {
                bootstrapAutoConnectForSuperAdmin(currentUid)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun removeAdminRole(targetUid: String): Result<Unit> {
        val path = "adminRoles/$targetUid"
        return try {
            val actorUid = requireUserId()
            db.collection("adminRoles").document(targetUid).delete().await()
            logAuditEvent("ADMIN_REMOVED", "adminRole", targetUid, "Removed administrator role")
            // Refresh global auto-connect list excluding removed admin
            val settingsRef = db.collection("appSettings").document("global")
            val snap = settingsRef.get().await()
            if (snap.exists()) {
                val filtered = (snap.get("autoConnectAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.filter { it != targetUid }
                    ?.distinct()
                    ?.take(10)
                    ?: listOf(actorUid)
                settingsRef.update(
                    mapOf(
                        "autoConnectAdminUids" to filtered,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- DEVICES ---

    fun observeDevicesForRole(uid: String, isBootstrappedSuper: Boolean, role: AccountRole): Flow<List<ManagedDevice>> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "devices"
        val query = when {
            isBootstrappedSuper || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN ->
                db.collection("devices")
            else -> db.collection("devices").whereEqualTo("ownerUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(ManagedDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.lastActiveAt ?: it.updatedAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun registerOrHeartbeatDevice(
        deviceId: String,
        ownerName: String,
        deviceName: String,
        model: String,
        androidVersion: String,
        appVersion: String,
        batteryPercent: Int,
        charging: Boolean,
        networkType: String,
        syncHealth: String,
        foregroundSyncEnabled: Boolean,
        usageAccessGranted: Boolean,
        dailyScreenTimeMinutes: Int,
        latitude: Double? = null,
        longitude: Double? = null,
        locationLabel: String = "",
        locationUpdatedAtMillis: Long = 0L
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "devices/$deviceId"
        return try {
            val autoAdmins = fetchAutoConnectAdminUids().filter { it != uid }.take(10)
            val docRef = db.collection("devices").document(deviceId)
            val snap = docRef.get().await()
            val clampedBattery = batteryPercent.coerceIn(-1, 100)
            val clampedUsage = dailyScreenTimeMinutes.coerceIn(0, 1440)
            val validHealth = syncHealth.takeIf { it in listOf("healthy", "restricted", "offline", "reconnecting") } ?: "healthy"
            val hasValidLocation = latitude != null && longitude != null &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0
            if (snap.exists()) {
                val existingOwner = snap.getString("ownerUid")
                if (existingOwner == uid) {
                    val existingStatus = snap.getString("pairingStatus") ?: "paired"
                    val existingAdmins = (snap.get("assignedAdminUids") as? List<*>)
                        ?.filterIsInstance<String>()
                        .orEmpty()
                    val mergedAdmins = if (existingStatus != "revoked") {
                        (existingAdmins + autoAdmins).distinct().take(10)
                    } else {
                        existingAdmins
                    }
                    val updateMap = mutableMapOf<String, Any>(
                        "ownerName" to ownerName.trim().ifBlank { "Device Owner" }.take(80),
                        "deviceName" to deviceName.trim().ifBlank { model }.take(80),
                        "assignedAdminUids" to mergedAdmins,
                        "androidVersion" to androidVersion.take(32),
                        "appVersion" to appVersion.take(32),
                        "online" to (networkType != "Offline"),
                        "batteryPercent" to clampedBattery,
                        "charging" to charging,
                        "networkType" to networkType.ifBlank { "Unknown" }.take(32),
                        "syncHealth" to validHealth,
                        "foregroundSyncEnabled" to foregroundSyncEnabled,
                        "usageAccessGranted" to usageAccessGranted,
                        "dailyScreenTimeMinutes" to clampedUsage,
                        "lastActiveAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (hasValidLocation) {
                        updateMap["latitude"] = latitude!!
                        updateMap["longitude"] = longitude!!
                        updateMap["locationLabel"] = locationLabel.trim().take(160)
                        updateMap["locationUpdatedAtMillis"] = locationUpdatedAtMillis.coerceAtLeast(0L)
                    }
                    docRef.update(updateMap).await()
                }
            } else {
                val createMap = mutableMapOf<String, Any>(
                    "deviceId" to deviceId,
                    "ownerUid" to uid,
                    "ownerName" to ownerName.trim().ifBlank { "Device Owner" }.take(80),
                    "assignedAdminUids" to autoAdmins,
                    "deviceName" to deviceName.trim().ifBlank { model }.take(80),
                    "model" to model.ifBlank { "Android Device" }.take(80),
                    "androidVersion" to androidVersion.ifBlank { "14" }.take(32),
                    "appVersion" to appVersion.ifBlank { "1.0" }.take(32),
                    "pairingStatus" to "paired",
                    "online" to (networkType != "Offline"),
                    "batteryPercent" to clampedBattery,
                    "charging" to charging,
                    "networkType" to networkType.ifBlank { "Wi-Fi" }.take(32),
                    "syncHealth" to validHealth,
                    "foregroundSyncEnabled" to foregroundSyncEnabled,
                    "usageAccessGranted" to usageAccessGranted,
                    "dailyScreenTimeMinutes" to clampedUsage,
                    "screenLocked" to false,
                    "screenLockMessage" to "",
                    "lastActiveAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (hasValidLocation) {
                    createMap["latitude"] = latitude!!
                    createMap["longitude"] = longitude!!
                    createMap["locationLabel"] = locationLabel.trim().take(160)
                    createMap["locationUpdatedAtMillis"] = locationUpdatedAtMillis.coerceAtLeast(0L)
                }
                docRef.set(createMap).await()
                logAuditEvent("DEVICE_REGISTERED", "device", deviceId, "Auto-connected Android device $deviceName to ${autoAdmins.size} admin(s)")
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setDeviceScreenLock(
        device: ManagedDevice,
        locked: Boolean,
        message: String
    ): Result<Unit> {
        val path = "devices/${device.deviceId}"
        return try {
            requireUserId()
            val cleanMessage = message.trim()
                .ifBlank { if (locked) "Screen paused by FamilyGuard Admin." else "" }
                .take(200)
            db.collection("devices").document(device.deviceId).update(
                mapOf(
                    "screenLocked" to locked,
                    "screenLockMessage" to cleanMessage,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (device.ownerUid != auth.currentUser?.uid) {
                sendNotification(
                    recipientUid = device.ownerUid,
                    title = if (locked) "Screen Paused by Admin" else "Screen Resumed",
                    body = if (locked) cleanMessage else "Your device screen pause has been lifted.",
                    category = "admin"
                )
            }
            logAuditEvent(
                action = if (locked) "SCREEN_PAUSED" else "SCREEN_RESUMED",
                targetType = "device",
                targetId = device.deviceId,
                summary = if (locked) "Paused screen on ${device.deviceName}: $cleanMessage" else "Resumed screen on ${device.deviceName}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun renameDevice(deviceId: String, newName: String): Result<Unit> {
        val path = "devices/$deviceId"
        return try {
            requireUserId()
            val clean = newName.trim().take(80)
            require(clean.isNotEmpty()) { "Device name cannot be empty" }
            db.collection("devices").document(deviceId).update(
                mapOf(
                    "deviceName" to clean,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent("DEVICE_RENAMED", "device", deviceId, "Renamed device to $clean")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeDevicePairing(deviceId: String): Result<Unit> {
        val path = "devices/$deviceId"
        return try {
            requireUserId()
            db.collection("devices").document(deviceId).update(
                mapOf(
                    "pairingStatus" to "revoked",
                    "assignedAdminUids" to emptyList<String>(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent("PAIRING_REVOKED", "device", deviceId, "Revoked device pairing and cleared assigned admins")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markDeviceOffline(deviceId: String): Result<Unit> {
        val path = "devices/$deviceId"
        return try {
            val uid = auth.currentUser?.uid ?: return Result.success(Unit)
            val snap = db.collection("devices").document(deviceId).get().await()
            if (snap.exists() && snap.getString("ownerUid") == uid) {
                db.collection("devices").document(deviceId).update(
                    mapOf(
                        "online" to false,
                        "syncHealth" to "offline",
                        "lastActiveAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- USAGE SNAPSHOTS & POLICIES ---

    fun observeUsageSnapshots(
        deviceId: String,
        uid: String,
        isBootstrappedSuper: Boolean,
        role: AccountRole
    ): Flow<List<UsageSnapshot>> = flow {
        require(uid.isNotBlank() && deviceId.isNotBlank())
        val path = "devices/$deviceId/usageSnapshots"
        val col = db.collection("devices").document(deviceId).collection("usageSnapshots")
        val query = when {
            isBootstrappedSuper || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN -> col
            else -> col.whereEqualTo("ownerUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(UsageSnapshot::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.dayKey }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun uploadUsageSnapshot(
        deviceId: String,
        dayKey: String,
        assignedAdminUids: List<String>,
        totalMinutes: Int,
        entries: List<AppUsageEntry>
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "devices/$deviceId/usageSnapshots/$dayKey"
        return try {
            val docRef = db.collection("devices").document(deviceId)
                .collection("usageSnapshots").document(dayKey)
            val encoded = entries.take(120).map { it.encode() }
            val clamped = totalMinutes.coerceIn(0, 1440)
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "assignedAdminUids" to assignedAdminUids.take(10),
                        "totalMinutes" to clamped,
                        "appEntries" to encoded,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "dayKey" to dayKey,
                        "deviceId" to deviceId,
                        "ownerUid" to uid,
                        "assignedAdminUids" to assignedAdminUids.take(10),
                        "totalMinutes" to clamped,
                        "appEntries" to encoded,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observePolicies(
        deviceId: String,
        uid: String,
        isBootstrappedSuper: Boolean,
        role: AccountRole
    ): Flow<List<DevicePolicy>> = flow {
        require(uid.isNotBlank() && deviceId.isNotBlank())
        val path = "devices/$deviceId/policies"
        val col = db.collection("devices").document(deviceId).collection("policies")
        val query = when {
            isBootstrappedSuper || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN -> col
            else -> col.whereEqualTo("ownerUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(DevicePolicy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.appName.lowercase() }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertDevicePolicy(
        device: ManagedDevice,
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        allowedStartHour: Int,
        allowedEndHour: Int,
        warningThresholdPercent: Int,
        enabled: Boolean
    ): Result<Unit> {
        val policyId = packageName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(100)
        val path = "devices/${device.deviceId}/policies/$policyId"
        return try {
            requireUserId()
            val docRef = db.collection("devices").document(device.deviceId)
                .collection("policies").document(policyId)
            val snap = docRef.get().await()
            val limitClamped = dailyLimitMinutes.coerceIn(0, 1440)
            val startClamped = allowedStartHour.coerceIn(0, 23)
            val endClamped = allowedEndHour.coerceIn(0, 24)
            val warnClamped = warningThresholdPercent.coerceIn(50, 100)
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "appName" to appName.trim().ifBlank { packageName }.take(80),
                        "dailyLimitMinutes" to limitClamped,
                        "allowedStartHour" to startClamped,
                        "allowedEndHour" to endClamped,
                        "warningThresholdPercent" to warnClamped,
                        "enabled" to enabled,
                        "assignedAdminUids" to device.assignedAdminUids.take(10),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "deviceId" to device.deviceId,
                        "ownerUid" to device.ownerUid,
                        "assignedAdminUids" to device.assignedAdminUids.take(10),
                        "packageName" to packageName.take(160),
                        "appName" to appName.trim().ifBlank { packageName }.take(80),
                        "dailyLimitMinutes" to limitClamped,
                        "allowedStartHour" to startClamped,
                        "allowedEndHour" to endClamped,
                        "warningThresholdPercent" to warnClamped,
                        "enabled" to enabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val auditDesc = if (limitClamped == 0) {
                "Blocked $appName (0 min/day)"
            } else {
                "Set $limitClamped min/day limit for $appName"
            }
            logAuditEvent("POLICY_SAVED", "policy", policyId, auditDesc)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteDevicePolicy(deviceId: String, policyId: String): Result<Unit> {
        val path = "devices/$deviceId/policies/$policyId"
        return try {
            requireUserId()
            db.collection("devices").document(deviceId).collection("policies").document(policyId).delete().await()
            logAuditEvent("POLICY_DELETED", "policy", policyId, "Removed app time limit policy")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- NOTIFICATIONS, AUDIT LOGS & GLOBAL SETTINGS ---

    fun observeNotifications(uid: String, isBootstrappedSuper: Boolean): Flow<List<AppNotification>> = flow {
        require(uid.isNotBlank())
        val path = "notifications"
        val query = if (isBootstrappedSuper) {
            db.collection("notifications")
        } else {
            db.collection("notifications").whereEqualTo("recipientUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(AppNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun sendNotification(
        recipientUid: String,
        title: String,
        body: String,
        category: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val notifId = "ntf_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "notifications/$notifId"
        return try {
            val validCat = category.takeIf { it in listOf("pairing", "connectivity", "time_limit", "session", "admin", "system") } ?: "system"
            db.collection("notifications").document(notifId).set(
                mapOf(
                    "recipientUid" to recipientUid,
                    "senderUid" to uid,
                    "title" to title.trim().ifBlank { "FamilyGuard Alert" }.take(100),
                    "body" to body.trim().ifBlank { "Update available" }.take(400),
                    "category" to validCat,
                    "read" to false,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markNotificationRead(notificationId: String): Result<Unit> {
        val path = "notifications/$notificationId"
        return try {
            requireUserId()
            db.collection("notifications").document(notificationId).update("read", true).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeAuditLogs(uid: String, isBootstrappedSuper: Boolean): Flow<List<AuditLog>> = flow {
        require(uid.isNotBlank())
        val path = "auditLogs"
        val query = if (isBootstrappedSuper) {
            db.collection("auditLogs")
        } else {
            db.collection("auditLogs").whereEqualTo("actorUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    val sevenDaysAgoMs = System.currentTimeMillis() - com.example.system.StorageRetentionManager.LOG_RETENTION_MILLIS
                    snap.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { log ->
                            val tsMs = log.createdAt?.toDate()?.time
                            tsMs == null || tsMs >= sevenDaysAgoMs
                        }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun logAuditEvent(action: String, targetType: String, targetId: String, summary: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val logId = "aud_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "auditLogs/$logId"
        return try {
            db.collection("auditLogs").document(logId).set(
                mapOf(
                    "actorUid" to uid,
                    "actorEmail" to currentEmail().take(160),
                    "action" to action.take(64),
                    "targetType" to targetType.take(64),
                    "targetId" to targetId.take(128),
                    "summary" to summary.take(300),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeGlobalSettings(uid: String): Flow<GlobalSettings> = flow {
        require(uid.isNotBlank())
        val path = "appSettings/global"
        emitAll(
            db.collection("appSettings").document("global")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(GlobalSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: GlobalSettings()
                    } else {
                        GlobalSettings()
                    }
                }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    suspend fun updateGlobalSettings(
        pairingTtlMinutes: Int,
        defaultQualityMode: String,
        stunServerUrl: String,
        turnServerUrl: String,
        requireExplicitApproval: Boolean,
        autoConnectAllDevices: Boolean = true,
        autoConnectAdminUids: List<String>? = null,
        screenControlEnabled: Boolean? = null,
        cameraAccessEnabled: Boolean? = null,
        micAccessEnabled: Boolean? = null,
        autoLogoutMinutes: Int? = null
    ): Result<Unit> {
        val path = "appSettings/global"
        return try {
            val actorUid = requireUserId()
            val existing = db.collection("appSettings").document("global").get().await()
            val preservedAdmins = autoConnectAdminUids ?: (
                ((existing.get("autoConnectAdminUids") as? List<*>)?.filterIsInstance<String>().orEmpty() + actorUid)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(10)
                )
            val resolvedScreen = screenControlEnabled ?: (existing.getBoolean("screenControlEnabled") ?: true)
            val resolvedCamera = cameraAccessEnabled ?: (existing.getBoolean("cameraAccessEnabled") ?: true)
            val resolvedMic = micAccessEnabled ?: (existing.getBoolean("micAccessEnabled") ?: true)
            val resolvedAutoLogout = (autoLogoutMinutes ?: (existing.getLong("autoLogoutMinutes")?.toInt() ?: 30)).coerceIn(0, 120)

            db.collection("appSettings").document("global").set(
                mapOf(
                    "pairingTtlMinutes" to pairingTtlMinutes.coerceIn(2, 60),
                    "defaultQualityMode" to if (defaultQualityMode == "low_5fps") "low_5fps" else "adaptive_60fps",
                    "stunServerUrl" to stunServerUrl.trim().ifBlank { "stun:stun.l.google.com:19302" }.take(200),
                    "turnServerUrl" to turnServerUrl.trim().take(200),
                    "requireExplicitApproval" to requireExplicitApproval,
                    "autoConnectAllDevices" to autoConnectAllDevices,
                    "autoConnectAdminUids" to preservedAdmins,
                    "screenControlEnabled" to resolvedScreen,
                    "cameraAccessEnabled" to resolvedCamera,
                    "micAccessEnabled" to resolvedMic,
                    "autoLogoutMinutes" to resolvedAutoLogout,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (autoConnectAllDevices && preservedAdmins.isNotEmpty()) {
                propagateAutoAdminsToAllDevicesAndUsers(preservedAdmins)
            }
            logAuditEvent("GLOBAL_SETTINGS_UPDATED", "appSettings", "global", "Updated global FamilyGuard configuration (autoConnect=$autoConnectAllDevices)")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
