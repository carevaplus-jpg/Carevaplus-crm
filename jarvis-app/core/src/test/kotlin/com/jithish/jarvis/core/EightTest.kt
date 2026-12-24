package com.jithish.jarvis.core

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0.8.0: voice-first JARVIS, the OpenJarvis link, plug-in voices, announcements and files. */
class EightTest {
    @Test fun openJarvisAddresses() {
        assertEquals("http://192.168.1.20:8000/v1", OpenJarvisLink.baseUrl("192.168.1.20"))
        assertEquals("http://192.168.1.20:9000/v1", OpenJarvisLink.baseUrl("http://192.168.1.20:9000/"))
        assertEquals("http://100.101.5.6:8000/v1", OpenJarvisLink.baseUrl("100.101.5.6"))
        assertEquals("http://my-pc.tail1234.ts.net:8000/v1", OpenJarvisLink.baseUrl("my-pc.tail1234.ts.net"))
        assertEquals("https://jarvis.example.com/v1", OpenJarvisLink.baseUrl("jarvis.example.com"))
        assertEquals("https://jarvis.example.com/v1", OpenJarvisLink.baseUrl("https://jarvis.example.com/v1"))
        // Plain http over the internet is refused.
        assertNull(OpenJarvisLink.baseUrl("http://jarvis.example.com"))
        assertNull(OpenJarvisLink.baseUrl("user@192.168.1.2"))
        assertNull(OpenJarvisLink.baseUrl(""))
        assertNull(OpenJarvisLink.baseUrl("192.168.1.2:99999"))
    }

    @Test fun openJarvisModels() {
        val json = """{"object":"list","data":[{"id":"qwen3:8b","owned_by":"ollama"},{"id":"llama3.2","owned_by":"ollama"}]}"""
        assertEquals(listOf("qwen3:8b", "llama3.2"), OpenJarvisLink.models(json))
        assertEquals(emptyList(), OpenJarvisLink.models("not json"))
        assertTrue(OpenJarvisLink.describe(200, listOf("qwen3:8b")).contains("qwen3:8b"))
        assertTrue(OpenJarvisLink.describe(-1, emptyList()).contains("same Wi-Fi"))
    }

    @Test fun elevenLabsRequest() {
        val r = assertNotNull(CloudVoices.eleven("Good evening, sir.", "abcDEF123", "key-1"))
        assertTrue(r.url.contains("/text-to-speech/abcDEF123/stream"))
        assertTrue(r.url.contains("pcm_22050"))
        assertEquals("key-1", r.headers["xi-api-key"])
        assertEquals(JsonPrimitive(CloudVoices.ELEVEN_FAST_MODEL), r.body["model_id"])
        assertEquals(22050, r.sampleRate)
        assertNull(CloudVoices.eleven("Hi", "bad/id", "k"))
        assertNull(CloudVoices.eleven("Hi", "abc", ""))
    }

    @Test fun voiceServerRequest() {
        val r = assertNotNull(CloudVoices.server("Hello", "192.168.1.20:8880", "bm_george", ""))
        assertEquals("http://192.168.1.20:8880/v1/audio/speech", r.url)
        assertEquals(JsonPrimitive("pcm"), r.body["response_format"])
        assertTrue(r.headers.isEmpty())
        assertNull(CloudVoices.server("Hello", "http://example.com", "v", ""))
    }

    @Test fun voiceEngineIds() {
        assertEquals(VoiceEngine.ELEVENLABS, VoiceEngine.of("elevenlabs"))
        assertEquals(VoiceEngine.NEURAL, VoiceEngine.of("nonsense"))
    }

    @Test fun eagerFirstPieceStartsSpeechSooner() {
        val c = SentenceChunker(eagerFirst = true)
        val got = c.push("Right away, sir, the weather in Chennai is 31 degrees")
        // "Right away," and "Right away, sir," are too short to say on their own.
        assertEquals(emptyList(), got)
        val c2 = SentenceChunker(eagerFirst = true)
        // Streamed word by word, the first clause goes out before the sentence ends.
        assertEquals(listOf("Your first meeting is at ten,"), c2.push("Your first meeting is at ten, with"))
        assertEquals(listOf("with Priya from the clinic."), c2.push(" Priya from the clinic. "))
        // After the first piece, only whole sentences.
        assertEquals(emptyList(), c2.push("Then lunch, and "))
        val plain = SentenceChunker()
        assertEquals(emptyList(), plain.push("Your first meeting is at ten, with Priya"))
    }

    @Test fun voiceFirstPrompt() {
        val j = Jarvis(
            brain = Brain({ _, _, _ -> TransportResult.Fail(-1, "x") }, { emptyList() }),
            tools = ToolRunner { "" },
            memory = { MemoryStore() },
            privacy = { PrivacyFilter() },
            persona = { Persona(voiceFirst = true) },
        )
        val p = j.systemPrompt("what's the time")
        assertTrue(p.contains("You are heard, not read"))
        assertFalse(p.contains("usually one to three sentences"))
    }

    @Test fun quickTurns() {
        assertEquals(900L to 700L, VoiceFirst.silenceMillis(quick = true, shortAnswer = false))
        assertEquals(1400L to 1100L, VoiceFirst.silenceMillis(quick = false, shortAnswer = false))
        assertTrue(VoiceFirst.quickLines("sir").contains("Yes, sir?"))
    }

