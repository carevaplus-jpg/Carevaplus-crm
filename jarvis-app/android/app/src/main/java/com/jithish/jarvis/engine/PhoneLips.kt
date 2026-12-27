package com.jithish.jarvis.engine

import android.media.AudioFormat
import android.os.SystemClock
import com.jithish.jarvis.persona.LipTrack
import com.jithish.jarvis.persona.Lips
import com.jithish.jarvis.persona.Mouth
import java.util.concurrent.ConcurrentHashMap

/**
 * 4.0.0: the mouth for Android's own voices, on the phone and on the TV. The voice hands over its sound while it
 * makes it and says when each sentence starts to be heard; a voice that hands over nothing gets a mouth read from the letters.
 */
class PhoneLips(private val lips: LipTrack) {
    private class One(val words: String) { var reads: Lips? = null; val list = ArrayList<Mouth>(); var heard = false }
    private val all = ConcurrentHashMap<String, One>()
    fun words(id: String, text: String) { if (all.size > 40) all.clear(); all[id] = One(text) }
    fun begin(id: String?, rate: Int, format: Int, channels: Int) { val o = all[id ?: return] ?: return; if (format == AudioFormat.ENCODING_PCM_16BIT && channels == 1 && rate >= 8000) o.reads = Lips(rate) }
    @Synchronized fun sound(id: String?, b: ByteArray?) { val o = all[id ?: return] ?: return; val r = o.reads ?: return; if (b == null || b.size < 2) return
        val more = ArrayList<Mouth>(); r.hear(ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 255)).toShort() }) { more += it }; if (o.heard) lips.grow(o.list, more) else o.list += more }
    @Synchronized fun start(id: String?) { val o = all[id ?: return] ?: return; if (o.heard) return; o.heard = true; val at = SystemClock.uptimeMillis() + LipTrack.EAR
        if (o.reads != null) lips.put(at, o.list, o.words) else lips.put(at, LipTrack.spell(o.words), o.words); if (all.size > 12) all.keys.minByOrNull { it.drop(1).toLongOrNull() ?: 0 }?.let { if (it != id) all.remove(it) } }
    fun stop() { all.clear() }
}
