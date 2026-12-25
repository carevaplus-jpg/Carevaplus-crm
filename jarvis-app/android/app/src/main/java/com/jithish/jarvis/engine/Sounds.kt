package com.jithish.jarvis.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * JARVIS's own small sounds and taps, made in code (no audio files): a rising two-note chime
 * when it wakes, a soft falling note when it's done, a low double note on a problem.
 */
class Sounds(private val context: Context) {
    enum class Cue { Wake, Listen, Done, Yes, No, Error, Gesture, Step, Online }

    private val rate = 44_100
    private val cache = HashMap<Cue, ShortArray>()
    var enabled = true

    fun play(cue: Cue) {
        if (!enabled) return
        haptic(cue)
        if (cue == Cue.Gesture) return
        val pcm = cache.getOrPut(cue) { make(cue) }
        Thread {
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(pcm.size * 1000L / rate + 60)
                track.release()
            }
        }.start()
    }

    private fun make(cue: Cue): ShortArray = when (cue) {
        Cue.Wake -> notes(listOf(659.25 to 0.07, 987.77 to 0.12), 0.32)
        Cue.Listen -> notes(listOf(880.0 to 0.08), 0.22)
        Cue.Done -> notes(listOf(987.77 to 0.06, 739.99 to 0.12), 0.20)
        Cue.Yes -> notes(listOf(783.99 to 0.06, 1046.5 to 0.10), 0.26)
        Cue.No -> notes(listOf(523.25 to 0.06, 392.0 to 0.10), 0.24)
        Cue.Error -> notes(listOf(311.13 to 0.08, 0.0 to 0.04, 311.13 to 0.10), 0.26)
        Cue.Gesture -> ShortArray(0)
        // 1.3.0: the upgrade chamber: a small climb at each step, and a rising chord when the new version wakes.
        Cue.Step -> notes(listOf(587.33 to 0.05, 880.0 to 0.09), 0.18)
        Cue.Online -> notes(listOf(293.66 to 0.10, 440.0 to 0.10, 587.33 to 0.10, 739.99 to 0.12, 880.0 to 0.12, 1174.66 to 0.34), 0.26)
    }

    /** Sine notes with a soft attack and decay, plus a quiet octave for shimmer. */
    private fun notes(list: List<Pair<Double, Double>>, volume: Double): ShortArray {
        val out = ArrayList<Short>()
        for ((f, secs) in list) {
            val n = (secs * rate).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / rate
                val env = (1 - exp(-t * 180)) * exp(-t * 14)
                val s = if (f == 0.0) 0.0 else (sin(2 * PI * f * t) + 0.25 * sin(4 * PI * f * t)) * env * volume
                out += (s * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        // Short tail so the last note fades out instead of clicking.
        repeat(rate / 40) { out += 0 }
        return out.toShortArray()
    }

    private fun haptic(cue: Cue) {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            val effect = when (cue) {
                Cue.Wake -> VibrationEffect.createWaveform(longArrayOf(0, 18, 60, 28), intArrayOf(0, 90, 0, 160), -1)
                Cue.Yes, Cue.Gesture, Cue.Step -> if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK) else VibrationEffect.createOneShot(15, 80)
                Cue.Error, Cue.No -> VibrationEffect.createWaveform(longArrayOf(0, 30, 50, 30), intArrayOf(0, 120, 0, 120), -1)
                Cue.Online -> VibrationEffect.createWaveform(longArrayOf(0, 40, 50, 60, 50, 140), intArrayOf(0, 50, 0, 110, 0, 220), -1)
                else -> return
            }
            v.vibrate(effect)
        }
    }
}
