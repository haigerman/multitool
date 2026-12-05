package me.winterkind.multitool.timer

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Short computer-console style signals, synthesised in code (no recorded samples): soft sine
 * chirps with a touch of the 2nd and 3rd harmonic, quick attack and smooth decay, in the spirit
 * of a starship's bridge console.
 */
object SoundFx {
    const val RATE = 44_100

    enum class Cue { COUNTDOWN, WORK, REST, WARMUP, DONE }

    /** One tone: start/end frequency (glide), duration, gap after it, relative volume. */
    private data class Tone(val f0: Double, val f1: Double, val ms: Int, val gapMs: Int = 0, val vol: Double = 1.0)

    private val recipes = mapOf(
        // short soft blip, last three seconds of a phase
        Cue.COUNTDOWN to listOf(Tone(1046.5, 1046.5, 80, vol = 0.85)),
        // go: rising two-tone acknowledge chirp
        Cue.WORK to listOf(Tone(1318.5, 1318.5, 75, 25), Tone(1760.0, 1975.5, 150)),
        // pause: falling two-tone chirp
        Cue.REST to listOf(Tone(1568.0, 1568.0, 75, 25), Tone(1046.5, 932.3, 160, vol = 0.85)),
        // warm-up: gentle upward sweep
        Cue.WARMUP to listOf(Tone(660.0, 1320.0, 220, vol = 0.7)),
        // done: ascending triad chirp and a long shimmering top note
        Cue.DONE to listOf(
            Tone(1046.5, 1046.5, 90, 30), Tone(1318.5, 1318.5, 90, 30),
            Tone(1568.0, 1568.0, 90, 30), Tone(2093.0, 2093.0, 420, vol = 0.9),
        ),
    )

    /** Renders a cue as 16-bit mono PCM. */
    fun render(cue: Cue): ShortArray {
        val tones = recipes.getValue(cue)
        val total = tones.sumOf { (it.ms + it.gapMs) * RATE / 1000 }
        val out = ShortArray(total)
        var pos = 0
        for (t in tones) {
            val n = t.ms * RATE / 1000
            var phase = 0.0
            for (i in 0 until n) {
                val x = i.toDouble() / n
                val f = t.f0 + (t.f1 - t.f0) * x
                phase += 2 * PI * f / RATE
                val attack = min(1.0, i / (0.004 * RATE))
                val decay = exp(-3.0 * x)
                val wave = sin(phase) + 0.18 * sin(2 * phase) + 0.06 * sin(3 * phase)
                val v = 0.5 * t.vol * attack * decay * wave
                out[pos + i] = (v * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            }
            pos += n + t.gapMs * RATE / 1000
        }
        return out
    }

    private val cache = HashMap<Cue, ShortArray>()

    fun play(cue: Cue) {
        val pcm = synchronized(cache) { cache.getOrPut(cue) { render(cue) } }
        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA) // volume keys control it during training
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setNotificationMarkerPosition(pcm.size - 1)
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(t: AudioTrack) { t.release() }
                override fun onPeriodicNotification(t: AudioTrack) = Unit
            })
            track.play()
        }
    }
}
