package com.aviodex.adsb.ui

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

data class CompassState(
    val azimuthDeg: Float = 0f,
    val available: Boolean = false
)

@Composable
fun rememberCompassAzimuth(
    enabled: Boolean,
    stationLat: Double,
    stationLon: Double
): CompassState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(CompassState()) }

    DisposableEffect(context, enabled, stationLat, stationLon) {
        if (!enabled) {
            state = CompassState(azimuthDeg = 0f, available = false)
            return@DisposableEffect onDispose {}
        }

        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (sm == null) {
            state = CompassState(azimuthDeg = 0f, available = false)
            return@DisposableEffect onDispose {}
        }

        val rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = if (rotSensor == null) sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
        val magSensor = if (rotSensor == null) sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) else null

        if (rotSensor == null && (accelSensor == null || magSensor == null)) {
            state = CompassState(azimuthDeg = 0f, available = false)
            return@DisposableEffect onDispose {}
        }

        val declination = try {
            GeomagneticField(
                stationLat.toFloat(),
                stationLon.toFloat(),
                0f,
                System.currentTimeMillis()
            ).declination
        } catch (_: Exception) {
            0f
        }

        var smoothed = 0f
        var initialized = false
        var lastEmitMs = 0L
        val rotMat = FloatArray(9)
        val orient = FloatArray(3)
        val accelVals = FloatArray(3)
        val magVals = FloatArray(3)
        var hasAccel = false
        var hasMag = false

        fun updateHeading(rawRad: Float) {
            val trueDeg = ((Math.toDegrees(rawRad.toDouble()).toFloat() + declination) % 360f + 360f) % 360f
            if (!initialized) {
                smoothed = trueDeg
                initialized = true
                state = CompassState(azimuthDeg = smoothed, available = true)
                lastEmitMs = System.currentTimeMillis()
                return
            }
            val delta = ((trueDeg - smoothed + 540f) % 360f) - 180f
            smoothed = ((smoothed + 0.18f * delta) % 360f + 360f) % 360f
            val now = System.currentTimeMillis()
            if (now - lastEmitMs >= 33L) {
                lastEmitMs = now
                state = CompassState(azimuthDeg = smoothed, available = true)
            }
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                        SensorManager.getOrientation(rotMat, orient)
                        updateHeading(orient[0])
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, accelVals, 0, 3)
                        hasAccel = true
                        if (hasMag && SensorManager.getRotationMatrix(rotMat, null, accelVals, magVals)) {
                            SensorManager.getOrientation(rotMat, orient)
                            updateHeading(orient[0])
                        }
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, magVals, 0, 3)
                        hasMag = true
                        if (hasAccel && SensorManager.getRotationMatrix(rotMat, null, accelVals, magVals)) {
                            SensorManager.getOrientation(rotMat, orient)
                            updateHeading(orient[0])
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        if (rotSensor != null) {
            sm.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            sm.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sm.unregisterListener(listener)
        }
    }

    return state
}
