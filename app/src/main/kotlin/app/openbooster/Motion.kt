// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Shaking the phone to mute, and laying it on its face to pause. The sensor runs only while the booster
 * is on and one of them is wanted. Neither ever starts sound again: that could be sudden and loud.
 */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
object Motion : SensorEventListener {
    private const val OFF = -1
    /** Acceleration beyond gravity that counts as a shake, in m/s². Running stays below it most of the time. */
    private const val SHAKE = 15f
    /** Changes of direction within [SHAKE_MS]. */
    private const val SHAKES = 4
    private const val SHAKE_MS = 1200L
    private const val PAUSE_MS = 2000L
    private const val FACE_DOWN_MS = 800L

    private lateinit var context: Context
    private var rate = OFF

    private val last = FloatArray(3)
    private var count = 0
    private var firstAt = 0L
    private var mutedAt = 0L
    private var downSince = 0L
    /** Starts true, so that a phone that lies on its face already does nothing. */
    private var handled = true

    fun available(c: Context) = c.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    /** Starts or stops the sensor to match the settings. */
    fun follow(c: Context) = run(c, when {
        !Booster.on -> OFF
        Controls.shakeMutes -> SensorManager.SENSOR_DELAY_GAME
        Controls.faceDown != FaceDown.NOTHING -> SensorManager.SENSOR_DELAY_NORMAL
        else -> OFF
    })

    fun stop(c: Context) = run(c, OFF)

    private fun run(c: Context, wanted: Int) {
        if (wanted == rate) return
        val sensors = c.applicationContext.getSystemService(SensorManager::class.java) ?: return
        if (rate != OFF) sensors.unregisterListener(this)
        rate = wanted
        if (wanted == OFF) return
        context = c.applicationContext
        count = 0
        downSince = 0
        handled = true
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null || !sensors.registerListener(this, sensor, wanted)) {
            Log.w("OpenBooster", "No motion sensor")
            QuickAction.tell(c, R.string.motion_missing)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        if (Controls.shakeMutes) lookForShake(event.values, now)
        if (Controls.faceDown != FaceDown.NOTHING) lookForFace(event.values, now)
    }

    private fun lookForShake(v: FloatArray, now: Long) {
        val strength = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (strength < SensorManager.GRAVITY_EARTH + SHAKE || now - mutedAt < PAUSE_MS) return
        if (now - firstAt > SHAKE_MS) count = 0
        // Each time it goes the other way.
        if (count > 0 && v[0] * last[0] + v[1] * last[1] + v[2] * last[2] >= 0) return
        if (count == 0) firstAt = now
        v.copyInto(last, endIndex = 3)
        if (++count < SHAKES) return
        count = 0
        mutedAt = now
        QuickAction.changeVolume(context) {
            if (it.isStreamMute(AudioManager.STREAM_MUSIC)) return@changeVolume
            it.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            QuickAction.tell(context, R.string.shake_muted)
        }
    }

    private fun lookForFace(v: FloatArray, now: Long) {
        if (v[2] > -8.5f || abs(v[0]) > 3 || abs(v[1]) > 3) {
            downSince = 0
            handled = false
            return
        }
        if (downSince == 0L) downSince = now
        if (handled || now - downSince < FACE_DOWN_MS) return
        handled = true
        if (Controls.faceDown == FaceDown.BOOST) {
            if (!Booster.bypassed) Booster.compare(true)
        } else if (context.getSystemService(AudioManager::class.java).isMusicActive) {
            QuickAction.press(context, KeyEvent.KEYCODE_MEDIA_PAUSE)
        }
    }
}
