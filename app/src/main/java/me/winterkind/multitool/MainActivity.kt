package me.winterkind.multitool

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
import me.winterkind.multitool.timegrapher.TimegrapherScreen
import me.winterkind.multitool.timegrapher.TimegrapherViewModel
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
}

class MainActivity : ComponentActivity() {
    private val clockVm: ClockViewModel by viewModels()
    private val speedVm: SpeedtestViewModel by viewModels()
    private val wifiVm: WifiViewModel by viewModels()
    private val timegrapherVm: TimegrapherViewModel by viewModels()
    private val tunerVm: TunerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Keep the display on while the app is visible; the flag only applies to this window,
        // so the phone sleeps normally as soon as the app goes to the background.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { App() }
    }

    override fun onStop() {
        super.onStop()
        // Never keep the microphone open in the background.
        timegrapherVm.stop()
        tunerVm.stop()
    }

    @Composable
    private fun App() {
        var section by rememberSaveable { mutableStateOf(Section.SPEEDTEST) }
        val clock by clockVm.state.collectAsStateWithLifecycle()
        val wifi by wifiVm.state.collectAsStateWithLifecycle()
        val wifiDetail = section == Section.WIFI && wifi.selected != null
        BackHandler(section != Section.SPEEDTEST) {
            if (wifiDetail) wifiVm.closeDetail() else {
                timegrapherVm.stop()
                tunerVm.stop()
                section = Section.SPEEDTEST
            }
        }

        LcarsFrame(
            section,
            onSelect = {
                if (it == section && wifiDetail) wifiVm.closeDetail()
                if (it != Section.TIMEGRAPHER) timegrapherVm.stop() // release the microphone
                if (it != Section.TUNER) tunerVm.stop()
                section = it
            },
            offsetMs = clock.offsetMs,
            synced = clock.synced,
            accent = wifi.selected?.takeIf { wifiDetail }?.let { bandColor(it.band) } ?: Lcars.Orange,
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
            }
        }
    }
}
