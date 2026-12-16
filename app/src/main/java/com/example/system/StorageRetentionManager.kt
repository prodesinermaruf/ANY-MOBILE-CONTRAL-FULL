package com.example.system

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

private const val RETENTION_TAG = "FGStorageRetention"

data class StorageRetentionStatus(
    val usedBytes: Long = 0L,
    val maxBytes: Long = StorageRetentionManager.MAX_APP_STORAGE_BYTES,
    val retentionDays: Int = StorageRetentionManager.LOG_RETENTION_DAYS,
    val lastCleanupMillis: Long = 0L,
    val lastPurgedCloudLogs: Int = 0
)

/**
 * Enforces strict storage stability:
 * 1. Caps Firestore offline persistent cache to 12 MB so total app data + cache stays <= 20 MB.
 * 2. Automatically prunes local cache, WebView cache, Coil cache, and temp/log files older than
 *    7 days and trims oldest non-essential files whenever total app storage approaches 20 MB.
 * 3. Automatically deletes Firestore auditLogs and notifications older than 7 days.
 */
object StorageRetentionManager {

    const val MAX_APP_STORAGE_BYTES: Long = 20L * 1024L * 1024L // 20 MB strict ceiling
    private const val TARGET_TRIM_BYTES: Long = 16L * 1024L * 1024L // Trim down to 16 MB for stable headroom
    private const val FIRESTORE_CACHE_CAP_BYTES: Long = 12L * 1024L * 1024L // 12 MB Firestore local cache cap
    const val LOG_RETENTION_DAYS: Int = 7
    const val LOG_RETENTION_MILLIS: Long = LOG_RETENTION_DAYS * 24L * 60L * 60L * 1000L

    private val firestoreConfigured = AtomicBoolean(false)
    @Volatile private var lastCloudPurgeMillis: Long = 0L

    private val _status = MutableStateFlow(StorageRetentionStatus())
    val status: StateFlow<StorageRetentionStatus> = _status.asStateFlow()

    /**
     * Call as early as possible (MainActivity.onCreate) before first Firestore read so
     * Firestore's SQLite offline cache never grows unbounded beyond 12 MB.
     */
    fun configureBoundedFirestoreCache(context: Context) {
        if (!firestoreConfigured.compareAndSet(false, true)) return
        runCatching {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val settings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(
                    PersistentCacheSettings.newBuilder()
                        .setSizeBytes(FIRESTORE_CACHE_CAP_BYTES)
                        .build()
                )
                .build()
            db.firestoreSettings = settings
        }.onFailure { err ->
            Log.d(RETENTION_TAG, "Firestore settings already initialized: ${err.message}")
        }
    }

    /**
     * Runs both local <= 20 MB storage stabilization and 7-day automatic log cleanup.
     */
    suspend fun runMaintenance(
        context: Context,
        isSuperAdmin: Boolean = false,
        forceCloudPurge: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        val cutoffMillis = now - LOG_RETENTION_MILLIS

        // 1. Prune local cache / temp / WebView / Coil files older than 7 days & cap total storage <= 20 MB
        val finalUsedBytes = enforceLocalStorageLimit(appCtx, cutoffMillis)

        // 2. Purge Firestore logs & notifications older than 7 days (throttled to at most once every 30 min unless forced)
        var purgedCloud = _status.value.lastPurgedCloudLogs
        if (forceCloudPurge || now - lastCloudPurgeMillis >= 30L * 60L * 1000L) {
            purgedCloud = purgeExpiredCloudLogs(appCtx, cutoffMillis, isSuperAdmin)
            lastCloudPurgeMillis = now
        }

        _status.value = StorageRetentionStatus(
            usedBytes = finalUsedBytes,
            maxBytes = MAX_APP_STORAGE_BYTES,
            retentionDays = LOG_RETENTION_DAYS,
            lastCleanupMillis = now,
            lastPurgedCloudLogs = purgedCloud
        )
    }

