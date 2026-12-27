package com.jithish.jarvis.engine

import android.content.Context
import com.jithish.jarvis.core.AgentStep
import com.jithish.jarvis.core.BizAsk
import com.jithish.jarvis.core.BizLink
import com.jithish.jarvis.core.BizNumbers
import com.jithish.jarvis.core.BizProblem
import com.jithish.jarvis.core.BizSite
import com.jithish.jarvis.core.BizTalk
import com.jithish.jarvis.core.BizWords
import com.jithish.jarvis.core.BrainResult
import com.jithish.jarvis.core.Chats
import com.jithish.jarvis.core.Corrections
import com.jithish.jarvis.core.Drafts
import com.jithish.jarvis.core.Fix
import com.jithish.jarvis.core.FollowBook
import com.jithish.jarvis.core.FollowTalk
import com.jithish.jarvis.core.FollowWord
import com.jithish.jarvis.core.JobEnd
import com.jithish.jarvis.core.Jarvis
import com.jithish.jarvis.core.Lang
import com.jithish.jarvis.core.LastTurn
import com.jithish.jarvis.core.LessonBook
import com.jithish.jarvis.core.LessonTalk
import com.jithish.jarvis.core.Mend
import com.jithish.jarvis.core.Mended
import com.jithish.jarvis.core.Msg
import com.jithish.jarvis.core.Orders
import com.jithish.jarvis.core.Reflex
import com.jithish.jarvis.core.Replay
import com.jithish.jarvis.core.ScreenView
import com.jithish.jarvis.core.TaughtBook
import com.jithish.jarvis.core.TaughtJob
import com.jithish.jarvis.core.Teach
import com.jithish.jarvis.core.ToolCall
import com.jithish.jarvis.core.ToolTalk
import com.jithish.jarvis.core.Tools
import com.jithish.jarvis.core.Turn
import com.jithish.jarvis.core.Waiting
import com.jithish.jarvis.core.Wants
import com.jithish.jarvis.core.Watcher
import com.jithish.jarvis.data.SecureStore
import com.jithish.jarvis.services.JarvisAccessibility
import com.jithish.jarvis.services.NotificationReader
import com.jithish.jarvis.services.TopPill
import com.jithish.jarvis.services.WatchHand
import com.jithish.jarvis.services.answer
import com.jithish.jarvis.services.attend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/*
 * 3.1.0: the four things JARVIS learnt to do in this version, joined to the phone: keeping what the
 * owner puts right, doing a job it was shown, answering from the business's own numbers, and
 * noticing who still waits for an answer. The thinking is in core; here it meets the screen.
 */
class Learner(private val e: Engine, private val context: Context, private val store: SecureStore, private val scope: CoroutineScope) {
    val lessons = LessonBook.fromJson(store.get(LESSONS))
    val jobs = TaughtBook.fromJson(store.get(JOBS))
    val waiting = FollowBook.fromJson(store.get(FOLLOW), store.get(QUIET))
    private val _version = MutableStateFlow(0)
    /** Goes up whenever a page that shows any of this should look again. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val who get() = e.settings.value.addressAs.ifBlank { "sir" }
    private fun now() = System.currentTimeMillis()
    private fun log(s: String) = android.util.Log.i("JarvisLearn", s)
    private fun save(what: String) { when (what) { LESSONS -> store.put(LESSONS, lessons.toJson()); JOBS -> store.put(JOBS, jobs.toJson()); else -> { store.put(FOLLOW, waiting.toJson()); store.put(QUIET, waiting.muted.joinToString("\n")) } }; _version.value++ }
    fun forgetAll() { lessons.clear(); jobs.clear(); waiting.clear(); last = null; follow = null; save(LESSONS); save(JOBS); save(FOLLOW) }

    // ---------- hearing the owner ----------

    /**
     * Whatever the owner says comes by here first. True when it was about one of these four things.
     * [again] is set when JARVIS itself passes on the order a lesson stands for.
     */
    /** 3.7.0: only a question about the business in numbers, for one who asks from the TV. */
    fun counts(text: String): Boolean { val a = BizWords.parse(text, java.time.LocalDate.now(), ready()) ?: return false; business(text, a, Lang.isTamil(text)); return true }

