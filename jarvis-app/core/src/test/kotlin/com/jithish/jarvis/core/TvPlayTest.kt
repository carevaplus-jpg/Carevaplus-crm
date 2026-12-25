package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.security.Principal
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 3.5.0: "play … on the TV" starts that very title. Every TV here is a stand-in. */
class TvPlayTest {
    // ---------- the pilot, with a TV that behaves in a chosen way ----------

    private class Stage(val room: Room) : TvStage {
        var at: String? = "com.google.android.apps.tv.launcherx"; var hears = true
        /** What the assistant opens when it's spoken to; null leaves things as they are. */
        var assistant: String? = null
        /** Apps that aren't on this TV. */
        var missing = setOf<String>()
        val did = mutableListOf<String>()
        override suspend fun reach(): TvDone = if (room.asleep) TvDone.NoAnswer("no") else if (room.forgot) TvDone.NotPaired("The TV has forgotten this phone.") else TvDone.Ok("")
        override suspend fun open(link: String): TvDone { did += "open $link"; val pkg = when { "youtube" in link -> "com.google.android.youtube.tv"; "netflix" in link -> "com.netflix.ninja"; "hotstar" in link -> "in.startv.hotstar"; "primevideo" in link -> "com.amazon.amazonvideo.livingroom"; "sunnxt" in link -> "com.suntv.sunnxt"; else -> null }; if (pkg != null && pkg !in missing) at = pkg; return TvDone.Ok("") }
        override suspend fun speak(sound: ByteArray): TvDone { did += "speak ${String(sound)}"; assistant?.let { at = it }; return TvDone.Ok("") }
        override fun hearsVoice() = hears
        override fun front() = at
        override suspend fun act(action: String, value: String): TvDone { did += "$action $value".trim(); return TvDone.Ok("Done.") }
    }

    private class Room(var spot: TvSpot = TvSpot("10.0.0.5", "BRAVIA", simpleIp = true, googlePin = "ab"), var on: Boolean = true) : TvHome {
        var asleep = false; var forgot = false; var hushed = 0; var phone: TvPhone? = null; var speaks = true; var why: String? = null
        val stage = Stage(this); val keys = mutableListOf<String>(); val asked = mutableListOf<TvWish>()
        var found: TvTitle? = TvTitle("https://www.youtube.com/watch?v=abcdefghijk", "Leo - Naa Ready Song | Thalapathy Vijay", "Sony Music South"); var page: TvTitle? = null
        override fun spot() = spot
        override suspend fun save(spot: TvSpot) { this.spot = spot }
        override fun network(): String? = null
        override suspend fun search() = emptyList<TvFound>()
        override suspend fun pause(ms: Long) {}
        override fun simpleIp(spot: TvSpot) = object : TvEyes {
            override suspend fun looksOn() = on; override suspend fun level() = 10; override suspend fun card(): String? = null
            override suspend fun act(action: String, value: String): TvDone { keys += "$action $value".trim(); if (action == "on") on = true; return TvDone.Ok("Done.") }
        }
        override fun google(spot: TvSpot, typing: Boolean): TvWay? = if (spot.googlePin.isBlank()) null else stage
        override suspend fun googleState(spot: TvSpot) = GoogleTvRemote.State.Ready
        override fun rest(spot: TvSpot): TvWay? = null
        override fun cast(spot: TvSpot): TvWay? = null
        override suspend fun wake(spot: TvSpot) {}
        override val titles = object : TvTitles { override val trouble get() = why; override suspend fun video(w: TvWish): TvTitle? { asked += w; return found }; override suspend fun page(w: TvWish): TvTitle? { asked += w; return page } }
        override fun playing() = phone
        override fun hushPhone() { hushed++ }
        override suspend fun voice(text: String) = if (speaks) text.toByteArray() else null
        fun play(value: String) = TvPilot(this).let { p -> runBlocking { p.run(TvOrder("watch", value)) } to p.trail }
    }

