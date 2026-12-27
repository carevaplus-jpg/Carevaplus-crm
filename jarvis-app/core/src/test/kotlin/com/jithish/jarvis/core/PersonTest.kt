package com.jithish.jarvis.core

import com.jithish.jarvis.persona.Actor
import com.jithish.jarvis.persona.Bone
import com.jithish.jarvis.persona.Doing
import com.jithish.jarvis.persona.Feeling
import com.jithish.jarvis.persona.Heart
import com.jithish.jarvis.persona.LipTrack
import com.jithish.jarvis.persona.Lips
import com.jithish.jarvis.persona.Looks
import com.jithish.jarvis.persona.Mouth
import com.jithish.jarvis.persona.PersonAsk
import com.jithish.jarvis.persona.Rig
import com.jithish.jarvis.persona.Spot
import com.jithish.jarvis.persona.TvPerson
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 4.0.0: the character: its mouth, its feelings, its body, where it stands and what it is told. */
class PersonTest {
    private val rate = 24_000
    private fun tone(ms: Int, vararg hz: Pair<Double, Double>) = ShortArray(rate * ms / 1000) { i -> (hz.sumOf { (f, a) -> a * sin(2 * PI * f * i / rate) } * 9000).toInt().coerceIn(-32000, 32000).toShort() }
    private fun List<Mouth>.mid(what: (Mouth) -> Float) = subList(size / 2, size - 2).map(what).average()

    @Test fun growingInACornerKeepsItsHeadOnTheScreen() {
        val r = 1080f / 2400f; val c = Spot(size = 0.42f).at(0f, 0f, r); val b = c.grown(1.3f, r).box(1080, 2400)
        assertTrue(b[0] >= -b[2] * 0.12f && b[1] >= -b[3] * 0.05f, b.joinToString()); assertTrue(b[3] > c.box(1080, 2400)[3])
    }

    @Test fun mouthFollowsTheVowels() {
        val aa = Lips.of(tone(500, 750.0 to 1.0, 900.0 to 0.6), rate); val ee = Lips.of(tone(500, 280.0 to 0.7, 2300.0 to 0.5), rate); val oo = Lips.of(tone(500, 300.0 to 1.0, 420.0 to 0.4), rate); val hush = Lips.of(ShortArray(rate / 2), rate)
        assertEquals(25, aa.size); assertTrue(aa.mid { it.open } > 0.55, "aa opens"); assertTrue(ee.mid { it.wide } > oo.mid { it.wide } + 0.2, "ee is wide"); assertTrue(oo.mid { it.round } > aa.mid { it.round } + 0.2, "oo is round")
        assertTrue(aa.mid { it.open } > oo.mid { it.open }); assertTrue(hush.all { it.open < 0.02f && it.loud == 0f })
    }

    @Test fun mouthClosesBetweenWords() { val l = Lips.of(tone(300, 750.0 to 1.0) + ShortArray(rate / 4) + tone(300, 750.0 to 1.0), rate); assertTrue(l[10].open > 0.4f); assertTrue(l[25].open < 0.1f, "shut in the gap"); assertTrue(l.last().open > 0.4f) }
    @Test fun soundInPiecesGivesTheSameMouth() { val s = tone(400, 750.0 to 1.0, 2300.0 to 0.3); val all = Lips.of(s, rate); val r = Lips(rate); val parts = ArrayList<Mouth>(); s.toList().chunked(777).forEach { c -> r.hear(c.toShortArray()) { parts += it } }; assertEquals(all.size, parts.size); all.zip(parts).forEach { (a, b) -> assertEquals(a.open, b.open, 1e-5f) } }