    fun heard(text: String, again: Boolean = false): Boolean {
        val ta = Lang.isTamil(text); val locked = e.sensors.locked()
        // Being shown a job: only "done" and "cancel" mean anything now.
        if (watcher != null) {
            if (Teach.done(text)) finish(text) else if (Teach.cancelled(text)) { drop(); e.onPhone(text, HERE) { if (ta) "சரி, எதையும் சேமிக்கவில்லை." else "Okay, nothing kept." } }
            else e.onPhone(text, HERE) { if (ta) "இன்னும் பார்த்துக்கொண்டிருக்கிறேன். முடிந்ததும் \"முடிஞ்சது\" என்று சொல்லுங்கள்." else "I'm still watching. Say \"done\" when you've finished, or \"cancel\"." }
            return true
        }
        unnamed?.let { (job, at) ->
            unnamed = null
            if (now() - at < 5 * MIN) {
                if (Teach.cancelled(text) || Reflex.parse(text) is Reflex.Stop) { e.onPhone(text, HERE) { "Okay, I let it go." }; return true }
                val name = text.trim().trimEnd('.').replace(Regex("""^(?:call it|name it|it'?s called|save it as|as)\s+""", RegexOption.IGNORE_CASE), "")
                if (name.length in 3..80 && LessonBook.canStandFor(name)) { e.onPhone(text, HERE) { keep(job.copy(name = name.replaceFirstChar(Char::uppercase))) }; return true }
                unnamed = job to at; e.onPhone(text, HERE) { "That word already means something else to me. What should I call it?" }; return true
            }
        }
        if (running != null && Reflex.parse(text) is Reflex.Stop) { stopJob(); e.onPhone(text, HERE) { if (ta) "நிறுத்திவிட்டேன்." else "Stopped, $who." }; return true }
        paused?.let { p ->
            if (now() - p.at > 15 * MIN) { paused = null; pill?.hide(); return@let }
            if (Regex("""^(?:hey\s+)?(?:jarvis[,\s]+)?(?:ok(?:ay)?[,\s]+)?(?:carry on|continue|go on|go ahead|done|i(?:'m| am) done|finished|yes|ready|mudin?j\w*|aachu|ஆச்சு|முடிஞ்ச\S*|தொடர்\S*)[\s.!]*$""", RegexOption.IGNORE_CASE).matches(text.trim())) { e.onPhone(text, HERE) { resume(); if (ta) "தொடர்கிறேன்." else "Carrying on." }; return true }
            if (Reflex.parse(text) is Reflex.Stop) { paused = null; pill?.hide(); e.onPhone(text, HERE) { "Left it there, $who." }; return true }
        }
        asking?.let { a ->
            asking = null
            if (now() - a.at < 3 * MIN && Reflex.parse(text) !is Reflex.Stop && Orders.all(text) == null) { e.onPhone(text, HERE) { begin(a.job, a.values + (a.what to value(text, a.what))) }; return true }
        }
        if (!again) {
            // The whole of it, said clearly, comes before any guess about what went before.
            if (e.settings.value.learnFixes && !(locked && e.voiceGate.strangerTalking)) Corrections.whenISay(text)?.let { w -> wrongAt = null; e.onPhone(text, HERE) { means(w, ta) }; return true }
            // An answer to "what should I have done?".
            wrongAt?.let { at -> wrongAt = null; if (now() - at < 2 * MIN && last != null && Reflex.parse(text) !is Reflex.Stop) { correct(text, Fix.Right(text.trim().trimEnd('.'))); return true } }
            val f = follow
            if (f != null && now() - f.at < 6 * MIN) FollowWord.parse(text, f.ready)?.let { talkOf(text, it, ta); return true }
            if (e.settings.value.followUps && FollowWord.asks(text)) { talkOf(text, FollowWord.Who, ta); return true }
            if (e.settings.value.followUps) waiting.addressed(text)?.let { (w, words) -> replyTo(text, w, words, ta); return true }
            if (LessonTalk.asks.matches(text.trim())) { if (e.activityVisible) e.show(UiEvent.Taught); e.onPhone(text, HERE) { today(ta) }; return true }
            if (LessonTalk.undo.matches(text.trim())) undo()?.let { line -> e.onPhone(text, HERE) { line }; return true }
            if (e.settings.value.learnFixes && !(locked && e.voiceGate.strangerTalking)) {
                val l = last
                if (l != null && now() - l.at < 2 * MIN) {
                    // JARVIS asked which of several people: the answer is worth keeping.
                    if (l.reply.trimEnd().endsWith("Which one?") && text.split(' ').size <= 5 && Orders.all(text) == null) { correct(text, Fix.Right(text.trim().trimEnd('.'))); return true }
                    when (val fix = Corrections.read(text)) {
                        is Fix.Rule -> { e.onPhone(text, HERE) { rule(fix.text, l); LessonTalk.rule(ta) }; return true }
                        is Fix.Right -> if (correct(text, fix)) return true
                        Fix.Wrong -> { wrongAt = now(); e.onPhone(text, HERE) { LessonTalk.askRight(who, ta) }; return true }
                        else -> Unit
                    }
                }
            }
            Teach.start(text)?.let { name -> teach(text, name, ta); return true }
        }
        // "The daily report at 6 pm": kept for then.
        if (!again) com.jithish.jarvis.core.Later.parse(text, java.time.ZonedDateTime.now()) { jobs.find(it) != null }?.let { (at, what) -> if (jobs.find(what) != null) { e.onPhone(text, Tools.LATER) { LaterAlarms.add(context, at, what) }; return true } }
        // A job they showed, by its name; a number said with it is this time's amount.
        val amount = Regex("""(?<!\d)\d[\d,]*(?:\.\d+)?(?!\d)""").find(text)
        (jobs.find(text) ?: amount?.let { jobs.find(text.replace(it.value, " ").replace(Regex("""₹|\b(?:rs\.?|rupees|for|of|ரூபாய்)\b""", RegexOption.IGNORE_CASE), " ")) })?.let { j ->
            e.onPhone(text, HERE) { if (locked) LOCKED else begin(j, if (amount != null && "Amount" in j.asks) mapOf("Amount" to amount.value.replace(",", "")) else emptyMap()) }; return true
        }
        if (!again) lessons.order(text)?.let { l -> lessons.used(l.id); save(LESSONS); said = text; e.submitAgain(l.to); return true }
        BizWords.parse(text, java.time.LocalDate.now(), ready())?.let { a -> business(text, a, ta); return true }
        return false
    }

    // ---------- 1. what the owner puts right ----------

    private var last: LastTurn? = null
    private var wrongAt: Long? = null
    private var pending: Pair<Mended, LastTurn>? = null
    /** The owner's own words, when a lesson turned them into another order. */
    private var said: String? = null
    private val calls = java.util.concurrent.CopyOnWriteArrayList<ToolCall>()
    private var newest: Triple<String, Long, Long>? = null

