package me.winterkind.multitool

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import me.winterkind.multitool.clock.ClockScreen
import me.winterkind.multitool.clock.ClockState
import me.winterkind.multitool.clock.ClockViewModel
import me.winterkind.multitool.clock.SntpResult
import me.winterkind.multitool.qr.COLOR_PRESETS
import me.winterkind.multitool.qr.QrInput
import me.winterkind.multitool.qr.QrRenderer
import me.winterkind.multitool.qr.QrScreen
import me.winterkind.multitool.qr.QrSettings
import me.winterkind.multitool.qr.QrUiState
import me.winterkind.multitool.qr.ScanState
import me.winterkind.multitool.speedtest.Phase
import me.winterkind.multitool.timegrapher.BeatResult
import me.winterkind.multitool.tricorder.SensorReadings
import me.winterkind.multitool.tricorder.TricorderMode
import me.winterkind.multitool.tricorder.TricorderScreen
import me.winterkind.multitool.tricorder.TricorderState
import me.winterkind.multitool.tricorder.modeColor
import me.winterkind.multitool.timer.IntervalPreset
import me.winterkind.multitool.timer.IntervalSchedule
import me.winterkind.multitool.timer.RunState
import me.winterkind.multitool.timer.TimerScreen
import me.winterkind.multitool.timer.TimerScreenMode
import me.winterkind.multitool.timer.TimerUiState
import me.winterkind.multitool.timer.phaseColor
import me.winterkind.multitool.tuner.GuitarTuning
import me.winterkind.multitool.tuner.TunerScreen
import me.winterkind.multitool.tuner.TunerState
import me.winterkind.multitool.tuner.TuningReading
import me.winterkind.multitool.timegrapher.TimegrapherScreen
import me.winterkind.multitool.timegrapher.TimegrapherState
import me.winterkind.multitool.timegrapher.TracePoint
import me.winterkind.multitool.speedtest.PingResult
import me.winterkind.multitool.speedtest.SpeedtestScreen
import me.winterkind.multitool.speedtest.SpeedtestState
import me.winterkind.multitool.speedtest.SpeedtestViewModel
import me.winterkind.multitool.wifi.Band
import me.winterkind.multitool.wifi.IeParser
import me.winterkind.multitool.wifi.IeParserTest
import me.winterkind.multitool.wifi.WifiDetailScreen
import me.winterkind.multitool.wifi.WifiNetwork
import me.winterkind.multitool.wifi.bandColor
import me.winterkind.multitool.wifi.WifiScreen
import me.winterkind.multitool.wifi.WifiState
import org.junit.Rule
import org.junit.Test

