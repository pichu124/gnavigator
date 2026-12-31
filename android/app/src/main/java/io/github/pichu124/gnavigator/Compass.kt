package io.github.pichu124.gnavigator

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import io.github.pichu124.gnavigator.ui.Glide
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Hướng điện thoại đang quay (độ, 0 = bắc). Máy nằm ngang thì là hướng mép trên màn hình, dựng đứng thì là hướng nhìn qua máy. */
class Compass(context: Context, private val rotation: () -> Int, private val onTurn: () -> Unit) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val matrix = FloatArray(9)
    var heading: Double? = null; private set

    fun start() { if (sensor != null) sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI) }

    fun stop() {
        sm.unregisterListener(this)
        heading = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        // Vài máy cũ báo lỗi khi nhận hơn 4 số.
        SensorManager.getRotationMatrixFromVector(matrix, if (e.values.size > 4) e.values.copyOf(4) else e.values)
        val h = headingOf(matrix, rotation()) ?: return
        val old = heading
        if (old != null && abs(Glide.turn(old, h)) < STEP_DEG) return // tay run thì không vẽ lại
        heading = h
        onTurn()
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val STEP_DEG = 1.5

        /** [r]: ma trận 3x3 của SensorManager (hàng: đông, bắc, trời); [rotation]: Surface.ROTATION_*. */
        fun headingOf(r: FloatArray, rotation: Int): Double? {
            fun up(row: Int) = when (rotation) { // trục từ dưới lên trên của màn hình đang hiện
                Surface.ROTATION_90 -> r[row * 3]
                Surface.ROTATION_180 -> -r[row * 3 + 1]
                Surface.ROTATION_270 -> -r[row * 3]
                else -> r[row * 3 + 1]
            }
            val stand = up(2).coerceIn(0f, 1f)
            val east = (up(0) - stand * r[2]).toDouble()
            val north = (up(1) - stand * r[5]).toDouble()
            if (hypot(east, north) < 0.2) return null // chưa rõ hướng
            return (Math.toDegrees(atan2(east, north)) + 360) % 360
        }
    }
}
