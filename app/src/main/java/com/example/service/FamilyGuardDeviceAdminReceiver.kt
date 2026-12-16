package com.example.service

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

private const val ADMIN_TAG = "FGDeviceAdmin"

/**
 * Standard Android Device Admin Receiver for FamilyGuard parental control protection.
 * Keeps parental lock enforcement reliable and enables explicit Device Admin consent
 * during setup without requiring Battery Optimization exemption.
 */
class FamilyGuardDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.d(ADMIN_TAG, "FamilyGuard Device Admin enabled")
        runCatching {
            FamilyGuardSyncService.start(context.applicationContext)
            TelemetrySyncWorker.schedule(context.applicationContext)
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.d(ADMIN_TAG, "FamilyGuard Device Admin disabled")
    }

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, FamilyGuardDeviceAdminReceiver::class.java)

        fun isAdminActive(context: Context): Boolean {
            return runCatching {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                dpm?.isAdminActive(componentName(context)) == true
            }.getOrDefault(false)
        }

        fun createEnableIntent(context: Context): Intent {
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Enables FamilyGuard device protection, instant screen pause, and always-on parental management."
                )
            }
        }

        fun lockScreenNow(context: Context): Boolean {
            return runCatching {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                if (dpm != null && dpm.isAdminActive(componentName(context))) {
                    dpm.lockNow()
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        }
    }
}