    @Test fun trackKeepsTimeWithTheLoudspeaker() {
        val t = LipTrack(); val open = List(50) { Mouth(1f, 0f, 0f, 1f) }; t.put(1_000, open, "Good morning. The duty list is ready!"); t.put(2_000, List(25) { Mouth(0.5f, 0f, 0f, 1f) }, "And one thing more?")
        assertNull(t.at(900)); assertEquals("", t.news(900)); assertEquals("Good morning.", t.news(1_000)); assertEquals("", t.news(1_010)); assertEquals(1f, t.at(1_500)!!.open); assertEquals("The duty list is ready!", t.news(1_900)); assertEquals(0.5f, t.at(2_100)!!.open); assertEquals("And one thing more?", t.news(2_100)); assertNull(t.at(2_600))
        t.put(3_000, open); t.clear(); assertNull(t.at(3_100))
    }
    @Test fun trackWaitsWhenTheLineIsSlow() {
        val t = LipTrack(); fun some(n: Int) = List(n) { Mouth(1f, 0f, 0f, 1f) }
        t.begin(1_000, "One. Two."); t.follow(1_000, some(10)); t.follow(1_200, some(10)); t.follow(1_410, some(5)); assertNotNull(t.at(1_450)); t.follow(1_900, some(10)); assertNull(t.at(1_700), "a gap in the sound is a gap in the mouth"); assertNotNull(t.at(1_950)); assertNull(t.at(2_200))
    }
    @Test fun aVoiceThatIsStillBeingMadeGrows() { val t = LipTrack(); val l = arrayListOf(Mouth(1f, 0f, 0f, 1f)); t.put(1_000, l, "Hello"); assertNull(t.at(1_100)); t.grow(l, List(20) { Mouth(0.7f, 0f, 0f, 1f) }); assertEquals(0.7f, t.at(1_100)!!.open) }
    @Test fun theTvHearsOfEveryMouth() { val t = LipTrack(); val got = ArrayList<Triple<Long, Int, String>>(); t.tell = { at, l, w -> got += Triple(at, l.size, w) }; t.put(10, List(5) { Mouth.SHUT }, "Hi."); t.begin(500, "There."); t.follow(500, List(3) { Mouth.SHUT }); t.clear(); assertEquals(listOf(Triple(10L, 5, "Hi."), Triple(500L, 0, "There."), Triple(500L, 3, ""), Triple(-1L, 0, "")), got) }
    @Test fun mouthsTravelInLetters() { val l = List(40) { Mouth(it / 40f, 1f - it / 40f, 0.5f, 1f) }; val b = LipTrack.unpack(LipTrack.pack(l)); assertEquals(160, LipTrack.pack(l).length); l.zip(b).forEach { (x, y) -> assertEquals(x.open, y.open, 0.01f); assertEquals(x.wide, y.wide, 0.01f) }; assertEquals(0, LipTrack.unpack("").size) }
    @Test fun lettersGiveAMouthToo() { val l = LipTrack.spell("Vanakkam, naan JARVIS."); assertTrue(l.size > 40); assertTrue(l.any { it.open > 0.6f }); val ta = LipTrack.spell("வணக்கம்"); assertTrue(ta.isNotEmpty() && ta.any { it.open > 0.3f }) }

    @Test fun feelingsFitTheWords() {
        fun own(s: String) = Heart.of(s, true)
        fun his(s: String) = Heart.of(s, false)
        assertEquals(Feeling.Happy, own("Good morning! You have three duties today.")); assertEquals(Feeling.Sorry, own("Sorry, I couldn't reach the TV.")); assertEquals(Feeling.Worried, own("Careful, this message looks like a scam.")); assertEquals(Feeling.Proud, own("Done. It's sent.")); assertEquals(Feeling.Curious, own("Which one do you mean?")); assertEquals(Feeling.Calm, own("The meeting is at four in the office."))
        assertEquals(Feeling.Laugh, his("tell me a joke")); assertEquals(Feeling.Surprised, his("wow, semma")); assertEquals(Feeling.Happy, his("நன்றி")); assertEquals(Feeling.Sad, his("my friend passed away")); assertEquals(Feeling.Calm, his("play something calm"))
        assertEquals("wave", Heart.gesture("Hello there")); assertEquals("shrug", Heart.gesture("I don't know that one.")); assertEquals(listOf("Yes.", "It's done!", "Anything else?"), Heart.sentences("Yes. It's done! Anything else?"))
    }