    @Test fun announcesMessagesAndCalls() {
        val wa = Incoming("WhatsApp", "com.whatsapp", "Ravi", "Are you free at 6?")
        assertEquals("Sir, a WhatsApp from Ravi.", Announcer.line(wa, "sir", readText = false, unlocked = true))
        assertEquals("Sir, a WhatsApp from Ravi. They say: Are you free at 6?", Announcer.line(wa, "sir", readText = true, unlocked = true))
        // Locked: only who it's from.
        assertEquals("Sir, a WhatsApp from Ravi.", Announcer.line(wa, "sir", readText = true, unlocked = false))
        // Codes are never read out; bank apps are never announced.
        val otp = Incoming("Messages", "com.google.android.apps.messaging", "VM-HDFCBK", "Your OTP is 482913")
        assertEquals("Sir, a Messages from VM-HDFCBK.", Announcer.line(otp, "sir", readText = true, unlocked = true))
        assertNull(Announcer.line(Incoming("HDFC Bank", "com.snapwork.hdfc", "Debit", "Rs 500 debited"), "sir", true, true))
        val call = Incoming("Phone", "com.google.android.dialer", "Priya", "Incoming call", category = "call")
        assertEquals("Sir, Priya is calling.", Announcer.line(call, "sir", false, false))
        assertNull(Announcer.line(Incoming("WhatsApp", "com.whatsapp", "WhatsApp", "5 new messages"), "sir", false, true))
        assertNull(Announcer.line(Incoming("Maps", "com.google.android.apps.maps", "Head north", "200 m"), "sir", false, true))
        assertEquals("Sir, 2 new messages. The latest: a WhatsApp from Asha.", Announcer.batch(listOf("Sir, a WhatsApp from Ravi.", "Sir, a WhatsApp from Asha."), "sir"))
    }

    @Test fun findsFiles() {
        val now = 1_800_000_000_000L
        val files = listOf(
            PhoneFile("Holiday invoice December.pdf", "/Download/a.pdf", 1, now - 86_400_000L, "application/pdf"),
            PhoneFile("holiday label.png", "/Pictures/b.png", 1, now - 3 * 86_400_000L, "image/png"),
            PhoneFile("notes.txt", "/Documents/notes.txt", 1, now, "text/plain"),
        )
        val r = FileFinder.rank(files, "find my Holiday invoice")
        assertEquals("Holiday invoice December.pdf", r.first().name)
        assertEquals(2, r.size)
        assertEquals(listOf("holiday label.png"), FileFinder.rank(files, "holiday", kind = "png").map { it.name })
        assertTrue(FileFinder.isText("notes.txt")); assertFalse(FileFinder.isText("a.pdf"))
        assertEquals("1. notes.txt (today); 2. Holiday invoice December.pdf (yesterday)", FileFinder.describe(listOf(files[2], files[0]), now))
    }
}

/** 0.8.0: double clap and coming home. */
class ClapTest {
    private val rate = 16_000
    private val rnd = java.util.Random(7)
    private fun noise(ms: Int, amp: Int = 250) = ShortArray(rate * ms / 1000) { (rnd.nextGaussian() * amp).toInt().toShort() }
    private fun clap(): ShortArray {
        val n = rate * 120 / 1000
        return ShortArray(n) { i ->
            val env = kotlin.math.exp(-i / (rate * 0.008))
            (rnd.nextGaussian() * 14_000 * env + rnd.nextGaussian() * 250).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
    private fun tone(ms: Int, amp: Int = 9000) = ShortArray(rate * ms / 1000) { i ->
        val rise = minOf(1.0, i / (rate * 0.05))
        (amp * rise * kotlin.math.sin(2 * Math.PI * 180 * i / rate)).toInt().toShort()
    }
    private fun run(vararg parts: ShortArray): Int {
        val d = ClapDetector(rate)
        var hits = 0
        val all = parts.fold(ShortArray(0)) { a, b -> a + b }
        // Fed in the wake service's chunk size.
        var i = 0
        while (i < all.size) { val n = minOf(1280, all.size - i); if (d.feed(all.copyOfRange(i, i + n), n)) hits++; i += n }
        return hits
    }

    @Test fun doubleClapWakes() = assertEquals(1, run(noise(1000), clap(), noise(250), clap(), noise(800)))
    @Test fun oneClapDoesNot() = assertEquals(0, run(noise(1000), clap(), noise(1500)))
    @Test fun clapsTooFarApartDoNot() = assertEquals(0, run(noise(1000), clap(), noise(1200), clap(), noise(800)))
    @Test fun speechLikeSoundDoesNot() = assertEquals(0, run(noise(1000), tone(300), noise(200), tone(300), noise(800)))
    @Test fun talkingBetweenClapsCancels() = assertEquals(0, run(noise(1000), clap(), tone(250), clap(), noise(800)))

    @Test fun homecoming() {
        assertTrue(Homecoming.isHomePhrase("Daddy's home"))
        assertTrue(Homecoming.isHomePhrase("jarvis I'm home"))
        assertFalse(Homecoming.isHomePhrase("open home screen"))
        val h = 3600_000L
        assertTrue(Homecoming.arrived(10 * h, 9 * h, 0))
        assertFalse(Homecoming.arrived(10 * h, 9 * h + 50 * 60_000, 0))
        assertFalse(Homecoming.arrived(10 * h, 9 * h, 8 * h))
        assertEquals(
            "Welcome home, sir. Good evening. While you were out: one missed call, and messages from Ravi and Asha. Next up: dinner with Priya at 8:30 PM. I've switched the TV on for you.",
            Homecoming.welcome(19, "sir", 1, listOf("Ravi", "Asha", "Ravi"), "dinner with Priya at 8:30 PM", tvOn = true),
        )
        assertEquals("Welcome home, sir. A late one, I see. Nothing urgent came in while you were out.", Homecoming.welcome(23, "", 0, emptyList(), null, false))
    }
}
