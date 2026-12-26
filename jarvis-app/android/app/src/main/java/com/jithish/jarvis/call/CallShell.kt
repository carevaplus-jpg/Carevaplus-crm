package com.jithish.jarvis.call

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Log

/*
 * 3.7.0: the part that runs with the phone's shell rights, started by Shizuku. Android lets no ordinary
 * app hear or speak in a SIM call; the shell user may. Which of the ways below a phone's maker left
 * working differs from phone to phone, so all are here and the test call finds the one that works.
 */

/** The shell's own name on every request, so Android's checks find the rights that the shell has. */
private class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName() = SHELL
    override fun getOpPackageName() = SHELL
    override fun getApplicationContext(): Context = this
    override fun createPackageContext(packageName: String?, flags: Int): Context = this
    @SuppressLint("NewApi") override fun getAttributionSource(): AttributionSource = AttributionSource.Builder(2000).setPackageName(SHELL).build()
    companion object { const val SHELL = "com.android.shell" }
}

@SuppressLint("MissingPermission", "NewApi", "PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
class CallShellService(base: Context) : ICallShell.Stub() {
    private val context = ShellContext(base)
    private val audio: AudioManager = runCatching { AudioManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context) }.getOrNull() ?: base.getSystemService(AudioManager::class.java)
    private var ear: AudioRecord? = null
    private var mouth: AudioTrack? = null
    private var chunk = ByteArray(0)
    private var given = 0L
    private var modeBefore = -1

    override fun destroy() { close(); System.exit(0) }

    private fun line() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }

    override fun facts(): String {
        val redirect = runCatching { AudioManager::class.java.getMethod("isPstnCallAudioInterceptable").invoke(audio) == true }.getOrDefault(false)
        return "sdk ${Build.VERSION.SDK_INT}, line ${if (line() != null) "there" else "missing"}, redirect ${if (redirect) "offered" else "not offered"}, mode ${audio.mode}, uid ${android.os.Process.myUid()}"
    }

    @Synchronized override fun open(hear: Int, speak: Int): String {
        shut()
        return try {
            if (speak == CallWay.SPEAK_REDIRECT_MODE) runCatching { modeBefore = audio.mode; audio.mode = MODE_CALL_REDIRECT }
            val e = RATES.firstNotNullOfOrNull { r -> runCatching { ear(hear, r) }.onFailure { Log.w(TAG, "hear $hear at $r: ${it.message}") }.getOrNull() } ?: return "no: can't hear the line".also { shut() }
            ear = e; chunk = ByteArray(e.sampleRate / 50 * 2)
            val m = RATES.firstNotNullOfOrNull { r -> runCatching { mouth(speak, r) }.onFailure { Log.w(TAG, "speak $speak at $r: ${it.message}") }.getOrNull() } ?: return "no: can't speak on the line".also { shut() }
            mouth = m; given = 0
            Log.i(TAG, "line open: hear $hear at ${e.sampleRate}, speak $speak at ${m.sampleRate}, to ${m.routedDevice?.type}")
            "${e.sampleRate},${m.sampleRate}"
        } catch (t: Throwable) { shut(); "no: ${t.message ?: t.javaClass.simpleName}" }
    }

    private fun ear(way: Int, rate: Int): AudioRecord {
        val format = AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val size = maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 5 * 2)
        val b = AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(size)
        if (Build.VERSION.SDK_INT >= 31) b.setContext(context)
        when (way) {
            CallWay.HEAR_REDIRECT -> {
                val a = AudioAttributes.Builder().also { AudioAttributes.Builder::class.java.getMethod("setInternalCapturePreset", Int::class.java).invoke(it, MediaRecorder.AudioSource.VOICE_DOWNLINK) }.build()
                AudioRecord.Builder::class.java.getMethod("setAudioAttributes", AudioAttributes::class.java).invoke(b, a)
                AudioRecord.Builder::class.java.getMethod("setCallRedirectionMode", Int::class.java).invoke(b, PSTN)
            }
            CallWay.HEAR_BOTH -> b.setAudioSource(MediaRecorder.AudioSource.VOICE_CALL)
            else -> b.setAudioSource(MediaRecorder.AudioSource.VOICE_DOWNLINK)
        }
        val r = b.build(); if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); throw IllegalStateException("not ready") }
        r.startRecording(); if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); throw IllegalStateException("not recording") }
        return r
    }

    private fun mouth(way: Int, rate: Int): AudioTrack {
        val format = AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val size = maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 5 * 2)
        val a = AudioAttributes.Builder()
        when (way) {
            CallWay.SPEAK_VOICE -> a.setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            CallWay.SPEAK_REDIRECT, CallWay.SPEAK_REDIRECT_MODE -> { AudioAttributes.Builder::class.java.getMethod("setSystemUsage", Int::class.java).invoke(a, USAGE_CALL_ASSISTANT); a.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH) }
            else -> a.setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        }
        val b = AudioTrack.Builder().setAudioAttributes(a.build()).setAudioFormat(format).setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= 34) runCatching { b.setContext(context) }
        val redirect = way == CallWay.SPEAK_REDIRECT || way == CallWay.SPEAK_REDIRECT_MODE
        if (redirect) AudioTrack.Builder::class.java.getMethod("setCallRedirectionMode", Int::class.java).invoke(b, PSTN)
        val t = b.build(); if (t.state != AudioTrack.STATE_INITIALIZED) { t.release(); throw IllegalStateException("not ready") }
        // Never out of the phone's own speaker: without the line itself there's nobody to speak to.
        if (!redirect) { val to = line(); if (to == null || !t.setPreferredDevice(to)) { t.release(); throw IllegalStateException("no line to speak on") } }
        t.setVolume(1f); t.play(); return t
    }

    override fun hear(): ByteArray {
        val e = ear ?: return ByteArray(0); val b = ByteArray(chunk.size); var at = 0
        while (at < b.size) { val n = runCatching { e.read(b, at, b.size - at) }.getOrDefault(-1); if (n <= 0) return ByteArray(0); at += n }
        return b
    }

    override fun say(pcm: ByteArray): Int { val m = mouth ?: return -1; var at = 0
        while (at < pcm.size) { val n = runCatching { m.write(pcm, at, pcm.size - at) }.getOrDefault(-1); if (n <= 0) break; at += n; given += n / 2 }
        return at }

    override fun left(): Int { val m = mouth ?: return 0; val heard = runCatching { m.playbackHeadPosition.toLong() and 0xffffffffL }.getOrDefault(given); return ((given - heard).coerceAtLeast(0) * 1000 / m.sampleRate).toInt() }
    override fun hush() { mouth?.let { runCatching { it.pause(); it.flush(); given = it.playbackHeadPosition.toLong() and 0xffffffffL; it.play() } } }

    private fun shut() { ear?.let { runCatching { it.stop() }; it.release() }; ear = null; mouth?.let { runCatching { it.pause(); it.flush() }; it.release() }; mouth = null
        if (modeBefore >= 0) { runCatching { audio.mode = modeBefore }; modeBefore = -1 } }
    @Synchronized override fun close() { shut(); if (muted) quiet(false) }

    @Volatile private var muted = false
    override fun quiet(on: Boolean): Boolean = runCatching { audio.isMicrophoneMute = on; muted = on; audio.isMicrophoneMute == on }.getOrDefault(false)

    override fun press(key: Int): Boolean = (key == 5 || key == 6) && runCatching { ProcessBuilder("input", "keyevent", "$key").start().waitFor() == 0 }.getOrDefault(false)

    companion object {
        private const val TAG = "JarvisCall"; private const val PSTN = 1; private const val USAGE_CALL_ASSISTANT = 17; private const val MODE_CALL_REDIRECT = 5
        private val RATES = listOf(16_000, 48_000, 8_000)
    }
}

/** The ways to hear and to speak, in the order they're tried. */
object CallWay {
    const val HEAR_CALLER = 0; const val HEAR_REDIRECT = 1; const val HEAR_BOTH = 2
    const val SPEAK_LINE = 0; const val SPEAK_VOICE = 1; const val SPEAK_REDIRECT = 2; const val SPEAK_REDIRECT_MODE = 3
    val hears = listOf(HEAR_CALLER, HEAR_REDIRECT, HEAR_BOTH); val speaks = listOf(SPEAK_LINE, SPEAK_VOICE, SPEAK_REDIRECT, SPEAK_REDIRECT_MODE)
}