    @Test fun bodyNeverBreaks() {
        for (look in Looks.all) { val r = Rig(look, 5); val dice = java.util.Random(3)
            repeat(4_000) { i -> if (i % 40 == 0) when (dice.nextInt(6)) { 0 -> r.now(Doing.entries[dice.nextInt(5)]); 1 -> r.feel(Feeling.entries[dice.nextInt(Feeling.entries.size)]); 2 -> r.play(listOf("wave", "thumb", "cheer", "heart", "shrug", "point", "clap", "chin", "cheeks", "bow", "clasp", "hop", "yes", "no", "dance")[dice.nextInt(15)]); 3 -> { r.carried = true; r.pullX = dice.nextFloat() * 8 - 4; r.pullY = dice.nextFloat() * 8 - 4 }; 4 -> r.land(); else -> r.eyesOn = if (dice.nextBoolean()) null else floatArrayOf(dice.nextFloat() * 3 - 1.5f, dice.nextFloat() * 3 - 1.5f) }
                r.open = dice.nextFloat(); r.level = dice.nextFloat(); r.step(if (dice.nextInt(50) == 0) 0.4f else 0.033f)
                for (b in 0 until Bone.COUNT) for (v in r.bones[b].m) assertTrue(v.isFinite() && abs(v) < 60f, "${look.id} bone $b at $i: $v"); r.face.forEach { assertTrue(it.isFinite()) } } }
    }
    @Test fun itBlinksAndRestsAndWakes() { val r = Rig(Looks.future, 2); var blinks = 0; var shut = false; repeat(30 * 60) { r.step(1f / 30); val s = r.face[0] < 0.3f; if (s && !shut) blinks++; shut = s }; assertTrue(blinks in 8..45, "blinks a minute: $blinks"); assertFalse(r.lively, "at rest it needs few pictures"); r.now(Doing.Listening); assertTrue(r.lively) }
    @Test fun itTalksWhileTheVoiceIsHeard() {
        val a = Actor(Looks.future); a.now(Doing.Thinking); a.frame(1_000); assertEquals(Doing.Thinking, a.rig.doing); a.lips.put(2_000, Lips.of(tone(1_000, 750.0 to 1.0), rate), "Great news!"); var t = 1_100L; var most = 0f; while (t < 2_900) { a.frame(t); most = maxOf(most, a.rig.face[9]); t += 33 }
        assertEquals(Doing.Speaking, a.rig.doing); assertTrue(most > 0.4f, "the mouth opens: $most"); a.now(Doing.Calm); while (t < 5_500) { a.frame(t); t += 33 }; assertEquals(Doing.Calm, a.rig.doing); assertTrue(a.rig.face[9] < 0.1f || a.rig.face[12] > 0.5f)
        a.wear(Looks.bright); a.frame(t); assertEquals("bright", a.rig.look.id)
    }

    @Test fun itsPictureRestsUntilSomethingHappens() {
        val a = Actor(Looks.future); var t = 1_000L; while (t < 40_000) { a.frame(t); t += 62 }
        assertFalse(a.stirs(t)); a.on { rig.eyesOn = null; rig.night = false; rig.music = false }; assertFalse(a.stirs(t), "small news doesn't wake it")
        a.lips.put(t + 500, Lips.of(tone(1_000, 750.0 to 1.0), rate), "Great news!"); assertFalse(a.stirs(t)); assertTrue(a.stirs(t + 600), "its voice does"); assertFalse(a.stirs(t + 9_000))
        a.now(Doing.Listening); assertTrue(a.stirs(t + 9_000)); a.now(Doing.Calm); a.frame(t + 9_050); a.on { rig.play("wave", 1.8f) }; assertTrue(a.stirs(t + 9_100))
        val r = Rig(Looks.future); repeat(400) { r.step(1f / 30) }; r.blink(); var shut = 1f; repeat(12) { r.step(0.04f); shut = minOf(shut, r.face[0]) }; assertTrue(shut < 0.4f, "it blinks when asked: $shut"); repeat(20) { r.step(0.04f) }; assertTrue(r.settled)
    }

    @Test fun placesFitEveryScreen() {
        val phone = 1080f / 2412; for (s in listOf(Spot(-3f, 9f, 5f), Spot(0f, 0f, 0.1f), Spot(1f, 1f, 0.5f))) { val k = s.kept(phone); val b = k.box(1080, 2412); assertTrue(k.size in Spot.LEAST..Spot.MOST); assertTrue(b[0] + b[2] > b[2] * 0.6 && b[0] < 1080 - b[2] * 0.6, "can be caught again: ${b.toList()}"); assertTrue(b[1] > -b[3] * 0.2 && b[1] < 2412 - b[3] * 0.6) }
        val c = Spot(size = 0.5f).at(0f, 0f, 16f / 9).box(1920, 1080); assertTrue(c[0] in -60..60 && c[1] in -40..40, "top left: ${c.toList()}"); val d = Spot(size = 0.5f).at(1f, 1f, phone).box(1080, 2412); assertTrue(d[0] + d[2] in 1000..1140 && d[1] + d[3] in 2300..2470, "bottom right: ${d.toList()}")
        val m = Spot(0.2f, 0.9f).at(0.5f, null, 16f / 9); assertEquals(0.5f, m.x); assertEquals(0.9f, m.y)
    }

