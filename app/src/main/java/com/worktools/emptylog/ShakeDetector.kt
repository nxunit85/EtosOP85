package com.worktools.emptylog

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Fires [onShake] when the phone is shaken: 3 strong jolts (> ~2.4 g) within one second.
 * Requiring several separate jolts keeps single bumps (dropping it in a pocket,
 * driving over a threshold) from triggering it.
 */
class ShakeDetector(private val onShake: () -> Unit) : SensorEventListener {

    private var firstHitAt = 0L
    private var lastHitAt = 0L
    private var hits = 0
    private var lastShakeAt = 0L

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gx = event.values[0] / SensorManager.GRAVITY_EARTH
        val gy = event.values[1] / SensorManager.GRAVITY_EARTH
        val gz = event.values[2] / SensorManager.GRAVITY_EARTH
        val g = sqrt(gx * gx + gy * gy + gz * gz)
        if (g < THRESHOLD_G) return

        val now = System.currentTimeMillis()
        if (now - lastShakeAt < COOLDOWN_MS) return
        if (now - lastHitAt < MIN_GAP_MS) return      // same jolt, still above threshold
        if (now - firstHitAt > WINDOW_MS) {           // start counting a new shake
            firstHitAt = now
            hits = 0
        }
        lastHitAt = now
        hits++
        if (hits >= HITS_NEEDED) {
            hits = 0
            lastShakeAt = now
            onShake()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val THRESHOLD_G = 2.4f
        const val MIN_GAP_MS = 120L
        const val WINDOW_MS = 1000L
        const val HITS_NEEDED = 3
        const val COOLDOWN_MS = 1500L
    }
}
