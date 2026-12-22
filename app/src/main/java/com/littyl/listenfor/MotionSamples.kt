package com.littyl.listenfor

import android.content.Context
import android.hardware.*
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.util.TreeMap
import kotlin.math.sqrt

internal data class MotionBin(val index: Long, val magnitude: Float, val touched: Boolean)

internal class MotionSamples(context: Context) : SensorEventListener, AutoCloseable {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val thread = HandlerThread("Room motion").apply { start() }
    private val sensor =
        manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gravity = FloatArray(3)
    private var initialized = false
    private val peaks = TreeMap<Long, Float>()
    private val touches = mutableSetOf<Long>()
    private var next = 0L
    private val epoch = SystemClock.elapsedRealtimeNanos()

    init {
        sensor?.let { manager.registerListener(this, it, 10000, Handler(thread.looper)) }
    }

    @Synchronized
    override fun onSensorChanged(event: SensorEvent) {
        val bin = (event.timestamp - epoch) / 10_000_000L
        if (bin < next) return
        if (event.timestamp in Haptics.shakingFrom..Haptics.shakingUntil) return
        var sum = 0f
        for (i in 0..2) {
            var v = event.values[i]
            if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                gravity[i] = if (initialized) .98f * gravity[i] + .02f * v else v
                v -= gravity[i]
            }
            sum += v * v
        }
        initialized = true
        peaks[bin] = maxOf(peaks[bin] ?: 0f, sqrt(sum))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    @Synchronized
    fun touch() {
        touches.add((SystemClock.elapsedRealtimeNanos() - epoch) / 10_000_000L)
    }

    @Synchronized
    fun through(samples: Long): List<MotionBin> = buildList {
        while (next * 160 + 160 <= samples) {
            add(MotionBin(next, peaks.remove(next) ?: 0f, touches.remove(next)))
            next++
        }
    }

    override fun close() {
        manager.unregisterListener(this)
        thread.quitSafely()
    }
}