    /** Every act JARVIS is about to do passes here, with the names the owner taught put in. */
    fun mend(c: ToolCall): ToolCall {
        val out = if (!e.settings.value.learnFixes) c else lessons.mend(c)?.let { (m, l) -> lessons.used(l.id); scope.launch { save(LESSONS) }; log("used lesson ${l.id}"); m } ?: c
        calls += out; return out
    }
    fun begins() { calls.clear() }

    /** After each answer: what there now is to put right, and what a correction taught. Returns words to add to the answer. */
    fun after(words: String, t: Turn): String {
        val did = calls.toList(); val own = said ?: words; said = null
        val p = pending; pending = null
        if (p != null) {
            val (m, l) = p; val ok = !t.failed && !t.reply.trimEnd().endsWith("?")
            last = LastTurn(l.said, did.ifEmpty { m.calls.orEmpty() }, t.reply.take(200), t.failed, l.clear, now())
            if (!ok) return ""
            if (m.note.isNotEmpty()) return " " + LessonTalk.once(m.note, m.calls?.firstOrNull()?.let { c -> com.jithish.jarvis.core.Slots.of(c)?.let { c.str(it.first) } }.orEmpty(), Lang.isTamil(words))
            if (m.kind.isEmpty()) return ""
            val kept = lessons.add(m.kind, m.from, m.to, m.slot) ?: run { save(LESSONS); return "" }
            newest = Triple(LESSONS, kept.id, now()); save(LESSONS); log("learnt ${kept.kind}/${kept.slot}")
            return " " + LessonTalk.kept(kept, Lang.isTamil(words))
        }
        if (t.hush || t.lastTool == HERE) { if (t.hush) last = null; return "" }
        last = LastTurn(own, did, if (t.lastTool in com.jithish.jarvis.core.Own.reads) "" else t.reply.take(200), t.failed, own == words && (Orders.all(own) != null || Orders.one(own) != null), now())
        return ""
    }

    /** Does it again the right way. False when the words don't fit what was just done, so they're taken as they are. */
    private fun correct(text: String, fix: Fix.Right): Boolean {
        val l = last ?: return false
        val m = Mend.of(fix, l, e.tv.talk()) { n -> e.isContact(n) }
        if (m == null && (!fix.sure || !e.settings.value.hasCloudKey)) { if (fix.sure) { e.onPhone(text, HERE) { if (Lang.isTamil(text)) "சரியாகப் புரியவில்லை. முழுவதையும் ஒருமுறை சரியாகச் சொல்லுங்கள்." else "I didn't quite get that. Say the whole thing once, the right way." }; wrongAt = now(); return true }; return false }
        if (m != null && m.calls == null) { pending = m to l; e.submitAgain(m.order); return true }
        e.runTurn(text) { onText, onStatus ->
            val mended = m ?: run {
                onStatus("Working out what you meant")
                val private = e.settings.value.let { s -> s.keepPrivateOnPhone && com.jithish.jarvis.core.PrivacyFilter(s.privateWords).let { it.reason(text) ?: it.reason(l.said) } != null }
                val r = if (private) null else e.brain.complete(listOf(Msg.system(Mend.SYSTEM), Msg.user(Mend.ask(l, text))), emptyList(), {}, temperature = 0.1)
                (r as? BrainResult.Ok)?.let { Mend.answer(it.text, l) }
            }
            if (mended == null) { val t = "I didn't quite get that. Say the whole thing once, the right way."; wrongAt = now(); onText(t); Turn(t, listOf(Msg.user(text), Msg.assistant(t)), "phone", HERE) }
            else { pending = mended to l; e.think(mended.order.ifBlank { text }, onText, onStatus, mended.calls) }
        }
        return true
    }

    /** "When I say boss, I mean Karthik": a person, an app, or a whole order. */
    private fun means(w: Fix.When, ta: Boolean): String {
        if (!LessonBook.canStandFor(w.said)) return if (ta) "அந்த வார்த்தைக்கு ஏற்கனவே ஒரு அர்த்தம் இருக்கிறது; வேறு ஒன்றைச் சொல்லுங்கள்." else "Those words already mean something to me, $who. Choose others."
        val order = Orders.all(w.doThis) != null || Wants.done(w.doThis) || jobs.find(w.doThis) != null
        val l = when { order -> lessons.add("words", w.said, w.doThis); e.isContact(w.doThis) -> lessons.add("name", w.said, w.doThis, "who"); e.isApp(w.doThis) -> lessons.add("name", w.said, w.doThis, "app"); w.doThis.split(' ').size <= 4 -> lessons.add("name", w.said, w.doThis, "who"); else -> lessons.add("words", w.said, w.doThis) }
        save(LESSONS); if (l == null) return if (ta) "அது ஏற்கனவே எனக்குத் தெரியும்." else "That's how I have it already."
        newest = Triple(LESSONS, l.id, now()); log("told ${l.kind}/${l.slot}"); return LessonTalk.kept(l, ta)
    }

    private fun rule(text: String, l: LastTurn) { e.keepWay(LessonTalk.ruleText(text, l))?.let { newest = Triple("way", it, now()) }; _version.value++ }

    /** "Forget that", soon after something was learnt. Null when there's nothing it could mean. */
    private fun undo(): String? {
        val (what, id, at) = newest ?: return null
        if (now() - at > 15 * MIN) return null
        newest = null
        when (what) { LESSONS -> { lessons.remove(id); save(LESSONS) }; JOBS -> { jobs.remove(id); save(JOBS) }; else -> e.forgetFact(id) }
        return "Forgotten, $who."
    }