    @Test fun aSongStartsByItsExactAddress() {
        val r = Room(); val (said, trail) = r.play("Naa Ready song")
        assertTrue(said.ok); assertEquals("Playing “Leo - Naa Ready Song” by Sony Music South on your TV.", said.say)
        assertEquals(listOf("wake", "open https://www.youtube.com/watch?v=abcdefghijk"), r.stage.did)
        assertTrue(trail.any { "Found: Leo" in it } && trail.last().endsWith("Done"), "$trail")
    }

    @Test fun aTvInStandbyIsTurnedOnFirst() { val r = Room(on = false); assertTrue(r.play("Naa Ready").first.ok); assertEquals("on", r.keys.first()); assertTrue(r.stage.did.last().startsWith("open")) }

    @Test fun aPaidAppIsStartedByTheTvsOwnAssistant() {
        val r = Room().apply { stage.assistant = "com.netflix.ninja" }; val said = r.play("Stranger Things|netflix").first
        assertTrue(said.ok); assertEquals("Your TV's own assistant is starting Stranger Things in Netflix.", said.say)
        assertEquals(listOf("wake", "speak Play Stranger Things on Netflix"), r.stage.did)
    }

    @Test fun withoutTheAssistantTheTitlesPageIsOpenedAndPlayed() {
        val r = Room().apply { stage.hears = false; page = TvTitle("https://www.netflix.com/title/80057281?source=30", "Stranger Things") }; val said = r.play("Stranger Things|netflix").first
        assertTrue(said.ok); assertTrue("pressed Play" in said.say, said.say)
        // Sent again after a cold start, because the "who's watching" page can swallow the first; OK goes over the TV's own buttons.
        assertEquals(2, r.stage.did.count { it == "open https://www.netflix.com/title/80057281?source=30" }); assertEquals(listOf("ok"), r.keys)
    }

    @Test fun nothingIsPressedWhereTheButtonCanBeRentOrBuy() {
        val r = Room().apply { stage.hears = false; page = TvTitle("https://app.primevideo.com/detail?gti=amzn1.dv.gti.aa", "Dune") }; val said = r.play("Dune|prime video").first
        assertTrue("Rent or Buy" in said.say, said.say); assertTrue(r.keys.isEmpty()); assertFalse(r.stage.did.any { it.startsWith("ok") })
    }

    @Test fun whenNothingCanStartItTheSearchIsOpenedAndSaidPlainly() {
        val r = Room().apply { stage.hears = false; found = null; why = "Today's 100 free YouTube searches are used up." }; val said = r.play("Naa Ready").first
        assertTrue("couldn't start" in said.say && "search" in said.say && "100 free" in said.say, said.say); assertTrue(r.stage.did.last().contains("results?search_query=Naa+Ready"))
        val sun = Room().apply { stage.hears = false }; val s = sun.play("Sun TV").first; assertTrue("only opened the app" in s.say && "Sun NXT" in s.say, s.say)
    }

    @Test fun aTvThatStaysPutIsNotCalledPlaying() {
        val r = Room().apply { stage.missing = setOf("com.google.android.youtube.tv") }; val said = r.play("Naa Ready").first
        assertFalse(said.ok); assertTrue("stayed on the home screen" in said.say, said.say); assertEquals(2, r.stage.did.count { it.startsWith("open") })
        // A TV that never says what's in front gets an honest word.
        val quiet = Room().apply { stage.missing = setOf("com.google.android.youtube.tv"); stage.at = null }; val q = quiet.play("Naa Ready").first; assertTrue(q.ok); assertTrue(q.say.startsWith("I've sent"), q.say)
    }