    @Test fun itHeedsPlainWords() {
        fun p(s: String, tv: Boolean = false) = PersonAsk.parse(s, tv)
        assertEquals(PersonAsk.Go(0f, 0f, false), p("Jarvis, move to the top left corner")); assertEquals(PersonAsk.Go(1f, 1f, false), p("stand in the bottom right")); assertEquals(PersonAsk.Go(1f, null, true), p("stand on the right on the TV")); assertEquals(PersonAsk.Go(0.5f, 0.5f, false), p("go to the middle of the screen")); assertEquals(PersonAsk.Go(0f, 0f, true), p("move to the top left", true)); assertEquals(PersonAsk.Go(0f, 0f, false), p("மேல இடது பக்கம் போ"))
        assertEquals(PersonAsk.Size(true, false), p("get bigger")); assertEquals(PersonAsk.Size(false, true), p("get a bit smaller on the tv")); assertEquals(PersonAsk.Show(false, false), p("hide yourself")); assertEquals(PersonAsk.Show(true, false), p("show yourself")); assertEquals(PersonAsk.Do("dance", false), p("dance for me")); assertEquals(PersonAsk.Do("wave", true), p("wave at me on the TV")); assertEquals(PersonAsk.Be("classic", false), p("change to the gentleman"))
    }
    @Test fun otherOrdersStayTheirOwn() { for (s in listOf("go left", "move down", "go back", "go up", "go to the settings", "turn on the TV", "volume up on the TV", "move the meeting to four", "show me the top news", "open the top left folder", "hide my number", "go to the right page", "sit with Amma at four", "remind me to stand up at five", "call the hospital on the right number", "what is on the left", "play dance music", "wave the bill")) assertNull(PersonAsk.parse(s), s) }

    @Test fun tvAndPhoneAgree() { val m = TvMsg("person", person = TvPerson(over = true, x = 0.2f, turn = 7, may = "yes")); val back = JarvisJson.decodeFromString(TvMsg.serializer(), JarvisJson.encodeToString(TvMsg.serializer(), m)); assertEquals(m, back); assertEquals(null, JarvisJson.decodeFromString(TvMsg.serializer(), """{"kind":"board","text":"x"}""").person) }

    @Test fun theModelsAreWhole() { for (l in Looks.all) { val f = listOf(File("../people/persona"), File("jarvis-app/people/persona")).first { it.exists() }; val b = ByteBuffer.wrap(File(f, l.file).readBytes()).order(ByteOrder.LITTLE_ENDIAN); assertEquals(0x3150564A, b.int); val n = b.int; val c = b.int; assertEquals(12 + n * 20 + c * 4, b.capacity()); assertTrue(c / 3 in 40_000..140_000, "${l.id}: ${c / 3}"); for (i in 0 until c) assertTrue(b.getInt(12 + n * 20 + i * 4) in 0 until n); assertTrue(File(f, "${l.id}.png").exists()) } }

    @Test fun updatesAreLookedForAgainSoonAfterAMiss() {
        val h = 3_600_000L; val now = 100 * h; assertTrue(Updates.due(now, 0, 0)); assertFalse(Updates.due(now, now - h, now - h)); assertTrue(Updates.due(now, now - 7 * h, now - 7 * h)); assertFalse(Updates.due(now, now - 7 * h, now - 5 * 60_000)); assertTrue(Updates.due(now, now - 7 * h, now - 20 * 60_000), "nothing was reached, so a quarter of an hour later"); assertTrue(Updates.due(now, now + h, now + h), "the clock went back")
        assertEquals("https://api.github.com/repos/${Updates.REPO}/contents/jarvis/JARVIS.apk?ref=jarvis-updates", Updates.otherWay("https://raw.githubusercontent.com/${Updates.REPO}/jarvis-updates/jarvis/JARVIS.apk")); assertNull(Updates.otherWay("https://github.com/${Updates.REPO}/releases/download/v1/a.apk")); assertNull(Updates.otherWay("https://raw.githubusercontent.com/someone/else/x/a.apk"))
        val i = UpdateInfo(25, "4.1.0", "", "", 0, ""); assertEquals("This phone has 4.0.0. The newest is 4.1.0. I looked 5 minutes ago.", Updates.line("4.0.0", 24, i, now - 300_000, now - 300_000, now)); assertEquals("This phone has 4.0.0. The newest is 4.0.0. I looked 3 hours ago. My last try, just now, didn't get through.", Updates.line("4.0.0", 24, i.copy(versionCode = 24), now - 3 * h, now, now)); assertTrue("haven't reached" in Updates.line("4.0.0", 24, null, 0, now, now))
    }
}
