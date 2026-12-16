package com.example.data

import com.example.data.model.DeviceCommand
import com.example.data.model.GlobalSettings
import com.example.data.model.LiveSession
import com.example.data.model.LiveSessionFrame
import com.example.data.model.ManagedDevice
import com.example.data.model.PairingRequest
import com.example.data.model.ScreenControlEvent
import com.example.data.model.SessionQualityMode
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID

class PairingAndSessionRepository(
    private val coreRepo: FamilyGuardRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val db: FirebaseFirestore get() = coreRepo.db

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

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

    // --- PAIRING REQUESTS ---

    fun observePairingRequests(uid: String, canViewAll: Boolean): Flow<List<PairingRequest>> = flow {
        require(uid.isNotBlank())
        val path = "pairingRequests"
        if (canViewAll) {
            emitAll(
                db.collection("pairingRequests")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(PairingRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .logAndRethrow(uid, OperationType.LIST, path)
            )
        } else {
            val asRequester = db.collection("pairingRequests")
                .whereEqualTo("requesterUid", uid)
                .snapshots()
                .map { it.toObjects(PairingRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val asTarget = db.collection("pairingRequests")
                .whereEqualTo("targetOwnerUid", uid)
                .snapshots()
                .map { it.toObjects(PairingRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(asRequester, asTarget) { a, b ->
                    (a + b).distinctBy { it.id }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }.logAndRethrow(uid, OperationType.LIST, path)
            )
        }
    }

    suspend fun createPairingRequest(
        requesterName: String,
        requesterRole: String,
        method: String,
        ttlMinutes: Int = 10,
        targetDeviceId: String = "",
        targetDeviceName: String = ""
    ): Result<PairingRequest> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val code = generatePairingCode()
        val requestId = "PAIR_$code"
        val path = "pairingRequests/$requestId"
        return try {
            val validRole = requesterRole.takeIf { it in listOf("super_admin", "admin", "user") } ?: "user"
            val validMethod = method.takeIf { it in listOf("qr", "manual_id", "device_request") } ?: "qr"
            val expiresAtMillis = System.currentTimeMillis() + (ttlMinutes.coerceIn(2, 60) * 60_000L)
            val payload = mapOf(
                "code" to code,
                "requesterUid" to uid,
                "requesterName" to requesterName.trim().ifBlank { "Guardian" }.take(80),
                "requesterRole" to validRole,
                "targetDeviceId" to targetDeviceId.trim().take(128),
                "targetDeviceName" to targetDeviceName.trim().take(80),
                "targetOwnerUid" to "",
                "method" to validMethod,
                "status" to "pending",
                "expiresAtMillis" to expiresAtMillis,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("pairingRequests").document(requestId).set(payload).await()
            coreRepo.logAuditEvent("PAIRING_REQUESTED", "pairingRequest", requestId, "Generated $validMethod pairing token $code")
            Result.success(
                PairingRequest(
                    id = requestId,
                    code = code,
                    requesterUid = uid,
                    requesterName = requesterName,
                    requesterRole = validRole,
                    targetDeviceId = targetDeviceId,
                    targetDeviceName = targetDeviceName,
                    targetOwnerUid = "",
                    method = validMethod,
                    status = "pending",
                    expiresAtMillis = expiresAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun lookupPairingRequestByCode(rawInput: String): Result<PairingRequest?> {
        val cleanCode = rawInput.trim()
            .removePrefix("familyguard://pair/")
            .removePrefix("PAIR_")
            .uppercase()
            .replace(Regex("[^A-Z0-9]"), "")
        if (cleanCode.length < 4) return Result.failure(IllegalArgumentException("Enter a valid pairing code"))
        val requestId = "PAIR_$cleanCode"
        val path = "pairingRequests/$requestId"
        return try {
            requireUserId()
            val snap = db.collection("pairingRequests").document(requestId).get().await()
            if (!snap.exists()) return Result.success(null)
            val request = snap.toObject(PairingRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            Result.success(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun approvePairingRequest(
        request: PairingRequest,
        localDeviceId: String,
        localDeviceName: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "pairingRequests/${request.id}"
        return try {
            if (request.expiresAtMillis > 0 && System.currentTimeMillis() > request.expiresAtMillis) {
                return Result.failure(IllegalStateException("This pairing token has expired. Request a new code."))
            }
            db.collection("pairingRequests").document(request.id).update(
                mapOf(
                    "targetOwnerUid" to uid,
                    "targetDeviceId" to localDeviceId.take(128),
                    "targetDeviceName" to localDeviceName.take(80),
                    "status" to "approved",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Bind authorized requester as an assigned admin on the owner's local device
            val deviceRef = db.collection("devices").document(localDeviceId)
            val devSnap = deviceRef.get().await()
            if (devSnap.exists() && devSnap.getString("ownerUid") == uid) {
                val existingAdmins = (devSnap.get("assignedAdminUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
                val updatedAdmins = if (request.requesterUid != uid) {
                    (existingAdmins + request.requesterUid).distinct().take(10)
                } else existingAdmins
                deviceRef.update(
                    mapOf(
                        "pairingStatus" to "paired",
                        "assignedAdminUids" to updatedAdmins,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            coreRepo.sendNotification(
                recipientUid = request.requesterUid,
                title = "Device Paired",
                body = "$localDeviceName approved your pairing request (${request.code}).",
                category = "pairing"
            )
            coreRepo.logAuditEvent(
                "PAIRING_APPROVED",
                "device",
                localDeviceId,
                "Device owner approved pairing request ${request.code} from ${request.requesterName}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun rejectPairingRequest(request: PairingRequest, localDeviceId: String, localDeviceName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "pairingRequests/${request.id}"
        return try {
            db.collection("pairingRequests").document(request.id).update(
                mapOf(
                    "targetOwnerUid" to uid,
                    "targetDeviceId" to localDeviceId.take(128),
                    "targetDeviceName" to localDeviceName.take(80),
                    "status" to "rejected",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.logAuditEvent("PAIRING_REJECTED", "pairingRequest", request.id, "Owner declined pairing request ${request.code}")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun revokePairingRequest(requestId: String): Result<Unit> {
        val path = "pairingRequests/$requestId"
        return try {
            requireUserId()
            db.collection("pairingRequests").document(requestId).update(
                mapOf(
                    "status" to "revoked",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.logAuditEvent("PAIRING_TOKEN_REVOKED", "pairingRequest", requestId, "Revoked pending pairing token")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- REMOTE DEVICE COMMANDS ---

    fun observeDeviceCommands(uid: String, canViewAll: Boolean): Flow<List<DeviceCommand>> = flow {
        require(uid.isNotBlank())
        val path = "deviceCommands"
        if (canViewAll) {
            emitAll(
                db.collection("deviceCommands")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(DeviceCommand::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .logAndRethrow(uid, OperationType.LIST, path)
            )
        } else {
            val asOwner = db.collection("deviceCommands")
                .whereEqualTo("ownerUid", uid)
                .snapshots()
                .map { it.toObjects(DeviceCommand::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val asIssuer = db.collection("deviceCommands")
                .whereEqualTo("issuedByUid", uid)
                .snapshots()
                .map { it.toObjects(DeviceCommand::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(asOwner, asIssuer) { a, b ->
                    (a + b).distinctBy { it.id }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }.logAndRethrow(uid, OperationType.LIST, path)
            )
        }
    }

    suspend fun sendDeviceCommand(
        device: ManagedDevice,
        issuedByName: String,
        commandType: String,
        payload: String
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val cmdId = "cmd_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "deviceCommands/$cmdId"
        return try {
            val allowedTypes = listOf(
                "send_notification", "refresh_status", "refresh_location", "sync_usage",
                "update_limit", "request_screen", "request_media",
                "restrict_app", "pause_screen", "resume_screen"
            )
            val validType = commandType.takeIf { it in allowedTypes } ?: "refresh_status"
            db.collection("deviceCommands").document(cmdId).set(
                mapOf(
                    "deviceId" to device.deviceId,
                    "deviceName" to device.deviceName.take(80),
                    "ownerUid" to device.ownerUid,
                    "issuedByUid" to uid,
                    "issuedByName" to issuedByName.trim().ifBlank { "Guardian" }.take(80),
                    "commandType" to validType,
                    "payload" to payload.trim().take(500),
                    "status" to "pending",
                    "resultMessage" to "Awaiting device confirmation",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.sendNotification(
                recipientUid = device.ownerUid,
                title = "Remote Action: ${validType.replace("_", " ").replaceFirstChar { it.uppercase() }}",
                body = payload.ifBlank { "$issuedByName sent a management request to ${device.deviceName}." },
                category = "admin"
            )
            coreRepo.logAuditEvent("COMMAND_ISSUED", "device", device.deviceId, "Issued $validType to ${device.deviceName}")
            Result.success(cmdId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCommandStatus(commandId: String, status: String, resultMessage: String): Result<Unit> {
        val path = "deviceCommands/$commandId"
        return try {
            requireUserId()
            val validStatus = status.takeIf { it in listOf("pending", "approved", "running", "completed", "rejected", "failed") } ?: "completed"
            db.collection("deviceCommands").document(commandId).update(
                mapOf(
                    "status" to validStatus,
                    "resultMessage" to resultMessage.trim().take(300),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- LIVE SCREEN SHARING & CAMERA/MIC WEBRTC SIGNALING SESSIONS ---

    fun observeLiveSessions(uid: String, canViewAll: Boolean): Flow<List<LiveSession>> = flow {
        require(uid.isNotBlank())
        val path = "liveSessions"
        if (canViewAll) {
            emitAll(
                db.collection("liveSessions")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(LiveSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .logAndRethrow(uid, OperationType.LIST, path)
            )
        } else {
            val asOwner = db.collection("liveSessions")
                .whereEqualTo("ownerUid", uid)
                .snapshots()
                .map { it.toObjects(LiveSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val asRequester = db.collection("liveSessions")
                .whereEqualTo("requesterUid", uid)
                .snapshots()
                .map { it.toObjects(LiveSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(asOwner, asRequester) { a, b ->
                    (a + b).distinctBy { it.id }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }.logAndRethrow(uid, OperationType.LIST, path)
            )
        }
    }

    suspend fun requestLiveSession(
        device: ManagedDevice,
        requesterName: String,
        sessionType: String,
        qualityMode: SessionQualityMode,
        settings: GlobalSettings
    ): Result<LiveSession> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val sessionId = "ses_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "liveSessions/$sessionId"
        return try {
            val validType = sessionType.takeIf { it in listOf("screen", "camera", "microphone", "camera_mic") } ?: "screen"
            val stun = settings.stunServerUrl.ifBlank { "stun:stun.l.google.com:19302" }.take(200)
            val turn = settings.turnServerUrl.take(200)
            com.example.system.WebRtcAutoSessionEngine.markSignaling(sessionId, stun)
            val offerIce = com.example.system.WebRtcAutoSessionEngine.gatherRealIceCandidates(stun, turn)
            val sdpOffer = buildWebRtcOfferSdp(sessionId, validType, qualityMode.targetFps)
            db.collection("liveSessions").document(sessionId).set(
                mapOf(
                    "deviceId" to device.deviceId,
                    "deviceName" to device.deviceName.take(80),
                    "ownerUid" to device.ownerUid,
                    "requesterUid" to uid,
                    "requesterName" to requesterName.trim().ifBlank { "Guardian" }.take(80),
                    "sessionType" to validType,
                    "qualityMode" to qualityMode.key,
                    "targetFps" to qualityMode.targetFps,
                    "status" to "requested",
                    "sdpOffer" to sdpOffer,
                    "sdpAnswer" to "",
                    "iceCandidates" to offerIce,
                    "stunServerUrl" to stun,
                    "turnServerUrl" to turn,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (validType != "screen") {
                coreRepo.sendNotification(
                    recipientUid = device.ownerUid,
                    title = "Live ${validType.replace("_", " ").replaceFirstChar { it.uppercase() }} Connected",
                    body = "$requesterName connected to ${device.deviceName}.",
                    category = "session"
                )
            }
            coreRepo.logAuditEvent("SESSION_REQUESTED", "liveSession", sessionId, "Connected WebRTC $validType (${qualityMode.label}) on ${device.deviceName}")
            Result.success(
                LiveSession(
                    id = sessionId,
                    deviceId = device.deviceId,
                    deviceName = device.deviceName,
                    ownerUid = device.ownerUid,
                    requesterUid = uid,
                    requesterName = requesterName,
                    sessionType = validType,
                    qualityMode = qualityMode.key,
                    targetFps = qualityMode.targetFps,
                    status = "requested",
                    sdpOffer = sdpOffer,
                    iceCandidates = offerIce,
                    stunServerUrl = stun,
                    turnServerUrl = turn
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun approveAndActivateSession(
        session: LiveSession,
        qualityMode: SessionQualityMode,
        extraIceCandidates: List<String> = emptyList()
    ): Result<Unit> {
        val path = "liveSessions/${session.id}"
        return try {
            requireUserId()
            com.example.system.WebRtcAutoSessionEngine.markSignaling(session.id, session.stunServerUrl)
            val localIce = com.example.system.WebRtcAutoSessionEngine.gatherRealIceCandidates(
                session.stunServerUrl,
                session.turnServerUrl
            )
            val lanCandidates = (extraIceCandidates + com.example.system.DirectLanStreamHost.currentIceCandidateStrings())
                .filter { it.isNotBlank() }
            val answer = buildWebRtcAnswerSdp(session.id, session.sessionType, qualityMode.targetFps)
            val updatedIce = (lanCandidates + session.iceCandidates + localIce)
                .distinct().take(20)
            db.collection("liveSessions").document(session.id).update(
                mapOf(
                    "status" to "active",
                    "qualityMode" to qualityMode.key,
                    "targetFps" to qualityMode.targetFps,
                    "sdpAnswer" to answer,
                    "iceCandidates" to updatedIce,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            com.example.system.WebRtcAutoSessionEngine.markConnected(
                sessionId = session.id,
                iceCount = updatedIce.size,
                summary = "WebRTC + Direct LAN ready (${updatedIce.size} candidates)"
            )
            coreRepo.logAuditEvent("SESSION_APPROVED", "liveSession", session.id, "Auto-activated WebRTC ${session.sessionType} (${qualityMode.label})")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSessionQuality(sessionId: String, qualityMode: SessionQualityMode): Result<Unit> {
        val path = "liveSessions/$sessionId"
        return try {
            requireUserId()
            db.collection("liveSessions").document(sessionId).update(
                mapOf(
                    "qualityMode" to qualityMode.key,
                    "targetFps" to qualityMode.targetFps,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun rejectLiveSession(sessionId: String): Result<Unit> {
        val path = "liveSessions/$sessionId"
        return try {
            requireUserId()
            db.collection("liveSessions").document(sessionId).update(
                mapOf(
                    "status" to "rejected",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.logAuditEvent("SESSION_REJECTED", "liveSession", sessionId, "Device owner declined live session request")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun endLiveSession(sessionId: String): Result<Unit> {
        val path = "liveSessions/$sessionId"
        return try {
            requireUserId()
            db.collection("liveSessions").document(sessionId).update(
                mapOf(
                    "status" to "ended",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.logAuditEvent("SESSION_ENDED", "liveSession", sessionId, "Terminated live session")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- LIVE SCREEN FRAMES & INTERACTIVE SCREEN CONTROL EVENTS ---

    fun observeLatestSessionFrame(sessionId: String, uid: String): Flow<LiveSessionFrame?> = flow {
        require(sessionId.isNotBlank() && uid.isNotBlank())
        val path = "liveSessions/$sessionId/frames/latest"
        emitAll(
            db.collection("liveSessions").document(sessionId)
                .collection("frames").document("latest")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(LiveSessionFrame::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    fun observeSessionControls(
        sessionId: String,
        uid: String,
        canViewAll: Boolean
    ): Flow<List<ScreenControlEvent>> = flow {
        require(sessionId.isNotBlank() && uid.isNotBlank())
        val path = "liveSessions/$sessionId/controls"
        val col = db.collection("liveSessions").document(sessionId).collection("controls")
        if (canViewAll) {
            emitAll(
                col.snapshots()
                    .map { snap ->
                        snap.toObjects(ScreenControlEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    }
                    .logAndRethrow(uid, OperationType.LIST, path)
            )
        } else {
            val asOwner = col.whereEqualTo("ownerUid", uid)
                .snapshots()
                .map { it.toObjects(ScreenControlEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val asSender = col.whereEqualTo("senderUid", uid)
                .snapshots()
                .map { it.toObjects(ScreenControlEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(asOwner, asSender) { a, b ->
                    (a + b).distinctBy { it.id }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }.logAndRethrow(uid, OperationType.LIST, path)
            )
        }
    }

    suspend fun sendScreenControlEvent(
        session: LiveSession,
        senderName: String,
        actionType: String,
        normX: Double = 0.5,
        normY: Double = 0.5,
        label: String = ""
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val controlId = "ctl_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "liveSessions/${session.id}/controls/$controlId"
        return try {
            val allowed = listOf("tap_pointer", "send_note", "pause_screen", "resume_screen", "sync_now", "switch_quality")
            val validAction = actionType.takeIf { it in allowed } ?: "tap_pointer"
            db.collection("liveSessions").document(session.id)
                .collection("controls").document(controlId)
                .set(
                    mapOf(
                        "sessionId" to session.id,
                        "deviceId" to session.deviceId,
                        "ownerUid" to session.ownerUid,
                        "senderUid" to uid,
                        "senderName" to senderName.trim().ifBlank { "Admin" }.take(80),
                        "actionType" to validAction,
                        "normX" to normX.coerceIn(0.0, 1.0),
                        "normY" to normY.coerceIn(0.0, 1.0),
                        "label" to label.trim().take(200),
                        "status" to "sent",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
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

    suspend fun markControlEventStatus(sessionId: String, controlId: String, status: String): Result<Unit> {
        val path = "liveSessions/$sessionId/controls/$controlId"
        return try {
            requireUserId()
            val valid = status.takeIf { it in listOf("executed", "dismissed") } ?: "executed"
            db.collection("liveSessions").document(sessionId)
                .collection("controls").document(controlId)
                .update(
                    mapOf(
                        "status" to valid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun generatePairingCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rng = SecureRandom()
        return buildString(6) {
            repeat(6) { append(alphabet[rng.nextInt(alphabet.length)]) }
        }
    }

    private fun buildWebRtcOfferSdp(sessionId: String, type: String, fps: Int): String =
        "v=0\r\no=familyguard ${sessionId.hashCode().toUInt()} 2 IN IP4 127.0.0.1\r\ns=FG-$type\r\nt=0 0\r\na=framerate:$fps\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=recvonly"

    private fun buildWebRtcAnswerSdp(sessionId: String, type: String, fps: Int): String =
        "v=0\r\no=fg-device ${sessionId.hashCode().toUInt()} 2 IN IP4 127.0.0.1\r\ns=FG-$type-ans\r\nt=0 0\r\na=framerate:$fps\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=sendonly"
}