    fun editLesson(id: Long, to: String) { lessons.edit(id, to); save(LESSONS) }
    fun forgetLesson(id: Long) { lessons.remove(id); save(LESSONS) }
    fun promptFor(q: String) = if (e.settings.value.learnFixes) lessons.promptFor(q) else ""

    fun today(ta: Boolean): String {
        val since = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        return LessonTalk.today(lessons.all, jobs.all.filter { it.at >= since }.map { it.name }, e.memory.all, since, who, ta)
    }

    // ---------- 2. jobs shown once ----------

    @Volatile private var watcher: Watcher? = null
    @Volatile var hand: WatchHand? = null; private set
    private var watchName = ""
    private var watchLoop: Job? = null
    private var pill: TopPill? = null
    private var unnamed: Pair<TaughtJob, Long>? = null
    private data class Asking(val job: TaughtJob, val values: Map<String, String>, val what: String, val at: Long)
    private var asking: Asking? = null
    private data class Paused(val job: TaughtJob, val values: Map<String, String>, val next: Int, val at: Long)
    @Volatile private var paused: Paused? = null
    @Volatile private var running: Replay? = null
    /** A shown job is being done again, with its own light and pill. */
    val repeating: Boolean get() = running != null
    private var runJob: Job? = null
    val watching: Boolean get() = watcher != null
    val busy: Boolean get() = watcher != null || running != null

    private fun teach(text: String, name: String, ta: Boolean) {
        if (e.sensors.locked()) { e.onPhone(text, HERE) { LOCKED }; return }
        if (JarvisAccessibility.instance == null) { e.needs("screen"); e.onPhone(text, HERE) { if (ta) "பார்க்க Screen access தேவை. பக்கத்தைத் திறந்திருக்கிறேன்; ஆன் செய்துவிட்டு மறுபடி சொல்லுங்கள்." else "I need Screen access to watch. I've opened the page: turn on JARVIS there, then tell me again." }; return }
        e.onPhone(text, HERE) { watchNow(name, 1800); if (ta) "காட்டுங்கள். உங்கள் வழியில் ஒருமுறை செய்து, முடிந்ததும் மேலே Done தட்டுங்கள். பாஸ்வேர்டு, PIN, OTP எதையும் வைத்துக்கொள்ள மாட்டேன்." else "Show me. Do it once, your way, then tap Done at the top. I don't keep passwords, PINs or codes." }
    }

    /** Starts watching, from the home screen when JARVIS itself was in front. */
    fun watchNow(name: String, wait: Long = 0) {
        val eyes = JarvisAccessibility.instance ?: run { e.needs("screen"); return }
        stopJob(); e.stopLive(quiet = true); drop()
        val w = Watcher(own = context.packageName); watcher = w; watchName = name; val began = now(); var steps = 0; var moved = now()
        val p = TopPill(eyes); pill = p
        fun bar() = p.show(if (w.count == 0) "Watching you" else "Watching · ${w.count} step${if (w.count == 1) "" else "s"}", true, "Done" to { finish(null) }, "×" to { drop(); e.tell("Okay, nothing kept.") })
        bar(); log("watching")
        watchLoop = scope.launch {
            delay(wait)
            com.jithish.jarvis.ui.VoiceActivity.current?.finish()
            if (e.activityVisible) { eyes.global("home"); delay(700) }
            hand = WatchHand(eyes, w, fresh = { p -> scope.launch { if (watcher === w) { log("afresh"); e.openPackage(p) } } }) { scope.launch { if (watcher === w) bar() } }
            eyes.attend(watching = true, chats = chatsOn)
            while (watcher === w) {
                delay(1000)
                if (w.count != steps) { steps = w.count; moved = now() }
                if (JarvisAccessibility.instance == null) { drop(); e.tell("Screen access was switched off, so I stopped watching."); break }
                if (e.sensors.locked() || now() - began > 12 * MIN || now() - moved > 4 * MIN) { finish(null); break }
            }
        }
    }

    private fun quit() { hand?.over = true; hand = null; watchLoop?.cancel(); watchLoop = null; watcher = null; pill?.hide(); pill = null; JarvisAccessibility.instance?.attend(watching = false, chats = chatsOn) }
    private fun drop() { if (watcher != null) { quit(); log("dropped") } }

    /** "Done": the steps become a job. [text] is what the owner said, or null for the button. */
    fun finish(text: String?) {
        val w = watcher ?: return; val name = watchName
        quit()
        val job = w.finish(name.ifBlank { "New job" }, jobs.nextId())
        fun say(line: String) { if (text != null) e.onPhone(text, HERE) { line } else e.tell(line) }
        if (job == null) { say("I didn't see any steps I could repeat, $who. Some apps don't let me see taps."); return }
        log("shown: ${job.steps.size} steps, hid=${w.hid}")
        if (name.isBlank()) { unnamed = job to now(); val q = "Got it, ${count(job)}. What should I call it?"; if (text != null) say(q) else e.askAloud(q); return }
        say(keep(job))
    }

    private fun count(j: TaughtJob) = "${j.steps.size} step${if (j.steps.size == 1) "" else "s"}"

    private fun keep(job: TaughtJob): String {
        jobs.add(job); newest = Triple(JOBS, job.id, now()); save(JOBS)
        val yours = job.steps.firstOrNull { it.act == "owner" }?.text
        return "Learnt \"${job.name}\", ${count(job)}." + (if (yours != null) " I'll stop for your own part (${yours.removePrefix("type your ")})." else "") + (if (job.asks.isNotEmpty()) " I'll ask you for the ${job.asks.joinToString(" and ") { it.lowercase() }} each time." else "") + " Say its name whenever you want it done."
    }

