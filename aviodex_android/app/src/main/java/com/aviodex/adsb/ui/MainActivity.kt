package com.aviodex.adsb.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aviodex.adsb.ble.AvioDexBleService
import com.aviodex.adsb.data.AvioDexRepository
import com.aviodex.adsb.data.InstallLaunchResult
import com.aviodex.adsb.data.NetworkGate
import com.aviodex.adsb.data.StationLocationHelper
import com.aviodex.adsb.data.UpdateChecker
import com.aviodex.adsb.data.UpdateDownloadState
import com.aviodex.adsb.data.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var repository: AvioDexRepository
    private var gpsLocating by mutableStateOf(false)
    private var pendingInstallAfterSettings = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            startBleService()
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            fetchGpsStationNow()
        } else {
            gpsLocating = false
            Toast.makeText(
                this,
                tr(
                    "Permiso de ubicación denegado. Puedes introducir las coordenadas manualmente.",
                    "Location permission denied. You can enter coordinates manually."
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AvioDexRepository.getInstance(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            if (repository.state.value.liveNetworkEnabled) {
                NetworkGate.runOneShotSync(applicationContext, repository, maxItems = 60, clearBackoff = true)
            }
        }
        ensurePermissionsAndStart()

        setContent {
            val state by repository.state.collectAsState()
            val netStatus by NetworkGate.status.collectAsState()
            CompositionLocalProvider(
                LocalAppLang provides state.language,
                LocalUnitSystem provides state.unitSystem
            ) {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        background = androidx.compose.ui.graphics.Color(0xFF000000),
                        surface = androidx.compose.ui.graphics.Color(0xFF0B1320),
                        surfaceVariant = androidx.compose.ui.graphics.Color(0xFF162235),
                        onBackground = androidx.compose.ui.graphics.Color(0xFFF8FAFC),
                        onSurface = androidx.compose.ui.graphics.Color(0xFFF8FAFC),
                        onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFCBD5E1),
                        primary = androidx.compose.ui.graphics.Color(0xFF38BDF8),
                        onPrimary = androidx.compose.ui.graphics.Color(0xFF020617)
                    )
                ) {
                    AvioDexScreen(
                        state = state,
                        networkStatus = netStatus,
                        gpsLocating = gpsLocating,
                        onManualSync = {
                            lifecycleScope.launch(Dispatchers.IO) {
                                NetworkGate.runOneShotSync(
                                    applicationContext,
                                    repository,
                                    maxItems = 40,
                                    clearBackoff = true,
                                    userInitiated = true
                                )
                            }
                        },
                        onToggleLiveNetwork = {
                            val next = !repository.state.value.liveNetworkEnabled
                            repository.setLiveNetworkEnabled(next)
                            val msg = if (next) {
                                tr(
                                    "Modo En vivo activado (fotos y rutas automáticas)",
                                    "Live mode enabled (automatic photos & routes)"
                                )
                            } else {
                                tr(
                                    "Modo Offline estricto activado",
                                    "Strict Offline mode enabled"
                                )
                            }
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                            if (next) {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    NetworkGate.runOneShotSync(applicationContext, repository, maxItems = 40, clearBackoff = false)
                                }
                            }
                        },
                        onToggleLanguage = {
                            val next = if (repository.state.value.language == AppLanguage.ES) AppLanguage.EN else AppLanguage.ES
                            repository.setLanguage(next)
                        },
                        onSelectLanguage = { lang ->
                            repository.setLanguage(lang)
                        },
                        onUpdateStation = { lat, lon ->
                            repository.setStationLocation(lat, lon)
                        },
                        onRequestGpsStation = { requestGpsStation() },
                        onDismissStationSetup = { repository.dismissStationSetupWithDefault() },
                        onCycleLiveTimeout = {
                            val next = when (repository.state.value.liveTimeoutSec) {
                                60 -> 90
                                90 -> 180
                                180 -> 300
                                else -> 60
                            }
                            repository.setLiveTimeoutSec(next)
                        },
                        onSetLiveTimeout = { repository.setLiveTimeoutSec(it) },
                        onSetDefaultMapMode = { repository.setDefaultMapMode(it) },
                        onSetDefaultShowRoutes = { repository.setDefaultShowRoutes(it) },
                        onSetDefaultShowCoverage = { repository.setDefaultShowCoverage(it) },
                        onSetDefaultLabelMode = { repository.setDefaultLabelMode(it) },
                        onSetDefaultPolarRangeKm = { repository.setDefaultPolarRangeKm(it) },
                        onSetDefaultPolarCompass = { repository.setDefaultPolarCompass(it) },
                        onSelectUnitSystem = { repository.setUnitSystem(it) },
                        onPruneStaleLive = { repository.pruneStaleLive() },
                        onToggleWatchlist = { typeCode ->
                            repository.toggleWatchlistModel(typeCode)
                        },
                        onResetCoverage = {
                            repository.resetCoverageRose()
                        },
                        onStartAutoUpdate = { update -> startAutoUpdate(update) },
                        onInstallDownloadedUpdate = { file -> triggerInstall(file) },
                        onRequestPermissions = { ensurePermissionsAndStart() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (pendingInstallAfterSettings &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.canRequestPackageInstalls()
        ) {
            val st = NetworkGate.status.value.updateDownloadState
            if (st is UpdateDownloadState.ReadyToInstall && st.apkFile.exists()) {
                pendingInstallAfterSettings = false
                triggerInstall(st.apkFile)
            }
        }
    }

    private fun startAutoUpdate(update: UpdateInfo) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = NetworkGate.runUpdateDownload(applicationContext, update)
            withContext(Dispatchers.Main) {
                result.onSuccess { file ->
                    triggerInstall(file)
                }
            }
        }
    }

    private fun triggerInstall(apkFile: File) {
        when (UpdateChecker.launchApkInstaller(this, apkFile)) {
            InstallLaunchResult.LAUNCHED_INSTALLER -> {
                pendingInstallAfterSettings = false
                NetworkGate.markUpdateNeedsPermission(apkFile, false)
            }
            InstallLaunchResult.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                pendingInstallAfterSettings = true
                NetworkGate.markUpdateNeedsPermission(apkFile, true)
                Toast.makeText(
                    this,
                    tr(
                        "Activa 'Permitir desde esta fuente' y vuelve atrás para instalar",
                        "Enable 'Allow from this source' and return to install"
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
            InstallLaunchResult.FAILED -> {
                Toast.makeText(
                    this,
                    tr(
                        "No se pudo abrir el instalador de Android",
                        "Could not open Android package installer"
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun requestGpsStation() {
        if (gpsLocating) return
        if (StationLocationHelper.hasLocationPermission(this)) {
            fetchGpsStationNow()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun fetchGpsStationNow() {
        gpsLocating = true
        StationLocationHelper.fetchSingleLocation(
            context = this,
            onResult = { lat, lon ->
                gpsLocating = false
                repository.setStationLocation(lat, lon)
                Toast.makeText(
                    this,
                    String.format(Locale.US, tr("Estación fijada: %.4f, %.4f", "Station set: %.4f, %.4f"), lat, lon),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onError = { msg ->
                gpsLocating = false
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        )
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
