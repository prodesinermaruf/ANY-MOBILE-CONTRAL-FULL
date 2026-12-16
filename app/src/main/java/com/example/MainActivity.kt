package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.system.StorageRetentionManager
import com.example.system.WindowSnapshotRelay
import com.example.ui.FamilyGuardRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StorageRetentionManager.configureBoundedFirestoreCache(applicationContext)
        enableEdgeToEdge()
        WindowSnapshotRelay.attachHostActivity(this)
        lifecycleScope.launch {
            StorageRetentionManager.runMaintenance(applicationContext)
        }
        setContent {
            FamilyGuardRoot()
        }
    }

    override fun onResume() {
        super.onResume()
        WindowSnapshotRelay.attachHostActivity(this)
    }

    override fun onDestroy() {
        WindowSnapshotRelay.detachHostActivity(this)
        super.onDestroy()
    }
}
