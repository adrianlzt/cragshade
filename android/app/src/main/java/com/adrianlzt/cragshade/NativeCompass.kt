package com.adrianlzt.cragshade

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2

/**
 * El WebView de Android no entrega el evento «deviceorientationabsolute» que usa la web para la brújula
 * (Chrome sí). La web llama a CragShadeNative.startCompass(); leemos el sensor de rotación del sistema y le
 * mandamos a la página el mismo evento, con los ángulos W3C calculados como lo hace Chromium.
 */
class NativeCompass(context: Context, private val web: WebView) : SensorEventListener {
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val main = Handler(Looper.getMainLooper())
    private val r = FloatArray(9)
    private var users = 0
    private var paused = false
    private var lastSent = 0L
    @Volatile private var acc = -1

    /** SensorManager.SENSOR_STATUS_*: 0 sin fiar, 1 baja, 2 media, 3 alta; -1 si aún no se sabe. */
    @JavascriptInterface
    fun accuracy(): Int = acc

    @JavascriptInterface
    fun available(): Boolean = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

    @JavascriptInterface
    fun startCompass() = main.post {
        users++
        if (users == 1 && !paused) register()
    }

    @JavascriptInterface
    fun stopCompass() = main.post {
        if (users == 0) return@post
        users--
        if (users == 0) sensors.unregisterListener(this)
    }

    fun onPause() {
        paused = true
        sensors.unregisterListener(this)
    }

    fun onResume() {
        paused = false
        if (users > 0) register()
    }

    /** Al cambiar de página la web no siempre llama a stop: empezamos de cero. */
    fun reset() {
        users = 0
        sensors.unregisterListener(this)
    }

    private fun register() {
        val s = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onSensorChanged(event: SensorEvent) {
        acc = event.accuracy
        val now = SystemClock.uptimeMillis()
        if (now - lastSent < 33) return
        lastSent = now
        SensorManager.getRotationMatrixFromVector(r, event.values)
        val (alpha, beta, gamma) = w3cAngles(r)
        val js = String.format(
            Locale.ROOT,
            "window.dispatchEvent(new DeviceOrientationEvent('deviceorientationabsolute',{alpha:%.3f,beta:%.3f,gamma:%.3f,absolute:true}))",
            alpha, beta, gamma,
        )
        web.evaluateJavascript(js, null)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        acc = accuracy
    }

    companion object {
        private const val DEG = 180.0 / PI

        /** Matriz de rotación → alpha/beta/gamma (grados), como computeDeviceRotationFromRotationMatrix de Chromium. */
        fun w3cAngles(r: FloatArray): Triple<Double, Double, Double> {
            val alpha: Double
            var beta: Double
            val gamma: Double
            if (r[8] > 0) {
                alpha = atan2(-r[1].toDouble(), r[4].toDouble())
                beta = asin(r[7].toDouble())
                gamma = atan2(-r[6].toDouble(), r[8].toDouble())
            } else if (r[8] < 0) {
                alpha = atan2(r[1].toDouble(), -r[4].toDouble())
                beta = -asin(r[7].toDouble())
                beta += if (beta >= 0) -PI else PI
                gamma = atan2(r[6].toDouble(), -r[8].toDouble())
            } else if (r[6] > 0) {
                alpha = atan2(-r[1].toDouble(), r[4].toDouble())
                beta = asin(r[7].toDouble())
                gamma = -PI / 2
            } else {
                alpha = atan2(r[1].toDouble(), -r[4].toDouble())
                beta = -asin(r[7].toDouble())
                beta += if (beta >= 0) -PI else PI
                gamma = -PI / 2
            }
            val a = if (alpha < 0) alpha + 2 * PI else alpha
            return Triple(a * DEG, beta * DEG, gamma * DEG)
        }
    }
}