    /** From the page: "Show me again" keeps the name. */
    fun begin(job: TaughtJob, values: Map<String, String> = emptyMap()): String {
        if (e.sensors.locked()) return LOCKED
        job.asks.firstOrNull { it !in values }?.let { what -> asking = Asking(job, values, what, now()); return if (what == "Amount") "What amount this time?" else "What should I put in for ${what.lowercase()}?" }
        if (JarvisAccessibility.instance == null) { e.needs("screen"); return "I need Screen access to do it. I've opened the page: turn on JARVIS there, then ask me again." }
        run(job, values, 0, 900)
        return "On it, $who, the way you showed me."
    }

    private fun value(text: String, what: String) = if (what == "Amount") Regex("""\d[\d,]*(?:\.\d+)?""").find(text)?.value?.replace(",", "") ?: text.trim() else text.trim().trimEnd('.')

    /** The brain's way in: a job by its name, in other words. */
    fun jobTool(name: String, values: String): String {
        val j = jobs.named(name) ?: return "I haven't been shown a job called \"$name\"."
        return begin(j, if (values.isNotBlank() && j.asks.isNotEmpty()) mapOf(j.asks.first() to value(values, j.asks.first())) else emptyMap())
    }

    private fun run(job: TaughtJob, values: Map<String, String>, from: Int, wait: Long) {
        stopJob(); e.stopLive(quiet = true); paused = null
        val eyes0 = JarvisAccessibility.instance ?: return
        suspend fun eyes(): JarvisAccessibility { repeat(20) { JarvisAccessibility.instance?.let { return it }; delay(250) }; throw IllegalStateException("Screen access was switched off") }
        val p = TopPill(eyes0); pill?.hide(); pill = p
        fun bar(t: String) = p.show(t, false, "Stop" to { stopJob(); e.tell("Stopped, $who.") })
        val m = context.resources.displayMetrics
        suspend fun look(): ScreenView { var v = eyes().look(); repeat(4) { if (v.nodes.isEmpty() || v.app.isBlank()) { delay(350); v = eyes().look() } }; return v }
        // 4.1.0: a page that hasn't changed since the last look isn't read again.
        var seen: ScreenView? = null; var seenAt = 0L; var by: JarvisAccessibility? = null
        suspend fun glance(): ScreenView { val now = eyes(); val since = android.os.SystemClock.uptimeMillis(); return seen?.takeIf { by === now && now.sameSince(seenAt) } ?: now.look().also { seen = it; seenAt = since; by = now } }
        val r = Replay(
            job, values, observe = { look() }, size = { m.widthPixels to m.heightPixels }, act = { s: AgentStep, v -> eyes().agentAct(s, v, settle = s is AgentStep.Scroll) }, glance = { glance() }, clock = { android.os.SystemClock.uptimeMillis() }, moved = { com.jithish.jarvis.services.JarvisAccessibility.instance?.movedAt ?: android.os.SystemClock.uptimeMillis() },
            open = { s -> e.openPackage(s.pkg) && run { var t = 0; while (t < 9000 && glance().app != s.pkg) { delay(60); t += 60 }; look().app == s.pkg } },
            confirm = { q -> eyes().showLiveBar(q, true, onStop = {}, onYes = { e.answerConfirm(true) }, onNo = { e.answerConfirm(false) }); val yes = e.confirm(q, "Doing \"${job.name}\"$SHOWN_ASK", "Yes"); eyes().hideLiveBar(); yes },
            onStep = { n, of, line -> log("step $n of $of"); bar("$n of $of · $line") }, rules = e.settings.value.askRules,
        )
        running = r; bar(job.name)
        eyes0.attend(working = true); if (e.settings.value.workLight) eyes0.stage.work(true)
        runJob = scope.launch {
            com.jithish.jarvis.ui.VoiceActivity.current?.finish()
            delay(wait)
            val end = runCatching { withContext(Dispatchers.Default) { r.run(from) } }.getOrElse { if (it is kotlinx.coroutines.CancellationException) JobEnd.Stopped else JobEnd.Lost(0, "", "") }
            if (running === r) { running = null; runJob = null; resting() }
            log("end ${end::class.simpleName}${if (end is JobEnd.Lost) " at ${end.at}" else ""}")
            when (end) {
                JobEnd.Done -> { p.hide(); jobs.ran(job.id, true); save(JOBS); e.tell(if (r.quiet.isEmpty()) "Done, $who: ${job.name.replaceFirstChar(Char::lowercase)}." else "I did every step, $who, but nothing on the screen changed when I tapped ${r.quiet.take(2).joinToString(" and ") { "\"$it\"" }}. Have a look before you count on it.") }
                JobEnd.Stopped -> p.hide()
                JobEnd.Refused -> { p.hide(); e.tell("Okay, I stopped there. Nothing was paid or deleted.") }
                is JobEnd.Yours -> { paused = Paused(job, values, end.next, now()); p.show("Your part: ${end.what.removePrefix("type your ").take(40)}", false, "Carry on" to { resume() }, "×" to { paused = null; p.hide() }); e.tell(if (end.what.endsWith(".")) end.what else "Your part now: ${end.what}. Then tap Carry on.") }
                is JobEnd.Lost -> {
                    p.hide(); jobs.ran(job.id, false); save(JOBS)
                    if (end.goal.isEmpty() || e.settings.value.brain().routes().isEmpty()) e.tell(if (end.step.isEmpty()) "I couldn't finish that; Screen access was switched off." else "I got stuck at step ${end.at}: ${end.step.replaceFirstChar(Char::lowercase)}. It wasn't on the screen. Show me again if the app has changed.")
                    else { e.tell("Step ${end.at} looks different today, so I'm finishing it by eye."); e.ownerAsked("send " + job.name); e.startLive(end.goal, false) }
                }
            }
        }
    }