    @Test fun whatThePhonePlaysGoesOnWhereItWas() {
        val r = Room().apply { phone = TvPhone("Leo - Naa Ready", "Sony Music South", "com.google.android.youtube", 83_000) }; assertTrue(r.play("@phone").first.ok)
        assertEquals(TvWish("Leo - Naa Ready", "youtube", by = "Sony Music South", atMs = 83_000), r.asked.single()); assertEquals(1, r.hushed)
        val spotify = Room().apply { phone = TvPhone("Hukum", "Anirudh", "com.spotify.music", 60_000) }; spotify.play("@phone"); assertEquals(0, spotify.asked.single().atMs)
        val none = Room(); val said = none.play("@phone").first; assertTrue("pressed play" in said.say, said.say); assertEquals(listOf("play"), none.stage.did); assertEquals(0, none.hushed)
        // The phone goes on when the TV didn't take over.
        val lost = Room().apply { phone = TvPhone("X", app = "com.google.android.youtube"); stage.missing = setOf("com.google.android.youtube.tv") }; lost.play("@phone"); assertEquals(0, lost.hushed)
    }

    @Test fun missingPairingAndASleepingTvAreNamed() {
        assertEquals(TvNeed.PAIR, Room(TvSpot("10.0.0.5", "BRAVIA", simpleIp = true)).play("x").first.need)
        assertEquals(TvNeed.PAIR, Room().apply { forgot = true }.play("x").first.need)
        val off = Room().apply { asleep = true }.play("x").first; assertEquals(TvNeed.TURN_ON, off.need); assertFalse(off.ok)
    }

    @Test fun insideNetflixTheTvsOwnButtonsAreUsed() = runBlocking {
        val r = Room(); r.stage.at = "com.netflix.ninja"; TvPilot(r).run(TvOrder("pause")); assertEquals(listOf("pause"), r.keys); assertTrue(r.stage.did.isEmpty())
        r.stage.at = "com.google.android.youtube.tv"; TvPilot(r).run(TvOrder("pause")); assertEquals(listOf("pause"), r.stage.did)
    }

    @Test fun theTitleIsRememberedUntilSomethingElseIsOn() = runBlocking {
        val p = TvPilot(Room()); p.run(TvOrder("watch", "Naa Ready")); p.run(TvOrder("pause")); p.run(TvOrder("volume", "up")); assertEquals("Naa Ready", p.last?.on); p.run(TvOrder("off")); assertEquals("", p.last?.on)
    }

    @Test fun wishes() {
        assertEquals("youtube", TvWish.of("Sun News live").app); assertTrue(TvWish.of("Sun News live").live); assertEquals("sun nxt", TvWish.of("Sun TV").app); assertEquals("hotstar", TvWish.of("Vijay TV").app); assertEquals("hotstar", TvWish.of("Bigg Boss|jio cinema").app)
        assertTrue(TvWish.of("Leo movie").film); assertFalse(TvWish.of("Leo movie").onYouTube); assertTrue(TvWish.of("Leo movie trailer").onYouTube); assertTrue(TvWish.of("லியோ பாட்டு").onYouTube); assertFalse(TvWish.of("ரஜினி படம்").onYouTube); assertTrue(TvWish.of("Leo movie|youtube").onYouTube)
        assertEquals("Play liyo on Jio Hotstar", Shelf.spoken(TvWish("லியோ", "hotstar")).replace("liyoo", "liyo"))
    }

    // ---------- finding titles ----------

    private fun card(id: String, title: String, by: String, live: String = "none") = """{"id":{"videoId":"$id"},"snippet":{"title":"$title","channelTitle":"$by","liveBroadcastContent":"$live"}}"""