/** Renders the screens with fixed sample data (run: ./gradlew recordPaparazziDebug). */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, showSystemUi = false)

    @Test
    fun speedtest() = paparazzi.snapshot {
        LcarsFrame(Section.SPEEDTEST, {}, 0, false) {
            SpeedtestScreen(
                SpeedtestViewModel(),
                SpeedtestState(
                    phase = Phase.UPLOAD, progress = 0.6f, liveMbps = 38.4,
                    pingSamples = listOf(21.0, 19.5, 22.3, 20.1, 25.0, 19.9, 20.4, 21.7, 20.0, 19.8, 23.1, 20.6),
                    ping = PingResult(20.5, 1.8), downloadMbps = 247.3,
                ),
            )
        }
    }

    @Test
    fun wifi() = paparazzi.snapshot {
        val nets = listOf(
            WifiNetwork("Intrepid-Bridge", "aa:bb:cc:00:11:22", -48, 5500, 100, Band.B5, 80, "WPA3", "Wi-Fi 6"),
            WifiNetwork("FRITZ!Box 7590", "aa:bb:cc:00:11:23", -61, 2437, 6, Band.B24, 20, "WPA2", "Wi-Fi 4"),
            WifiNetwork("Holodeck", "aa:bb:cc:00:11:24", -70, 6115, 33, Band.B6, 160, "WPA3", "Wi-Fi 6E"),
            WifiNetwork("‹verborgen›", "aa:bb:cc:00:11:25", -84, 2462, 11, Band.B24, 40, "Offen", null),
        )
        WithFakeResultRegistry {
        LcarsFrame(Section.WIFI, {}, 0, false) {
            WifiScreen(
                WifiState(networks = nets, band = Band.ALL, lastScanMs = 1_700_000_000_000),
                {}, {}, {}, permissionCheck = { true },
            )
        }
        }
    }

    @Test
    fun wifiDetail() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(screenHeight = 4200))
        paparazzi.snapshot {
            val ie = IeParser.parse(IeParserTest().sampleIes())
            val n = WifiNetwork(
                "Intrepid-Bridge", "38:10:d5:12:34:56", -52, 5500, 100, Band.B5, 80, "WPA2/WPA3", "Wi-Fi 6",
                centerFreq0 = 5530, capabilities = "[WPA2-PSK-CCMP][RSN-PSK+SAE-CCMP][ESS][WPS][MFPC]",
                lastSeenMs = 1_700_000_000_000, ie = ie,
            )
            val neighbour = WifiNetwork("Nachbar", "aa:00:00:00:00:02", -71, 5540, 108, Band.B5, 20, "WPA2", "Wi-Fi 5")
            LcarsFrame(Section.WIFI, {}, 0, false, accent = bandColor(n.band), code = "02-Ziel") {
                WifiDetailScreen(n, listOf(n, neighbour), inRange = true, scanning = false, onBack = {}, onScan = {}, animate = false)
            }
        }
    }

    @Test
    fun timegrapher() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(screenHeight = 3000))
        paparazzi.snapshot {
            // Synthetic trace: +7.5 s/d, 0.6 ms beat error, slight noise
            val period = 0.125
            val trace = (0 until 240).map { k ->
                val t = k * period
                val dev = t * 7.5 / 86400 * 1000 + (if (k % 2 == 0) 0.3 else -0.3) + kotlin.math.sin(k * 1.7) * 0.05
                TracePoint(t, dev, k % 2 == 0)
            }
            val result = BeatResult(28800, 7.5, 0.6, 236, 0.98, 0.08, trace)
            WithFakeResultRegistry {
            LcarsFrame(Section.TIMEGRAPHER, {}, 0, false) {
                TimegrapherScreen(
                    TimegrapherState(running = true, detectedBph = 28800, level = 0.55f, elapsedSec = 31.0, ticksHeard = 236, result = result, rawSource = true),
                    onToggle = {}, onCycleBph = {}, permissionCheck = { true },
                )
            }
            }
        }
    }

    private fun tunerShot(reading: TuningReading?, tuned: Set<Int>) = paparazzi.snapshot {
        WithFakeResultRegistry {
            LcarsFrame(Section.TUNER, {}, 0, false) {
                TunerScreen(
                    TunerState(running = true, level = 0.6f, reading = reading, live = reading != null, tuned = tuned),
                    onStart = {}, onToggle = {}, onReset = {}, permissionCheck = { true }, autoStart = false,
                )
            }
        }
    }

    @Test
    fun tunerTooLow() {
        val a = GuitarTuning.STANDARD[1]
        tunerShot(TuningReading(a, a.frequency * 0.99, -17.4), setOf(6))
    }

    @Test
    fun tunerInTune() {
        val g = GuitarTuning.STANDARD[3]
        tunerShot(TuningReading(g, g.frequency * 1.0005, 0.9), setOf(6, 5, 4, 3))
    }

    private val timerPresets = IntervalPreset.DEFAULTS + IntervalPreset(4, "Morgendehnen Rücken", 30, 12, 45, 15)

    @Test
    fun timerList() = paparazzi.snapshot {
        LcarsFrame(Section.TIMER, {}, 0, false) {
            TimerScreen(TimerUiState(presets = timerPresets), {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun timerEditor() = paparazzi.snapshot {
        LcarsFrame(Section.TIMER, {}, 0, false) {
            TimerScreen(
                TimerUiState(presets = timerPresets, mode = TimerScreenMode.EDIT, draft = timerPresets[3]),
                {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
            )
        }
    }

    @Test
    fun timerRunning() = paparazzi.snapshot {
        val p = IntervalPreset.DEFAULTS[0]
        val elapsed = 10_000L + 30_000 * 2 + 7_400 // round 3, 12.6 s left
        val run = RunState(p, IntervalSchedule(p).positionAt(elapsed), elapsed, paused = false, finished = false)
        LcarsFrame(Section.TIMER, {}, 0, false, accent = phaseColor(run.position.phase)) {
            TimerScreen(TimerUiState(presets = timerPresets, mode = TimerScreenMode.RUN, run = run), {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun qrGenerator() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(screenHeight = 2400))
        paparazzi.snapshot {
            val s = QrSettings(data = "www.winterkind.me").applyPreset(COLOR_PRESETS[7])
            val text = QrInput.encode(s.data).value
            val preview = QrRenderer.bitmap(text, s, 720, null)
            WithFakeResultRegistry {
                LcarsFrame(Section.QR, {}, 0, false) {
                    QrScreen(QrUiState(settings = s, preview = preview, scan = ScanState.OK), {}, {}, {}, {}, {}, {}, {})
                }
            }
        }
    }

    private fun tricorderShot(mode: TricorderMode, t: Float) = paparazzi.snapshot {
        LcarsFrame(Section.TRICORDER, {}, 0, false, accent = modeColor(mode)) {
            TricorderScreen(
                TricorderState(active = true, mode = mode, sensors = SensorReadings(magneticUt = 47.3f, lightLux = 312f, pressureHpa = 1008.6f, motion = 0.12f)),
                onToggle = {}, onMode = {}, fixedTime = t,
            )
        }
    }

    @Test
    fun tricorderGeo() = tricorderShot(TricorderMode.GEO, 3.1f)

    @Test
    fun tricorderBio() = tricorderShot(TricorderMode.BIO, 5.4f)

    @Test
    fun clock() = paparazzi.snapshot {
        val r = SntpResult("ptbtime1.ptb.de", "192.53.103.108", 1234, 18, 1, "PTB")
        val state = ClockState(offsetMs = 1234, synced = true, last = r, lastSyncWallMs = 1_700_000_000_000,
            samples = listOf(r, r.copy(server = "ptbtime2.ptb.de", offsetMs = 1236, roundTripMs = 21)))
        LcarsFrame(Section.CLOCK, {}, state.offsetMs, true) { ClockScreen(ClockViewModel(), state) }
    }

    /** Narrow phone (360 dp): clock and button label must stay on one line. */
    @Test
    fun clockNarrow() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5)
        paparazzi.snapshot {
            LcarsFrame(Section.CLOCK, {}, 0, false) { ClockScreen(ClockViewModel(), ClockState()) }
        }
    }
}

/** Permission launchers need an ActivityResultRegistryOwner, which Paparazzi does not provide. */
@androidx.compose.runtime.Composable
private fun WithFakeResultRegistry(content: @androidx.compose.runtime.Composable () -> Unit) {
    val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) = Unit
        }
    }
    CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { content() }
}