    private fun resume() { val p = paused ?: return; paused = null; run(p.job, p.values, p.next, 300) }
    private fun resting() { JarvisAccessibility.instance?.let { it.stage.work(false); it.attend(working = it.stage.written) } }
    fun stopJob() { if (running != null) resting(); running?.stop(); running = null; runJob?.cancel(); runJob = null; if (watcher == null) pill?.hide() }

    fun forgetJob(id: Long) { jobs.remove(id); save(JOBS) }
    fun renameJob(id: Long, name: String): Boolean = jobs.rename(id, name).also { save(JOBS) }
    fun dropStep(id: Long, at: Int) { jobs.dropStep(id, at); save(JOBS) }
    fun askStep(id: Long, at: Int, each: Boolean) { jobs.ask(id, at, each); save(JOBS) }

    // ---------- 3. the business ----------

    data class BizState(val busy: Boolean = false, val line: String = "", val bad: Boolean = false, val now: List<Pair<String, String>> = emptyList())
    private val link = BizLink()
    private val _biz = MutableStateFlow<Map<String, BizState>>(emptyMap())
    val biz: StateFlow<Map<String, BizState>> = _biz.asStateFlow()
    /** The last numbers, kept only while JARVIS runs. */
    private val fresh = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, BizNumbers>>()
    /** For the emulator test: a stand-in server. */
    @Volatile var bizBase = ""
    private fun site(id: String) = BizSite.of(id)!!.let { if (bizBase.isEmpty()) it else it.copy(url = "$bizBase/$id") }
    private fun key(id: String) = store.get("biz_key_$id")
    fun ready(): Set<String> = BizSite.all.map { it.id }.filter { key(it) != null }.toSet()

    fun connect(id: String, email: String, password: String) = scope.launch {
        _biz.update { it + (id to BizState(true, "Signing in…")) }
        val s = site(id)
        try { store.put("biz_key_$id", link.connect(s, email, password)); log("business $id connected"); refresh(id) }
        catch (x: BizProblem) { log("business $id: ${x.kind}"); _biz.update { it + (id to BizState(false, x.message.orEmpty(), true)) } }
        _version.value++
    }

    /** 3.7.0: a caller for the office's list, through the same door and key as the numbers. */
    suspend fun enquiry(lead: kotlinx.serialization.json.JsonObject): String { val k = key("careva") ?: return "sign in"; return link.enquiry(site("careva"), k, lead) }

    fun disconnect(id: String) = scope.launch { val k = key(id); store.put("biz_key_$id", null); fresh.remove(id); _biz.update { it - id }; _version.value++; if (k != null) link.bye(site(id), k) }

    fun refresh(id: String) = scope.launch {
        val k = key(id) ?: return@launch
        _biz.update { it + (id to (it[id] ?: BizState()).copy(busy = true)) }
        try { val n = link.numbers(site(id), k); fresh[id] = now() to n; _biz.update { it + (id to BizState(now = glance(n))) } }
        catch (x: BizProblem) { _biz.update { it + (id to BizState(false, x.message.orEmpty(), true, it[id]?.now.orEmpty())) } }
    }

    private fun glance(n: BizNumbers): List<Pair<String, String>> { fun t(k: String) = n.sum(k, n.today, n.today).toLong().toString()
        return if (n.who == "careva") listOf("Duties today" to t("duties"), "Patients in care" to "${n.n("patients")}", "On duty now" to "${n.n("staffOn")} of ${n.n("staff")}", "Bills waiting" to BizTalk.rupees(n.now["dueTotal"] ?: 0.0))
        else listOf("Orders today" to t("orders"), "To pack" to "${n.n("toPack")}", "Orders so far" to "${n.n("orders")}", "Sales so far" to BizTalk.rupees(n.now["sales"] ?: 0.0)) }

    private suspend fun numbers(id: String): Pair<BizNumbers, Boolean> {
        fresh[id]?.takeIf { now() - it.first < MIN }?.let { return it.second to true }
        return try { link.numbers(site(id), key(id)!!).also { fresh[id] = now() to it; _biz.update { m -> m + (id to BizState(now = glance(it))) } } to true }
        catch (x: BizProblem) { fresh[id]?.takeIf { x.kind == "offline" && now() - it.first < 24 * 60 * MIN }?.let { it.second to false } ?: throw x }
    }

    /** Works the answer out here on the phone. It is spoken and shown, and not kept in the talk. */
    private suspend fun answer(a: BizAsk, ta: Boolean): String {
        if (e.sensors.locked()) return BizTalk.locked(ta)
        val have = ready(); val wanted = a.who.filter { it in have }
        if (wanted.isEmpty()) { if (e.activityVisible) e.show(UiEvent.Business); return BizTalk.notYet(BizSite.of(a.who.first())!!, ta) }
        val got = mutableMapOf<String, BizNumbers>(); var old: Long? = null; val trouble = mutableListOf<String>()
        for (id in wanted) try { val (n, live) = numbers(id); got[id] = n; if (!live) old = n.at } catch (x: BizProblem) { trouble += x.message.orEmpty() }
        val line = if (got.isEmpty()) "" else BizTalk.answer(a.copy(who = got.keys.toSet()), got, ta)
        return listOfNotNull(line.takeIf { it.isNotBlank() }, old?.let { BizTalk.aged(it, java.time.ZoneId.systemDefault(), ta) }, trouble.distinct().joinToString(" ").takeIf { it.isNotBlank() }).joinToString(" ")
    }

