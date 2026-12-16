package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.Locale

data class DeviceTelemetrySnapshot(
    val model: String,
    val androidVersion: String,
    val appVersion: String,
    val batteryPercent: Int,
    val charging: Boolean,
    val networkType: String,
    val online: Boolean,
    val batteryOptimizationExempt: Boolean,
    val thermalStatusLabel: String = "Normal",
    val motionSensorsAvailable: Boolean = true,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String = "",
    val locationUpdatedAtMillis: Long = 0L
)

class DeviceTelemetryCollector(private val context: Context) {

    @Volatile
    private var lastFusedLocation: Location? = null

    fun hasForegroundLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    private fun warmFusedLocationAsync() {
        if (!hasForegroundLocationPermission()) return
        runCatching {
            LocationServices.getFusedLocationProviderClient(context)
                .lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) lastFusedLocation = loc
                }
        }
    }

    @SuppressLint("MissingPermission")
    private fun collectForegroundLocation(): Triple<Double?, Double?, Pair<String, Long>> {
        if (!hasForegroundLocationPermission()) {
            return Triple(null, null, "" to 0L)
        }
        warmFusedLocationAsync()
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return Triple(null, null, "" to 0L)

        val providers = buildList {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }

        var bestLocation: Location? = lastFusedLocation
        for (provider in providers) {
            val candidate = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (bestLocation == null || candidate.time > bestLocation.time) {
                bestLocation = candidate
            }
        }

        val loc = bestLocation ?: return Triple(null, null, "" to 0L)
        val lat = loc.latitude.coerceIn(-90.0, 90.0)
        val lon = loc.longitude.coerceIn(-180.0, 180.0)
        val updatedMillis = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        val label = reverseGeocodeLabel(lat, lon)
        return Triple(lat, lon, label to updatedMillis)
    }

    private fun reverseGeocodeLabel(lat: Double, lon: Double): String {
        val fallback = String.format(Locale.US, "%.4f, %.4f", lat, lon)
        if (!Geocoder.isPresent()) return fallback
        return try {
            @Suppress("DEPRECATION")
            val results = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
            val addr = results?.firstOrNull() ?: return fallback
            listOfNotNull(
                addr.subLocality?.takeIf { it.isNotBlank() },
                addr.locality?.takeIf { it.isNotBlank() },
                addr.adminArea?.takeIf { it.isNotBlank() }
            ).distinct().joinToString(", ").ifBlank { fallback }.take(160)
        } catch (_: Exception) {
            fallback
        }
    }

    fun currentThermalLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "Normal"
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return "Normal"
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Warm"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Hot"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Critical"
            else -> "Normal"
        }
    }

    fun collectSnapshot(): DeviceTelemetrySnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val networkType = currentNetworkType()
        val appVersion = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val exempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val sensorMgr = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasMotion = sensorMgr?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val (lat, lon, locMeta) = collectForegroundLocation()

        return DeviceTelemetrySnapshot(
            model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            appVersion = appVersion,
            batteryPercent = batteryPct,
            charging = charging,
            networkType = networkType,
            online = networkType != "Offline",
            batteryOptimizationExempt = exempt,
            thermalStatusLabel = currentThermalLabel(),
            motionSensorsAvailable = hasMotion,
            latitude = lat,
            longitude = lon,
            locationLabel = locMeta.first,
            locationUpdatedAtMillis = locMeta.second
        )
    }

    fun currentNetworkType(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "Unknown"
        val network = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
        return when {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
    }

    /**
     * Reactive ConnectivityManager callback emitting network state changes for automatic reconnect.
     */
    fun observeConnectivity(): Flow<String> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend("Unknown")
            awaitClose {}
            return@callbackFlow
        }
        trySend(currentNetworkType())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(currentNetworkType())
            }

            override fun onLost(network: Network) {
                trySend(currentNetworkType())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(currentNetworkType())
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            cm.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            trySend(currentNetworkType())
        }
        awaitClose {
            try {
                cm.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
                // Ignore if already unregistered
            }
        }
    }
}