    private class Web(val answer: (RecordedRequest) -> MockResponse) { val got = CopyOnWriteArrayList<RecordedRequest>(); val server = MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { got += request; return answer(request) } }; start() }; val at = server.url("/").toString().trimEnd('/') }

    @Test fun youTubesOwnSearchPicksTheRightOne() = runBlocking {
        val web = Web { MockResponse().setBody("""{"items":[${card("upcoming001", "Naa Ready premiere", "X", "upcoming")},${card("wrongwrong1", "Top 10 dance moves", "Dancer")},${card("rightright1", "LEO - Naa Ready Song &amp; Dance | Vijay", "Sony Music South")},${card("coverrrrrr1", "Naa Ready cover", "Someone")}]}""") }
        val f = TitleFinder({ "key-1" }, { "" }, youtube = { web.at }); val t = f.video(TvWish("naa ready song"))!!
        assertEquals("https://www.youtube.com/watch?v=rightright1", t.link); assertEquals("LEO - Naa Ready Song & Dance | Vijay", t.name); assertNull(f.trouble)
        val q = web.got.single(); assertEquals("key-1", q.getHeader("X-Goog-Api-Key")); assertFalse("key-1" in q.path!!); assertTrue("type=video" in q.path!! && "regionCode=IN" in q.path!!)
        f.video(TvWish("Naa Ready song")); assertEquals(1, web.got.size) // remembered
        f.video(TvWish("Sun News live", live = true)); assertTrue("eventType=live" in web.got[1].path!!)
    }

    @Test fun aTamilTitleMatchesItsEnglishSpelling() { assertTrue(SameTitle.fits("லியோ பாட்டு", "Leo songs jukebox"), "leo"); assertTrue(SameTitle.fits("Naa Ready", "NaaReady Lyric Video"), "naa " + SameTitle.share("Naa Ready", "NaaReady Lyric Video")); assertFalse(SameTitle.fits("Hukum", "Jailer trailer")); assertFalse(SameTitle.fits("Naa Ready", "Ready Steady Go")) }

    @Test fun troublesHaveTheirRealReason() = runBlocking {
        for ((body, word) in listOf("""{"error":{"errors":[{"reason":"quotaExceeded"}]}}""" to "100 free", """{"error":{"status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}""" to "isn't switched on", """{"error":{"message":"API key not valid"}}""" to "didn't accept the key")) {
            val web = Web { MockResponse().setResponseCode(403).setBody(body) }; val f = TitleFinder({ "k" }, { "" }, youtube = { web.at }); assertNull(f.video(TvWish("x y"))); assertTrue(word in f.trouble!!, f.trouble)
        }
        val none = TitleFinder({ "" }, { "" }); assertNull(none.video(TvWish("x"))); assertTrue("YouTube key" in none.trouble!!)
    }

    private fun groq(text: String) = MockResponse().setBody("""{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(text)}}}]}""")

    @Test fun anAddressFromTheWebIsCheckedBeforeItIsPlayed() = runBlocking {
        val web = Web { r -> when {
            "/chat/completions" in r.path!! -> groq("https://www.youtube.com/watch?v=madeupmade1\nhttps://youtu.be/otherthing1\nhttps://www.youtube.com/watch?v=realrealre1")
            "madeupmade1" in r.path!! -> MockResponse().setResponseCode(404)
            "otherthing1" in r.path!! -> MockResponse().setBody("""{"title":"Cooking with Raj","author_name":"Raj"}""")
            else -> MockResponse().setBody("""{"title":"Jailer - Hukum Lyric Video","author_name":"Sun TV"}""") } }
        val f = TitleFinder({ "" }, { "g" }, site = { web.at }, web = { web.at }); val t = f.video(TvWish("Hukum"))!!
        assertEquals("https://www.youtube.com/watch?v=realrealre1", t.link); assertEquals("Sun TV", t.by)
        val bad = Web { r -> if ("/chat/" in r.path!!) groq("https://www.youtube.com/watch?v=otherthing1") else MockResponse().setBody("""{"title":"Cooking with Raj","author_name":"Raj"}""") }
        assertNull(TitleFinder({ "" }, { "g" }, site = { bad.at }, web = { bad.at }).video(TvWish("Hukum")))
    }

    @Test fun titlePagesTakeOnlyAddressesTheTvAppsOpen() = runBlocking {
        assertEquals("https://www.netflix.com/title/80057281?source=30", Shelf.page("netflix", "see https://www.netflix.com/in/title/80057281 now")); assertNull(Shelf.page("netflix", "https://www.netflix.com/browse"))
        assertEquals("https://www.hotstar.com/in/movies/leo/1271234567", Shelf.page("hotstar", "https://www.hotstar.com/in/movies/leo/1271234567?utm=x")); assertNull(Shelf.page("prime video", "https://www.primevideo.com/detail/0ABC")); assertEquals("https://app.primevideo.com/detail?gti=amzn1.dv.gti.a1-b2", Shelf.page("prime video", "https://app.primevideo.com/detail?gti=amzn1.dv.gti.a1-b2&x=1"))
        val web = Web { groq("Stranger Things\nhttps://www.netflix.com/title/80057281") }; val f = TitleFinder({ "" }, { "g" }, web = { web.at })
        assertEquals("Stranger Things", f.page(TvWish("stranger things", "netflix"))?.name); assertNull(f.page(TvWish("Dark", "netflix")))
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk&t=83s", Shelf.watch("abcdefghijk", 83_000))
    }

    @Test fun titlesAreShortWhenSpoken() { assertEquals("LEO - Naa Ready", TitleFinder.short("LEO - Naa Ready (Official Video) | Thalapathy Vijay | Anirudh")); assertEquals("Hukum", TitleFinder.short("Hukum - Lyric Video")) }

    // ---------- the real line, against a stand-in Google TV ----------

    /** A TV that already knows another phone, so it names only that phone's certificate when it asks for one. */
    private class PickyTv {
        val other = TvIdentity.create("Pixel"); val me = TvIdentity.create("BRAVIA")
        private val trust = object : javax.net.ssl.X509ExtendedTrustManager() {
            override fun getAcceptedIssuers() = arrayOf(other.cert)
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, s: java.net.Socket?) {}
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, s: java.net.Socket?) {}
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, e: javax.net.ssl.SSLEngine?) {}
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, e: javax.net.ssl.SSLEngine?) {}
        }
        val server = (me.sslContext(trust).serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { needClientAuth = true }
        val got = CopyOnWriteArrayList<String>(); val sound = java.io.ByteArrayOutputStream(); val pieces = CopyOnWriteArrayList<Int>(); @Volatile var feature = 0L; @Volatile var opensAt = 0L
        init { thread(isDaemon = true) { while (true) { val s = runCatching { server.accept() as SSLSocket }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(s) } } } } }
        private fun front(o: java.io.OutputStream, pkg: String) = Pb.send(o, Pb().msg(20, Pb().msg(1, Pb().int(1, 1).str(12, pkg)).msg(2, Pb().int(1, 1))).build())
        private fun serve(s: SSLSocket) = s.use {
            s.startHandshake(); s.session.peerCertificates.first().let { c -> got += "phone ${(c as java.security.cert.X509Certificate).subjectX500Principal.name.substringBefore('-')}" }
            val i = s.inputStream; val o = s.outputStream
            Pb.send(o, Pb().msg(1, Pb().int(1, 0x3FF).msg(2, Pb().str(1, "BRAVIA").str(2, "Sony"))).build())
            feature = Pb.parse(Pb.parse(Pb.receive(i)!!)[1]!!.first() as ByteArray)[1]!!.first() as Long
            Pb.send(o, Pb().msg(2, Pb()).build()); Pb.receive(i); Pb.send(o, Pb().msg(40, Pb().int(1, 1)).build()); front(o, "com.google.android.apps.tv.launcherx")
            while (true) {
                val m = Pb.parse(Pb.receive(i) ?: break); fun sub(f: Int) = (m[f]?.first() as? ByteArray)?.let(Pb::parse)
                sub(10)?.let { k -> got += "key ${k[1]!!.first()}"; if (k[1]!!.first() == 84L && feature and 8L != 0L) { front(o, "com.google.android.katniss"); Pb.send(o, Pb().msg(30, Pb().int(1, 5).str(2, "com.google.android.katniss")).build()) } }
                sub(30)?.let { got += "listening ${it[1]!!.first()}" }
                sub(31)?.let { val b = it[2]!!.first() as ByteArray; pieces += b.size; sound.write(b) }
                sub(32)?.let { got += "heard"; front(o, "com.netflix.ninja") }
                sub(90)?.let { got += "link ${String(it[1]!!.first() as ByteArray)}"; opensAt = System.nanoTime(); front(o, "com.google.android.youtube.tv") }
            }
        }
    }

    @Test fun ourCertificateIsShownEvenWhenTheTvNamesAnotherPhone() {
        val tv = PickyTv(); val id = TvIdentity.create(); assertTrue(id.full); assertEquals(listOf(listOf(2, id.cert.subjectX500Principal.name.removePrefix("CN="))), id.cert.subjectAlternativeNames.map { it.toList() })
        assertTrue(TvIdentity.load(id.save())!!.full)
        assertEquals(GoogleTvRemote.State.Ready, GoogleTvRemote("127.0.0.1", id, null, tv.server.localPort).state()); assertEquals(listOf("phone CN=JARVIS"), tv.got.toList())
    }

    @Test fun theLineOpensAddressesSpeaksAndSaysWhatIsInFront() = runBlocking {
        val tv = PickyTv(); val r = GoogleTvRemote("127.0.0.1", TvIdentity.create(), null, tv.server.localPort, typing = true)
        assertTrue(r.reach() is TvDone.Ok); assertTrue(r.hearsVoice()); assertEquals("com.google.android.apps.tv.launcherx", r.front())
        val t0 = System.nanoTime(); r.open("https://www.youtube.com/watch?v=abcdefghijk"); while (r.front() != "com.google.android.youtube.tv") Thread.sleep(2); val ms = (System.nanoTime() - t0) / 1_000_000
        println("open to front, over an open line: $ms ms"); assertTrue(ms < 500, "$ms")
        val words = ByteArray(30_000) { (it % 100).toByte() }; assertTrue(r.speak(words) is TvDone.Ok); Thread.sleep(300)
        assertEquals("com.netflix.ninja", r.front()); assertTrue(tv.pieces.all { it == GoogleTv.PIECE }, "${tv.pieces}"); assertTrue(tv.sound.toByteArray().copyOf(30_000).contentEquals(words)); assertTrue("listening 5" in tv.got && "heard" in tv.got)
        // The plain line never asks for the microphone or the keyboard.
        val plain = GoogleTvRemote("127.0.0.1", TvIdentity.create(), null, tv.server.localPort); plain.reach(); assertEquals(GoogleTv.FEATURES, tv.feature); assertFalse(plain.hearsVoice()); assertTrue(plain.speak(words) is TvDone.Cant)
        plain.run("play"); plain.run("pause"); Thread.sleep(200); assertTrue("key 126" in tv.got && "key 127" in tv.got)
    }

    @Test fun soundIsMadeRightForTheTv() {
        val rate = 24_000; val n = rate; val data = ByteArray(n * 2); for (k in 0 until n) { val v = (kotlin.math.sin(2 * Math.PI * 440 * k / rate) * 12000).toInt(); data[k * 2] = v.toByte(); data[k * 2 + 1] = (v shr 8).toByte() }
        fun le(v: Int, b: Int) = ByteArray(b) { (v shr (8 * it)).toByte() }
        fun wav(len: Int) = "RIFF".toByteArray() + le(36 + data.size, 4) + "WAVEfmt ".toByteArray() + le(16, 4) + le(1, 2) + le(1, 2) + le(rate, 4) + le(rate * 2, 4) + le(2, 2) + le(16, 2) + "data".toByteArray() + le(len, 4) + data
        for (len in listOf(data.size, 0, -1)) { val out = assertNotNull(TvSound.fromWav(wav(len))); assertEquals(16_000, out.size); var cross = 0; var was = 0; for (k in 0 until 8000) { val v = ((out[k * 2].toInt() and 0xFF) or (out[k * 2 + 1].toInt() shl 8)).toShort().toInt(); if (was < 0 && v >= 0) cross++; was = v }; assertTrue(cross in 435..445, "$cross") }
        assertNull(TvSound.fromWav(ByteArray(100)))
    }
}