    private fun business(text: String, a: BizAsk, ta: Boolean) = e.runTurn(text) { onText, onStatus ->
        onStatus("Checking the business"); val t = answer(a, ta); onText(t); hushed(text, t, Tools.BUSINESS)
    }

    suspend fun bizTool(question: String): String {
        val today = java.time.LocalDate.now(); val have = ready(); if (have.isEmpty()) return BizTalk.notYet(BizSite.careva)
        val a = BizWords.parse(question, today, have) ?: BizWords.span(question, today).let { (x, y, s) -> BizAsk(have, "all", x, y, s) }
        return answer(a, Lang.isTamil(question))
    }

    private fun hushed(text: String, t: String, tool: String) = Turn(t, listOf(Msg.user(text), Msg.assistant(Jarvis.HUSH)), "phone", tool, hush = true)

    // ---------- 4. who still waits for an answer ----------

    private data class Follow(val keys: List<String>, val i: Int, val ready: Boolean, val at: Long, val sendAll: Boolean = false)
    private var follow: Follow? = null
    val chatsOn: Boolean get() = e.settings.value.followUps

    /** A message arrived. [mine] is set when the newest line in it is the owner's own. */
    fun came(pkg: String, title: String, text: String, at: Long, group: Boolean, mine: Boolean) {
        if (!e.settings.value.followUps || pkg !in Chats.apps) return
        if (mine) { if (waiting.answered(pkg, title)) save(FOLLOW); return }
        val was = waiting.all.size
        if (waiting.came(pkg, title, text, at, group) != null) { save(FOLLOW); if (waiting.all.size != was) log("someone wrote") }
    }
    fun gone(pkg: String, title: String) { if (e.settings.value.followUps && pkg in Chats.apps) { waiting.seen(pkg, title); save(FOLLOW) } }
    /** The owner answered: through JARVIS, or by pressing Send in the chat. */
    fun answered(pkg: String?, name: String) { if (waiting.answered(pkg, name)) { save(FOLLOW); log("answered") } }

    private suspend fun ready(w: Waiting): Waiting {
        if (w.draft.isNotBlank()) return w
        val s = e.settings.value; val theirs = w.theirs.joinToString("\n") { it.text }
        val private = Chats.delicate(theirs) || com.jithish.jarvis.core.PrivacyFilter(s.privateWords).reason(theirs) != null
        val brain = if (private || !s.followCloud || !s.hasCloudKey) null else runCatching { e.brain.complete(listOf(Msg.system(Drafts.system(e.memory.all.filter { it.kind == "way" }.map { it.text })), Msg.user(Drafts.ask(w))), emptyList(), {}, temperature = 0.5, unasked = true) }.getOrNull()
        val t = (brain as? BrainResult.Ok)?.let { Drafts.fit(it.text) }
        waiting.draft(w.key, t ?: Drafts.simple(w), if (t != null) "brain" else "phone"); save(FOLLOW)
        return waiting.all.first { it.key == w.key }
    }

    /** Once a minute: mentions, once and all together, whoever has waited long enough. */
    suspend fun tick() {
        val s = e.settings.value
        if (!s.followUps || NotificationReader.instance == null || busy || !e.idle) return
        val due = waiting.due(s.followMinutes, java.time.ZonedDateTime.now()); if (due.isEmpty()) return
        waiting.told(due.map { it.key }); save(FOLLOW)
        val l = due.map { ready(it) }; log("mention ${l.size}")
        val awake = context.getSystemService(android.os.PowerManager::class.java).isInteractive
        e.follow(FollowTalk.locked(l.size), if (awake && !e.sensors.locked()) FollowTalk.heads(l, who) else null)
        follow = Follow(l.map { it.key }, 0, false, now())
    }

    private fun talkOf(text: String, word: FollowWord, ta: Boolean) = e.runTurn(text, listenAfter = true) { onText, onStatus ->
        val t = if (e.sensors.locked()) LOCKED else { onStatus("Checking who's waiting"); reply(word, ta) }
        onText(t); hushed(text, t, Tools.WAITING)
    }

    /** "Reply to Ravi I'll come at six": their own words, so they go at once. */
    private fun replyTo(text: String, w: Waiting, words: String, ta: Boolean) = e.runTurn(text, listenAfter = words.isEmpty()) { onText, onStatus ->
        val t = when {
            e.sensors.locked() -> LOCKED
            words.isEmpty() -> { val r = ready(w); follow = Follow(listOf(r.key), 0, true, now()); FollowTalk.one(r, now(), ta) }
            else -> { onStatus("Replying to ${w.who}"); waiting.draft(w.key, words, "owner"); send(waiting.all.first { it.key == w.key }) }
        }
        onText(t); hushed(text, t, Tools.WAITING)
    }

    suspend fun waitingTool(): String = if (!e.settings.value.followUps) "Follow-ups are switched off. You can turn them on under Replies." else reply(FollowWord.Who, false)

    private fun current(f: Follow) = f.keys.drop(f.i).firstNotNullOfOrNull { k -> waiting.all.firstOrNull { it.key == k } }
    private suspend fun next(f: Follow, from: Int, before: String, ta: Boolean): String {
        val left = f.keys.drop(from).filter { k -> waiting.all.any { it.key == k } }
        if (left.isEmpty()) { follow = null; return "$before " + if (ta) "அவ்வளவுதான்." else "That's everyone." }
        val w = ready(waiting.all.first { it.key == left[0] }); follow = Follow(left, 0, true, now()); return "$before ${FollowTalk.one(w, now(), ta)}"
    }

