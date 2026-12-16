package com.example.system

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.example.data.model.AppUsageEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class InstalledLauncherApp(
    val packageName: String,
    val appName: String
)

data class UsageReport(
    val permissionGranted: Boolean,
    val dayKey: String,
    val dailyTotalMinutes: Int,
    val weeklyTotalMinutes: Int,
    val dailyEntries: List<AppUsageEntry>,
    val weeklyEntries: List<AppUsageEntry>,
    val installedApps: List<InstalledLauncherApp>
)

class UsageStatsHelper(private val context: Context) {

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun listInstalledLauncherApps(): List<InstalledLauncherApp> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        return activities
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                InstalledLauncherApp(pkg, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.appName.lowercase() }
    }

    fun collectUsageReport(): UsageReport {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val installed = listInstalledLauncherApps()
        val labelByPkg = installed.associate { it.packageName to it.appName }
        val granted = hasUsageStatsPermission()
        if (!granted) {
            return UsageReport(
                permissionGranted = false,
                dayKey = dayKey,
                dailyTotalMinutes = 0,
                weeklyTotalMinutes = 0,
                dailyEntries = emptyList(),
                weeklyEntries = emptyList(),
                installedApps = installed
            )
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        if (usm == null) {
            return UsageReport(true, dayKey, 0, 0, emptyList(), emptyList(), installed)
        }

        val now = System.currentTimeMillis()
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val sevenDaysAgo = now - (7L * 24L * 60L * 60L * 1000L)

        val dailyEntries = queryAggregated(usm, UsageStatsManager.INTERVAL_DAILY, startOfDay, now, labelByPkg)
        val weeklyEntries = queryAggregated(usm, UsageStatsManager.INTERVAL_WEEKLY, sevenDaysAgo, now, labelByPkg)

        return UsageReport(
            permissionGranted = true,
            dayKey = dayKey,
            dailyTotalMinutes = dailyEntries.sumOf { it.minutesUsed }.coerceAtMost(1440),
            weeklyTotalMinutes = weeklyEntries.sumOf { it.minutesUsed },
            dailyEntries = dailyEntries,
            weeklyEntries = weeklyEntries,
            installedApps = installed
        )
    }

    private fun queryAggregated(
        usm: UsageStatsManager,
        interval: Int,
        startMillis: Long,
        endMillis: Long,
        labelByPkg: Map<String, String>
    ): List<AppUsageEntry> {
        val stats = try {
            usm.queryUsageStats(interval, startMillis, endMillis).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val groupedMillis = mutableMapOf<String, Long>()
        for (stat in stats) {
            if (stat.totalTimeInForeground >= 30_000L) {
                groupedMillis[stat.packageName] =
                    (groupedMillis[stat.packageName] ?: 0L) + stat.totalTimeInForeground
            }
        }
        return groupedMillis.entries
            .map { (pkg, totalMs) ->
                val minutes = ((totalMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
                val label = labelByPkg[pkg] ?: resolveAppLabel(pkg)
                AppUsageEntry(pkg, label, minutes)
            }
            .sortedByDescending { it.minutesUsed }
            .take(25)
    }

    fun queryDailyUsageMinutesMap(): Map<String, Int> {
        if (!hasUsageStatsPermission()) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val now = System.currentTimeMillis()
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startOfDay, now).orEmpty()
        }.getOrDefault(emptyList())
        val groupedMillis = mutableMapOf<String, Long>()
        for (stat in stats) {
            if (stat.totalTimeInForeground >= 30_000L) {
                groupedMillis[stat.packageName] =
                    (groupedMillis[stat.packageName] ?: 0L) + stat.totalTimeInForeground
            }
        }
        return groupedMillis.mapValues { (_, totalMs) ->
            ((totalMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        }
    }

    private fun resolveAppLabel(packageName: String): String = try {
        val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(appInfo).toString()
    } catch (_: Exception) {
        packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    /**
     * Merges all installed launcher apps (excluding FamilyGuard itself) with today's usage minutes
     * so Admin always sees the child's full installed app list even before Usage Access is enabled
     * or when an app has 0 minutes used today.
     */
    fun buildSyncedAppCatalog(report: UsageReport): List<AppUsageEntry> {
        val ownPkg = context.packageName
        val minutesByPkg = report.dailyEntries.associate { it.packageName to it.minutesUsed }
        val merged = LinkedHashMap<String, AppUsageEntry>()

        for (entry in report.dailyEntries) {
            if (entry.packageName == ownPkg) continue
            val cleanName = entry.appName.replace("|", " ").trim().ifBlank { entry.packageName }.take(60)
            merged[entry.packageName] = AppUsageEntry(
                packageName = entry.packageName.take(120),
                appName = cleanName,
                minutesUsed = entry.minutesUsed.coerceIn(0, 1440)
            )
        }

        for (app in report.installedApps) {
            if (app.packageName == ownPkg) continue
            if (!merged.containsKey(app.packageName)) {
                val cleanName = app.appName.replace("|", " ").trim().ifBlank { app.packageName }.take(60)
                merged[app.packageName] = AppUsageEntry(
                    packageName = app.packageName.take(120),
                    appName = cleanName,
                    minutesUsed = (minutesByPkg[app.packageName] ?: 0).coerceIn(0, 1440)
                )
            }
        }

        return merged.values
            .sortedWith(compareByDescending<AppUsageEntry> { it.minutesUsed }.thenBy { it.appName.lowercase(Locale.ROOT) })
            .take(120)
    }
}