    private fun enforceLocalStorageLimit(context: Context, cutoffMillis: Long): Long {
        val trimmableRoots = listOfNotNull(
            context.cacheDir,
            context.externalCacheDir,
            context.codeCacheDir,
            File(context.applicationInfo.dataDir, "app_webview/Default/Cache"),
            File(context.applicationInfo.dataDir, "app_webview/Cache")
        ).filter { it.exists() }

        // Step A: Delete any cache / temp / log files older than 7 days immediately
        trimmableRoots.forEach { root ->
            deleteFilesOlderThan(root, cutoffMillis)
        }
        // Also delete any .log or .tmp files in filesDir older than 7 days (never touch datastore!)
        context.filesDir?.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".log") || file.name.endsWith(".tmp")) &&
                file.lastModified() in 1 until cutoffMillis
            ) {
                runCatching { file.delete() }
            }
        }

        // Step B: Measure total app internal data + cache footprint
        val dataRoot = File(context.applicationInfo.dataDir)
        var totalBytes = computeDirectoryBytes(dataRoot) +
            (context.externalCacheDir?.let { computeDirectoryBytes(it) } ?: 0L)

        if (totalBytes <= MAX_APP_STORAGE_BYTES) {
            return totalBytes
        }

        // Step C: Exceeded 20 MB — delete oldest trimmable cache files until <= 16 MB
        val candidates = mutableListOf<File>()
        trimmableRoots.forEach { root -> collectDeletableFiles(root, candidates) }
        candidates.sortBy { it.lastModified() }

        for (file in candidates) {
            if (totalBytes <= TARGET_TRIM_BYTES) break
            val size = file.length().coerceAtLeast(0L)
            if (runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes = (totalBytes - size).coerceAtLeast(0L)
            }
        }

        // Step D: If still above 20 MB, clear Firestore offline cache snapshot safely
        if (totalBytes > MAX_APP_STORAGE_BYTES) {
            runCatching {
                val dbId = context.getString(R.string.firestore_database_id)
                FirebaseFirestore.getInstance(dbId).clearPersistence()
            }
            totalBytes = computeDirectoryBytes(dataRoot)
        }

        Log.d(RETENTION_TAG, "Storage maintenance complete: ${totalBytes / 1024} KB / ${MAX_APP_STORAGE_BYTES / 1024} KB")
        return totalBytes
    }

    private suspend fun purgeExpiredCloudLogs(
        context: Context,
        cutoffMillis: Long,
        isSuperAdmin: Boolean
    ): Int {
        val uid = Firebase.auth.currentUser?.uid ?: return 0
        val db = runCatching {
            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
        }.getOrNull() ?: return 0
        val cutoffTs = Timestamp(Date(cutoffMillis))
        var deletedCount = 0

        // 1. Auto-delete auditLogs older than 7 days
        runCatching {
            val expiredDocs = if (isSuperAdmin) {
                db.collection("auditLogs")
                    .whereLessThan("createdAt", cutoffTs)
                    .limit(200)
                    .get()
                    .await()
                    .documents
            } else {
                db.collection("auditLogs")
                    .whereEqualTo("actorUid", uid)
                    .limit(150)
                    .get()
                    .await()
                    .documents
                    .filter { doc ->
                        val ts = doc.getTimestamp("createdAt")
                        ts != null && ts < cutoffTs
                    }
            }
            for (doc in expiredDocs) {
                runCatching {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }
        }

        // 2. Auto-delete notifications older than 7 days
        runCatching {
            val expiredDocs = if (isSuperAdmin) {
                db.collection("notifications")
                    .whereLessThan("createdAt", cutoffTs)
                    .limit(200)
                    .get()
                    .await()
                    .documents
            } else {
                db.collection("notifications")
                    .whereEqualTo("recipientUid", uid)
                    .limit(150)
                    .get()
                    .await()
                    .documents
                    .filter { doc ->
                        val ts = doc.getTimestamp("createdAt")
                        ts != null && ts < cutoffTs
                    }
            }
            for (doc in expiredDocs) {
                runCatching {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }
        }

        return deletedCount
    }

    private fun deleteFilesOlderThan(dir: File, cutoffMillis: Long) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                deleteFilesOlderThan(child, cutoffMillis)
                if (child.listFiles().isNullOrEmpty()) {
                    runCatching { child.delete() }
                }
            } else if (child.lastModified() in 1 until cutoffMillis) {
                runCatching { child.delete() }
            }
        }
    }

    private fun collectDeletableFiles(dir: File, out: MutableList<File>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                collectDeletableFiles(child, out)
            } else if (child.isFile) {
                out.add(child)
            }
        }
    }

    private fun computeDirectoryBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length().coerceAtLeast(0L)
        var sum = 0L
        val children = dir.listFiles() ?: return 0L
        for (child in children) {
            sum += computeDirectoryBytes(child)
        }
        return sum
    }
}