    private suspend fun reply(word: FollowWord, ta: Boolean): String {
        if (word is FollowWord.Who) {
            if (NotificationReader.instance == null) { e.needs("notifications", false); return "I need to see your notifications for that. Turn it on under Check-up." }
            val l = waiting.open(); if (l.isEmpty()) { follow = null; return FollowTalk.none(who, ta) }
            follow = Follow(l.map { it.key }, 0, false, now()); if (e.activityVisible) e.show(UiEvent.Replies); return FollowTalk.list(l, now(), ta)
        }
        val f = follow ?: return FollowTalk.none(who, ta); val w = current(f) ?: run { follow = null; return FollowTalk.none(who, ta) }
        return when (word) {
            FollowWord.Read -> next(f, 0, "", ta).trim()
            is FollowWord.Send -> {
                if (word.all) {
                    val l = f.keys.mapNotNull { k -> waiting.all.firstOrNull { it.key == k } }.map { ready(it) }
                    // Nothing goes out that the owner hasn't heard: the first "send all" reads them, the second sends.
                    if (!f.sendAll) { follow = f.copy(ready = true, at = now(), sendAll = true); return (if (ta) "இவை போகும்: " else "These would go: ") + l.joinToString(" ") { "${it.who}: \"${it.draft}\"" } + if (ta) " எல்லாம் அனுப்பட்டுமா?" else " Shall I send them all?" }
                    follow = null; return l.map { send(it) }.joinToString(" ")
                }
                if (f.sendAll && word.who.isBlank()) { follow = null; return f.keys.mapNotNull { k -> waiting.all.firstOrNull { it.key == k } }.map { send(it) }.joinToString(" ") }
                val to = if (word.who.isBlank()) w else waiting.find(word.who) ?: return "Nobody called ${word.who} is waiting, that I know of."
                if (to.draft.isBlank()) { val r = ready(to); follow = Follow(listOf(r.key) + f.keys.filter { it != r.key }, 0, true, now()); return FollowTalk.one(r, now(), ta) }
                val done = send(to); if (ToolTalk.failed(done)) { follow = f.copy(at = now()); done } else next(f.copy(keys = f.keys.filter { it != to.key }), 0, done, ta).trim()
            }
            is FollowWord.Change -> { waiting.draft(w.key, word.text, "owner"); save(FOLLOW); follow = f.copy(ready = true, at = now(), sendAll = false); if (ta) "${w.who}-க்கு: \"${word.text}\" அனுப்பட்டுமா?" else "To ${w.who}: \"${word.text}\" Shall I send it?" }
            FollowWord.Skip -> { val i = f.keys.indexOf(w.key); if (!f.ready && f.i == 0) { follow = null; if (ta) "சரி, பிறகு பார்க்கலாம்." else "Okay, they'll be under Replies." } else next(f, i + 1, if (ta) "சரி." else "Skipped.", ta) }
            FollowWord.Mute -> { waiting.mute(w.key); save(FOLLOW); next(f, 0, "I won't mention ${w.who} again.", ta) }
            FollowWord.Stop -> { follow = null; if (ta) "சரி." else "Okay, $who." }
            FollowWord.Who -> ""
        }
    }

    /** Sends one reply, on the owner's word, and only to the person who wrote. */
    suspend fun send(w: Waiting): String {
        val t = w.draft.trim(); if (t.isEmpty()) return "There's no reply to send yet."
        val direct = NotificationReader.instance?.answer(w.who, t, listOf(w.pkg))
        val out = when {
            direct != null -> "Sent to ${w.who} on ${w.app}."
            w.pkg.startsWith("com.whatsapp") || Chats.sms(w.pkg) -> e.act(ToolCall("reply", Tools.MESSAGE, "{\"to\":${JsonPrimitive(w.who)},\"text\":${JsonPrimitive(t)},\"app\":\"${if (Chats.sms(w.pkg)) "sms" else "whatsapp"}\"}")).let { if (it.startsWith("Sent to")) "Sent to ${w.who} on ${w.app}." else it }
            else -> { e.ownerAsked("send the reply to ${w.who}"); e.startLive("Open ${w.app}, open the chat with \"${w.who}\", type exactly this message and send it: \"$t\". Check that the right chat is open before you send.", false) }
        }
        if (!ToolTalk.failed(out) && (out.startsWith("Sent") || out.startsWith("On it"))) { waiting.answered(w.pkg, w.who); save(FOLLOW); log("reply sent") }
        return out
    }

    fun editDraft(key: String, text: String) { waiting.draft(key, text, "owner"); save(FOLLOW) }
    fun prepare(key: String) = scope.launch { waiting.all.firstOrNull { it.key == key }?.let { ready(it) } }
    fun skip(key: String) { waiting.drop(key); save(FOLLOW) }
    fun quiet(key: String) { waiting.mute(key); save(FOLLOW) }
    fun unmute(name: String) { waiting.unmute(name); save(FOLLOW) }
    fun sendFromPage(key: String, done: (String) -> Unit) = scope.launch { waiting.all.firstOrNull { it.key == key }?.let { done(send(it)) } }

    companion object {
        private const val MIN = 60_000L
        private const val LESSONS = "lessons_v1"
        private const val JOBS = "taught_v1"
        private const val FOLLOW = "follow_v1"
        private const val QUIET = "follow_quiet_v1"
        const val HERE = "learner"
        /** Ends the question of a shown job, which its own panel asks. */
        const val SHOWN_ASK = ", as you showed me."
        const val LOCKED = "Unlock your phone first, then ask me again."
    }
}
