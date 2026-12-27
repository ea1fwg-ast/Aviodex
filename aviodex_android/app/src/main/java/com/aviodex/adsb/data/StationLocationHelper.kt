package com.aviodex.adsb.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.aviodex.adsb.ui.tr

object StationLocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun fetchSingleLocation(
        context: Context,
        onResult: (Double, Double) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!hasLocationPermission(context)) {
            onError(tr("Permiso de ubicación no concedido", "Location permission not granted"))
            return
        }
        val lm = context.getSystemService(LocationManager::class.java)
        if (lm == null) {
            onError(tr("Servicio de ubicación no disponible", "Location service unavailable"))
            return
        }

        val lastBest = getFreshestLastKnown(lm)
        val nowMs = System.currentTimeMillis()
        if (lastBest != null && nowMs - lastBest.time <= 120_000L && lastBest.latitude.isFinite() && lastBest.longitude.isFinite()) {
            onResult(lastBest.latitude, lastBest.longitude)
            return
        }

        val provider = pickProvider(lm)
        if (provider == null) {
            if (lastBest != null) {
                onResult(lastBest.latitude, lastBest.longitude)
            } else {
                onError(tr("Activa el GPS o introduce las coordenadas manualmente", "Enable GPS or enter coordinates manually"))
            }
            return
        }

        val cancelSignal = CancellationSignal()
        val handler = Handler(Looper.getMainLooper())
        var completed = false

        val timeoutRunnable = Runnable {
            if (!completed) {
                completed = true
                cancelSignal.cancel()
                val fallback = getFreshestLastKnown(lm) ?: lastBest
                if (fallback != null && fallback.latitude.isFinite() && fallback.longitude.isFinite()) {
                    onResult(fallback.latitude, fallback.longitude)
                } else {
                    onError(tr("Sin señal GPS aún. Activa el GPS o introduce las coordenadas manualmente", "No GPS fix yet. Enable GPS or enter coordinates manually"))
                }
            }
        }
        handler.postDelayed(timeoutRunnable, 10_000L)

        try {
            LocationManagerCompat.getCurrentLocation(
                lm,
                provider,
                cancelSignal,
                ContextCompat.getMainExecutor(context)
            ) { loc ->
                if (completed) return@getCurrentLocation
                completed = true
                handler.removeCallbacks(timeoutRunnable)
                if (loc != null && loc.latitude.isFinite() && loc.longitude.isFinite()) {
                    onResult(loc.latitude, loc.longitude)
                } else {
                    val fallback = getFreshestLastKnown(lm) ?: lastBest
                    if (fallback != null && fallback.latitude.isFinite() && fallback.longitude.isFinite()) {
                        onResult(fallback.latitude, fallback.longitude)
                    } else {
                        onError(tr("Activa el GPS o introduce las coordenadas manualmente", "Enable GPS or enter coordinates manually"))
                    }
                }
            }
        } catch (_: Exception) {
            if (!completed) {
                completed = true
                handler.removeCallbacks(timeoutRunnable)
                val fallback = getFreshestLastKnown(lm) ?: lastBest
                if (fallback != null && fallback.latitude.isFinite() && fallback.longitude.isFinite()) {
                    onResult(fallback.latitude, fallback.longitude)
                } else {
                    onError(tr("Activa el GPS o introduce las coordenadas manualmente", "Enable GPS or enter coordinates manually"))
                }
            }
        }
    }

    private fun pickProvider(lm: LocationManager): String? {
        val candidates = mutableListOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            candidates.add(LocationManager.FUSED_PROVIDER)
        }
        return candidates.firstOrNull { p ->
            try {
                lm.isProviderEnabled(p)
            } catch (_: Exception) {
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getFreshestLastKnown(lm: LocationManager): Location? {
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.mapNotNull { p ->
            try {
                lm.getLastKnownLocation(p)
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }
    }
}
