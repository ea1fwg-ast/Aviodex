package com.aviodex.adsb.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aviodex.adsb.ble.AvioDexBleService
import com.aviodex.adsb.data.AvioDexRepository
import com.aviodex.adsb.data.NetworkGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var repository: AvioDexRepository

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            startBleService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AvioDexRepository.getInstance(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            NetworkGate.runOneShotSync(applicationContext, repository, maxItems = 40)
        }
        ensurePermissionsAndStart()

        setContent {
            val state by repository.state.collectAsState()
            val netStatus by NetworkGate.status.collectAsState()
            MaterialTheme(colorScheme = darkColorScheme()) {
                AvioDexScreen(
                    state = state,
                    networkStatus = netStatus,
                    onManualSync = {
                        lifecycleScope.launch(Dispatchers.IO) {
                            NetworkGate.runOneShotSync(applicationContext, repository, maxItems = 40)
                        }
                    },
                    onUpdateStation = { lat, lon ->
                        repository.setStationLocation(lat, lon)
                    },
                    onToggleWatchlist = { typeCode ->
                        repository.toggleWatchlistModel(typeCode)
                    },
                    onResetCoverage = {
                        repository.resetCoverageRose()
                    },
                    onRequestPermissions = { ensurePermissionsAndStart() }
                )
            }
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            list += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    private fun ensurePermissionsAndStart() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startBleService()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startBleService() {
        val intent = Intent(this, AvioDexBleService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }
}
