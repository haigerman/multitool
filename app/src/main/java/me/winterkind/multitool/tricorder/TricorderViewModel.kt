package me.winterkind.multitool.tricorder

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.winterkind.multitool.R
import kotlin.math.sqrt

/** The three classic tricorder functions. */
enum class TricorderMode(val code: String, val title: String) {
    GEO("GEO", "Geologische Analyse"),
    MET("MET", "Meteorologische Analyse"),
    BIO("BIO", "Biologische Analyse"),
}

/** Real sensor values of the phone, null where the sensor is missing. */
data class SensorReadings(
    val magneticUt: Float? = null,
    val lightLux: Float? = null,
    val pressureHpa: Float? = null,
    /** Movement intensity (deviation of the acceleration from 1 g), m/s². */
    val motion: Float = 0f,
)

data class TricorderState(
    val active: Boolean = false,
    val mode: TricorderMode = TricorderMode.GEO,
    val sensors: SensorReadings = SensorReadings(),
)

/**
 * Tricorder mock-up: plays the scanner sound in an endless loop while active and feeds real
 * phone sensors into the display.
 */
class TricorderViewModel(app: Application) : AndroidViewModel(app), SensorEventListener {
    private val _state = MutableStateFlow(TricorderState())
    val state: StateFlow<TricorderState> = _state.asStateFlow()
    private val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var player: MediaPlayer? = null

    fun setMode(m: TricorderMode) = _state.update { it.copy(mode = m) }

    fun toggle() = if (_state.value.active) stop() else start()

    fun start() {
        if (_state.value.active) return
        _state.update { it.copy(active = true) }
        startSound()
        for (type in listOf(Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE, Sensor.TYPE_ACCELEROMETER)) {
            sensorManager.getDefaultSensor(type)?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        stopSound()
        _state.update { it.copy(active = false) }
    }

    private fun startSound() {
        if (player != null) return
        player = runCatching {
            MediaPlayer.create(
                getApplication(), R.raw.tricorder,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
                0,
            )?.apply {
                isLooping = true // endless while the tricorder is active
                start()
            }
        }.getOrNull()
    }

    private fun stopSound() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        _state.update { st ->
            val s = st.sensors
            val v = e.values
            st.copy(
                sensors = when (e.sensor.type) {
                    Sensor.TYPE_MAGNETIC_FIELD -> s.copy(magneticUt = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]))
                    Sensor.TYPE_LIGHT -> s.copy(lightLux = v[0])
                    Sensor.TYPE_PRESSURE -> s.copy(pressureHpa = v[0])
                    Sensor.TYPE_ACCELEROMETER -> {
                        val g = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                        // smoothed movement intensity
                        s.copy(motion = s.motion * 0.8f + kotlin.math.abs(g - SensorManager.GRAVITY_EARTH) * 0.2f)
                    }
                    else -> s
                }
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onCleared() = stop()
}
