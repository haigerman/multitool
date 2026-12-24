package me.winterkind.multitool

import android.media.AudioManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.winterkind.multitool.clock.ClockScreen
import me.winterkind.multitool.clock.ClockViewModel
import me.winterkind.multitool.speedtest.SpeedtestScreen
import me.winterkind.multitool.speedtest.SpeedtestViewModel
import me.winterkind.multitool.qr.QrScreen
import me.winterkind.multitool.qr.QrViewModel
import me.winterkind.multitool.timegrapher.TimegrapherScreen
import me.winterkind.multitool.timegrapher.TimegrapherViewModel
import me.winterkind.multitool.timer.TimerScreen
import me.winterkind.multitool.timer.TimerScreenMode
import me.winterkind.multitool.timer.TimerViewModel
import me.winterkind.multitool.timer.phaseColor
import me.winterkind.multitool.tricorder.TricorderScreen
import me.winterkind.multitool.tricorder.TricorderViewModel
import me.winterkind.multitool.tricorder.modeColor
import me.winterkind.multitool.tuner.TunerScreen
import me.winterkind.multitool.tuner.TunerViewModel
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.wifi.WifiScreen
import me.winterkind.multitool.wifi.bandColor
import me.winterkind.multitool.wifi.WifiViewModel

enum class Section(val code: String, val title: String) {
    SPEEDTEST("01-Speed", "Speedtest"),
    WIFI("02-WLAN", "WiFi Scanner"),
    CLOCK("03-Zeit", "Atomuhr"),
    TIMEGRAPHER("04-Gang", "Zeitwaage"),
    TUNER("05-Ton", "Gitarre"),
    TIMER("06-Takt", "Intervall"),
    QR("07-QR", "QR-Code"),
    TRICORDER("08-Sens", "Tricorder"),
}

class MainActivity : ComponentActivity() {
    private val clockVm: ClockViewModel by viewModels()
    private val speedVm: SpeedtestViewModel by viewModels()
    private val wifiVm: WifiViewModel by viewModels()
    private val timegrapherVm: TimegrapherViewModel by viewModels()
    private val tunerVm: TunerViewModel by viewModels()
    private val timerVm: TimerViewModel by viewModels()
    private val qrVm: QrViewModel by viewModels()
    private val tricorderVm: TricorderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Keep the display on while the app is visible; the flag only applies to this window,
        // so the phone sleeps normally as soon as the app goes to the background.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Volume keys adjust the media volume (interval timer signals) at any time.
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContent { App() }
    }

    override fun onStop() {
        super.onStop()
        // Never keep the microphone open in the background.
        timegrapherVm.stop()
        tunerVm.stop()
        tricorderVm.stop()
    }

    @Composable
    private fun App() {
        var section by rememberSaveable { mutableStateOf(Section.SPEEDTEST) }
        val clock by clockVm.state.collectAsStateWithLifecycle()
        val wifi by wifiVm.state.collectAsStateWithLifecycle()
        val wifiDetail = section == Section.WIFI && wifi.selected != null
        val timer by timerVm.state.collectAsStateWithLifecycle()
        val tricorderMode = tricorderVm.state.collectAsStateWithLifecycle().value.mode
        val timerRun = timer.run?.takeIf { section == Section.TIMER && timer.mode == TimerScreenMode.RUN }
        BackHandler(section != Section.SPEEDTEST) {
            if (wifiDetail) wifiVm.closeDetail()
            else if (section == Section.TIMER && timerVm.back()) Unit
            else {
                timegrapherVm.stop()
                tunerVm.stop()
                tricorderVm.stop()
                section = Section.SPEEDTEST
            }
        }

        LcarsFrame(
            section,
            onSelect = {
                if (it == section && wifiDetail) wifiVm.closeDetail()
                if (it != Section.TIMEGRAPHER) timegrapherVm.stop() // release the microphone
                if (it != Section.TUNER) tunerVm.stop()
                if (it != Section.TRICORDER) tricorderVm.stop() // sound only while the tricorder is open
                section = it
            },
            offsetMs = clock.offsetMs,
            synced = clock.synced,
            accent = when {
                wifiDetail -> wifi.selected?.let { bandColor(it.band) } ?: Lcars.Orange
                timerRun != null -> phaseColor(timerRun.position.phase)
                section == Section.TRICORDER -> modeColor(tricorderMode)
                else -> Lcars.Orange
            },
            code = if (wifiDetail) "02-Ziel" else section.code,
        ) {
            when (section) {
                Section.SPEEDTEST -> {
                    val s by speedVm.state.collectAsStateWithLifecycle()
                    SpeedtestScreen(speedVm, s)
                }
                Section.WIFI -> WifiScreen(wifiVm, wifi)
                Section.CLOCK -> ClockScreen(clockVm, clock)
                Section.TIMEGRAPHER -> {
                    val s by timegrapherVm.state.collectAsStateWithLifecycle()
                    TimegrapherScreen(timegrapherVm, s)
                }
                Section.TUNER -> {
                    val s by tunerVm.state.collectAsStateWithLifecycle()
                    TunerScreen(tunerVm, s)
                }
                Section.TIMER -> TimerScreen(timerVm, timer)
                Section.TRICORDER -> {
                    val s by tricorderVm.state.collectAsStateWithLifecycle()
                    TricorderScreen(tricorderVm, s)
                }
                Section.QR -> {
                    val s by qrVm.state.collectAsStateWithLifecycle()
                    QrScreen(qrVm, s)
                }
            }
        }
    }
}
