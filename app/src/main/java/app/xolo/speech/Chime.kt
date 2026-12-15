package app.xolo.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.xolo.debug.XoloLog
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Two tiny sounds, made in code (no sound files):
 * a rising "bloop" when Xolo starts listening, a falling one when it stops without hearing anything,
 * and a short tune for timers and alarms.
 * Separate from [Speaker], so playing them does not mute the microphone.
 */
class Chime {
    private val up: AudioTrack? = build(floatArrayOf(660f, 990f))
    private val down: AudioTrack? = build(floatArrayOf(880f, 587f))
    // A cheerful little tune for timers, alarms and reminders (about 1 s).
    // Played as an alarm sound, so silent/vibrate mode does not mute it (like an alarm clock app).
    private val ring: AudioTrack? = build(floatArrayOf(784f, 988f, 1175f, 1568f, 0f, 1175f, 1568f, 0f, 784f, 988f, 1175f, 1568f), alarm = true)

    fun listening() = play(up)
    fun gaveUp() = play(down)
    fun alarm() = play(ring)

    private fun play(t: AudioTrack?) {
        t ?: return
        runCatching {
            t.stop()
            t.reloadStaticData()
            t.play()
        }.onFailure { XoloLog.w(TAG, "chime failed: ${it.message}") }
    }

    private fun build(freqs: FloatArray, alarm: Boolean = false): AudioTrack? = runCatching {
        val samples = tones(freqs)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(samples.size * 4)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        t
    }.onFailure { XoloLog.w(TAG, "could not create chime: ${it.message}") }.getOrNull()

    companion object {
        private const val TAG = "Chime"
        private const val RATE = 24_000
        private const val NOTE_MS = 75
        /** Total length of a chime, used by the ears to ignore it. */
        const val LENGTH_MS = 2 * NOTE_MS

        /** Soft notes one after the other, each with a short fade in and out (no clicks). 0 Hz = a short rest. */
        fun tones(freqs: FloatArray): FloatArray {
            val per = RATE * NOTE_MS / 1000
            val fade = RATE * 12 / 1000
            val out = FloatArray(per * freqs.size)
            for ((n, f) in freqs.withIndex()) {
                for (i in 0 until per) {
                    val env = min(1f, min(i, per - 1 - i).toFloat() / fade)
                    out[n * per + i] = 0.22f * env * sin(2.0 * PI * f * i / RATE).toFloat()
                }
            }
            return out
        }
    }
}
