package com.jithish.jarvis.core

import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/*
 * 3.1.0: learning a job by watching. The owner says "watch me pay the EB bill", does it once by
 * hand, and says "done". JARVIS keeps the steps, not a recording, and works them again when asked.
 * Passwords, PINs, codes and card numbers are never kept: at those steps it stops and waits for the
 * owner. A step that pays or deletes still asks for the one quick yes, every time.
 */

/** How to find the same thing again on another day's screen. */
@Serializable
data class Mark(val id: String = "", val label: String = "", val kind: String = "", val x: Float = 0.5f, val y: Float = 0.5f, /** The only thing with this id on its screen. */ val only: Boolean = false, /** For a switch or a tick box: how they left it. */ val turned: Boolean? = null)

/**
 * One step the owner showed. [act]: open, tap, hold, type, scroll, back, home, owner (their secret
 * part) or see (a screen they got to without anything JARVIS could notice).
 */
@Serializable
data class JobStep(val act: String, val app: String = "", val pkg: String = "", val mark: Mark? = null, val text: String = "", /** Not empty: ask the owner for it each time, by this name. */ val ask: String = "", val see: List<String> = emptyList()) {
    fun line(): String = when (act) {
        "open" -> "Open $app"
        "tap" -> when (mark?.turned) { true -> "Turn on ${where()}"; false -> "Turn off ${where()}"; null -> "Tap ${where()}" }
        "hold" -> "Hold ${where()}"
        "type" -> if (ask.isNotEmpty()) "Type the ${ask.lowercase()} (I ask you each time)" else "Type \u201C${text.take(60)}\u201D" + (mark?.label?.takeIf { it.isNotEmpty() }?.let { " in $it" } ?: "")
        "scroll" -> if (text == "up") "Scroll up" else "Scroll down"
        "back" -> "Go back"
        "home" -> "Go to the home screen"
        "owner" -> "You: ${text.ifBlank { "your part" }}"
        "see" -> "Get to the page with ${see.take(2).joinToString(" and ") { "\u201C$it\u201D" }}"
        else -> act
    }
    private fun where() = mark?.label?.takeIf { it.isNotEmpty() }?.let { "\u201C$it\u201D" } ?: mark?.id?.substringAfterLast('/')?.replace('_', ' ')?.takeIf { it.isNotBlank() }?.let { "the $it button" } ?: "the same spot"
}

@Serializable
data class TaughtJob(val id: Long, val name: String, val steps: List<JobStep>, val at: Long, val used: Int = 0, val worked: Boolean = true) {
    val asks: List<String> get() = steps.map { it.ask }.filter { it.isNotEmpty() }.distinct()
    /** The steps in plain words, for the page and for finishing the job by eye. */
    fun lines() = steps.map { it.line() }
}

/** What must never be kept from a taught job. */
object Secrets {
    private val I = RegexOption.IGNORE_CASE
    private val harmless = Regex("""amount|price|qty|quantity|how many|age|year|phone|mobile|contact|whatsapp|pin ?code|postal|zip|house|door|flat|room|consumer|customer|service (?:no|number)|bill|order|reference|date|time|km|kg|₹|rs\b|தொகை|எண்ணிக்கை|தொலைபேசி|மொபைல்""", I)
    private val keypadOk = Regex("""calc|dialer|dial|clock|deskclock|alarm|contacts|telecom""", I)
    private val bank = Regex("""(?:^|\.)(?:sbi|hdfc|icici|axis|kotak|canara|indusind|yesbank|idfc|idbi|iob|tmb|kvb|cub|rbl|pnb|bob|unionbank|indianbank|federal)[a-z]*|bank|npci|upi\.security|authenticator|keepass|lastpass|bitwarden|1password|dashlane|vault|password|autofill|credential|digilocker|aadhaar|mparivahan""", I)
    /** The places where only the owner acts. Shopping and wallet apps are fine; their PIN pages aren't. */
    fun closed(pkg: String) = bank.containsMatchIn(pkg)

    fun box(label: String, password: Boolean) = password || label.length < 60 && AgentRisk.secret.containsMatchIn(label)

    /** A card number, a one-time code or a PIN, by its looks, also when each box takes one digit. */
    fun value(text: String, label: String): Boolean {
        val d = text.filter { it.isDigit() }; val bare = text.trim().all { it.isDigit() || it == ' ' || it == '-' }
        if (Regex("""(?<!\d)(?:\d[ -]?){13,19}(?!\d)""").containsMatchIn(text)) return !Regex("consumer|customer|service|reference", I).containsMatchIn(label)
        return bare && d.length in 1..8 && !harmless.containsMatchIn(label)
    }

    /** One key of a number pad: a PIN is tapped this way, so none are kept, except where numbers are the point. */
    fun key(pkg: String, label: String) = Regex("""\d|[0-9] ?[A-Z]{3,4}""").matches(label.trim()) && !keypadOk.containsMatchIn(pkg)

    /** Words safe to keep as a landmark: short, no numbers, no codes. */
    fun landmark(s: String) = s.length in 2..28 && s.none { it.isDigit() } && !s.contains('@') && !AgentRisk.secret.containsMatchIn(s)
}

/** Turns what happens on the screen while the owner shows a job into steps. Pure, so it's tested without a phone. */
class Watcher(private val own: String = "com.jithish.jarvis", private val launchers: (String) -> Boolean = { Regex("launcher|\\.home$|trebuchet|miui\\.home|nexuslauncher", RegexOption.IGNORE_CASE).containsMatchIn(it) }, private val now: () -> Long = System::currentTimeMillis) {
    private val steps = mutableListOf<JobStep>()
    private var pkg = ""; private var app = ""
    private var acted = 0L
    private var typing: JobStep? = null
    private val pages = ArrayDeque<Set<String>>()
    private var skipped = false

    val count: Int get() = steps.size + if (typing != null) 1 else 0
    val last: String get() = (typing ?: steps.lastOrNull())?.line().orEmpty()
    /** A part was the owner's own, so nothing of it was kept. */
    val hid: Boolean get() = skipped

    private fun add(s: JobStep) { flush(); if (steps.size < MAX && !(s.act in setOf("owner", "see", "home") && steps.lastOrNull()?.act == s.act)) steps += s }
    private fun flush() { typing?.let { t -> typing = null; if (steps.size < MAX) steps += t } }
    private fun quiet(p: String) = p.isEmpty() || p == own || Regex("inputmethod|keyboard|swiftkey|gboard|honeyboard|systemui", RegexOption.IGNORE_CASE).containsMatchIn(p)
    private fun owner(what: String) { skipped = true; add(JobStep("owner", app, pkg, text = what)) }

    private var calmTill = 0L
    private var iconAt = Long.MIN_VALUE / 2
    /** The app they just opened from its icon, when nothing has been done in it yet: JARVIS starts it afresh, as it will when it repeats the job. One opened from a link or a notification is left where it is. */
    fun justOpened(): String? = steps.lastOrNull()?.takeIf { typing == null && now() - iconAt < 4_000 && it.act == "open" && it.pkg == pkg && !Secrets.closed(it.pkg) }?.pkg
    /** What moves in the next moments is that fresh start, not something the owner did. */
    fun afresh(ms: Long = 2_600) { calmTill = now() + ms; pages.clear() }

    /** The screen as it stands after something changed. */
    fun screen(p: String, name: String, labels: List<String>) {
        if (quiet(p)) return
        val home = launchers(p)
        val marks = if (home) emptySet() else labels.map { it.trim() }.filter(Secrets::landmark).take(12).toSet()
        if (p != pkg) {
            val byTap = now() - acted < 3_500 && pkg.isNotEmpty() && !launchers(pkg)
            pkg = p; app = name; pages.clear()
            if (home) { if (steps.isNotEmpty() && !byTap) add(JobStep("home")) }
            else {
                if (!byTap) { if (steps.lastOrNull()?.act == "home") steps.removeAt(steps.size - 1); add(JobStep("open", name, p)) }
                if (Secrets.closed(p)) owner("your part in $name")
            }
            if (marks.isNotEmpty()) pages.addLast(marks)
            return
        }
        if (home || Secrets.closed(p) || marks.size < 2) return
        if (now() < calmTill) { pages.clear(); pages.addLast(marks); return }
        val here = pages.lastOrNull() ?: run { pages.addLast(marks); return }
        if (alike(here, marks) > 0.45) { pages[pages.size - 1] = marks; return }
        if (now() - acted > 3_500) {
            val before = pages.dropLast(1).indexOfLast { alike(it, marks) > 0.6 }
            if (before >= 0) { add(JobStep("back", app, pkg)); while (pages.size > before + 1) pages.removeLast(); return }
            add(JobStep("see", app, pkg, see = marks.take(4)))
        }
        pages.addLast(marks); while (pages.size > 8) pages.removeFirst()
    }

    fun tap(p: String, mark: Mark, long: Boolean = false) {
        // The phone's own Back and Home buttons, where they're shown as buttons.
        if (p.contains("systemui")) { val l = mark.label.lowercase(); val id = mark.id.substringAfterLast('/'); if (l == "back" || id == "back") back() else if (l == "home" || id == "home" || id == "home_button") { acted = 0 }; return }
        if (launchers(p)) iconAt = now()
        if (quiet(p) || launchers(p)) return
        if (Secrets.closed(p)) return
        if (Secrets.key(p, mark.label)) { if (typing?.act == "owner" || steps.lastOrNull()?.act == "owner") return; owner("type your PIN or code"); acted = now(); return }
        acted = now()
        val clean = mark.copy(label = mark.label.replace(Regex("""\s+"""), " ").trim().take(60).let { if (it.count(Char::isDigit) >= 4 && Secrets.value(it, "")) "" else it })
        if (clean.id.isEmpty() && clean.label.isEmpty() && mark.x == 0.5f && mark.y == 0.5f) return
        // Pressing into a box only gets it ready for typing.
        if (clean.kind == "field") return
        add(JobStep(if (long) "hold" else "tap", app, p, clean))
    }

    /** How the switch they just tapped ended up, read a moment later. */
    fun turned(p: String, mark: Mark, on: Boolean) { val i = steps.indexOfLast { it.act == "tap" }; val m = steps.getOrNull(i)?.mark ?: return; if (i >= steps.size - 2 && steps[i].pkg == p && m.x == mark.x && m.y == mark.y && m.kind != "field") steps[i] = steps[i].copy(mark = m.copy(kind = "switch", turned = on)) }

    fun type(p: String, mark: Mark, text: String, password: Boolean) {
        if (quiet(p) || launchers(p) || Secrets.closed(p)) return
        acted = now()
        if (Secrets.box(mark.label, password) || Secrets.value(text, mark.label)) {
            // A number still being typed may look like a code for a moment: what was kept of it goes too.
            if (typing?.mark?.same(mark) == true) typing = null
            owner(if (password) "type your password" else AgentRisk.secret.find(mark.label)?.value?.lowercase()?.let { "type your $it" } ?: "type your code"); return
        }
        if (steps.lastOrNull()?.act == "owner" && steps.last().text.startsWith("type your code") && text.length <= 8 && text.all { it.isDigit() }) return
        val money = Regex("""amount|price|தொகை|₹""", RegexOption.IGNORE_CASE).containsMatchIn(mark.label)
        val t = typing
        if (text.isEmpty()) { if (t?.mark?.same(mark) == true) typing = null; return }
        if (t != null && t.mark?.same(mark) != true) flush()
        typing = JobStep("type", app, p, mark.copy(label = mark.label.take(60)), text.take(500), ask = if (money) "Amount" else "")
    }

    fun scroll(p: String, down: Boolean) {
        if (quiet(p) || launchers(p) || Secrets.closed(p)) return
        val s = JobStep("scroll", app, p, text = if (down) "down" else "up")
        if (steps.lastOrNull() != s && typing == null && count > 0) add(s)
    }

    fun back() { acted = now(); if (count > 0) add(JobStep("back", app, pkg)); if (pages.size > 1) pages.removeLast() }

    /** The job as shown, without trailing looks around; null when there's nothing to repeat. */
    fun finish(name: String, id: Long): TaughtJob? {
        flush()
        val s = steps.toMutableList()
        while (s.isNotEmpty() && s.last().act in setOf("home", "back", "scroll", "see")) s.removeAt(s.size - 1)
        if (s.none { it.act in setOf("tap", "hold", "type", "open") }) return null
        return TaughtJob(id, name.trim().trimEnd('.').replaceFirstChar(Char::uppercase), s, now())
    }

    companion object {
        const val MAX = 60
        private fun alike(a: Set<String>, b: Set<String>): Double = if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / minOf(a.size, b.size)
        private fun Mark.same(o: Mark) = if (id.isNotEmpty() && o.id.isNotEmpty()) id == o.id && (label == o.label || only && o.only) else label == o.label && kotlin.math.abs(y - o.y) < 0.06f
    }
}

/** The words that start and end a lesson. */
object Teach {
    private val I = RegexOption.IGNORE_CASE
    private const val HEY = """^(?:hey\s+)?(?:jarvis[,\s]+)?(?:(?:ok|okay|now|please)[,\s]+)*"""
    private val start = listOf(
        Regex("""$HEY(?:watch|see|look at)\s+(?:me|how i)\s+(?!on\b|in\b|with\b)(.{3,80})$""", I),
        Regex("""$HEY(?:let me|i(?:['’]ll| will)|i(?:['’]m| am) going to|i want to)\s+(?:show|teach)\s+you\s+(?:how\s+to\s+|to\s+|how\s+i\s+)?(.{3,80})$""", I),
        Regex("""$HEY(?:learn|record)\s+(?:how\s+(?:to|i)\s+|this(?:\s+job)?\s*[:,]\s*)(.{3,80})$""", I),
        Regex("""$HEY(?:naan|நான்)\s+(.{3,60}?)\s*(?:pandr?atha|panratha|pannuradha|seiyr?atha|செய்[றவ]தை?|பண்[ணற]\S*தை?)\s+(?:paaru?|pathuko|paathuko|kathuko|பாரு?|பார்|பாத்துக்கோ|கத்துக்கோ)[\s.]*$""", I),
        Regex("""$HEY(.{3,60}?)\s+(?:eppadi|epdi|எப்படி)\s*(?:nu|-nu|ன்னு|னு|என்று)?\s*(?:kaa?tt?uren|kaamikk?iren|solli\s*(?:tharen|tharren|kudukk?uren)|காட்டுறேன்|காட்டுகிறேன்|காமிக்கிறேன்|சொல்லித்\s?தர\S+|சொல்லி\s?குடுக்\S+)[\s.]*$""", I),
    )
    private val bare = Regex("""$HEY(?:(?:watch|see)(?:\s+(?:me|this|and learn|me and learn|and remember))|let me (?:show|teach) you(?: something| this)?|i(?:['’]ll| will) (?:show|teach) you(?: something| this)?|learn (?:this|from me)(?: job)?|(?:naan\s+)?(?:seiyr?atha|pandr?atha|panratha)\s+(?:paaru?|pathuko|paathuko|kathuko)|(?:paathu|paththu)\s*kath?uko|(?:நான்\s+)?(?:செய்[றவ]தை?|பண்[ணற]\S*தை?)\s+(?:பாரு?|பார்|பாத்துக்கோ|கத்துக்கோ)|பாத்து\s*கத்துக்கோ)[\s.]*$""", I)
    private val over = Regex("""$HEY(?:done|i(?:['’]m| am) done|that(?:['’]s| is) (?:it|all|how(?: it['’]?s done| you do it)?)|finished|i(?:['’]ve| have) finished|stop watching|you(?:['’]ve| have) got it|got it\??|save it|mudin?j(?:idhu|uthu|ithu|udhu)|mudichi?ten|mudichitten|avlo\s*(?:dhaan|thaan|than)|முடிஞ்சது|முடிஞ்சுது|முடிச்சிட்டேன்|முடிச்சுட்டேன்|அவ்ளோ\s*தான்|அவ்வளவு\s*தான்)[\s.!]*$""", I)
    private val drop = Regex("""$HEY(?:cancel(?: that| it| watching)?|don['’]t (?:learn|save|watch|keep) (?:this|that|it)|forget (?:it|this|that)|never ?mind|start (?:over|again)|venaa?m|vendaa?m|வேணாம்|வேண்டாம்)[\s.!]*$""", I)
    private val notJob = Regex("""^(?:a |the |some )?(?:movie|video|film|show|tv|match|cricket|news|game|dance|sing|this space|carefully|now|please|what|something)\b""", I)

    /** The name of the job to watch; "" when they didn't name it; null when it isn't about teaching. */
    fun start(text: String): String? {
        val t = text.trim().trimEnd('.', '!'); if (t.length > 140 || t.endsWith("?")) return null
        if (bare.matches(t)) return ""
        for (r in start) r.find(t)?.let { m -> val n = m.groupValues[1].trim().trim(',', '"').trim(); if (n.length >= 3 && !notJob.containsMatchIn(n)) return n }
        return null
    }
    fun done(text: String) = over.matches(text.trim())
    fun cancelled(text: String) = drop.matches(text.trim())
}

class TaughtBook(initial: List<TaughtJob> = emptyList()) {
    private val list = initial.toMutableList()
    val all: List<TaughtJob> get() = list.toList()
    val names: List<String> get() = list.map { it.name }
    fun nextId() = (list.maxOfOrNull { it.id } ?: 0) + 1

    fun add(j: TaughtJob) { list.removeAll { it.id == j.id || LessonBook.sound(it.name) == LessonBook.sound(j.name) }; list += j; while (list.size > 60) list.removeAt(0) }
    fun remove(id: Long) = list.removeAll { it.id == id }
    fun update(id: Long, f: (TaughtJob) -> TaughtJob) { val i = list.indexOfFirst { it.id == id }; if (i >= 0) list[i] = f(list[i]) }
    fun rename(id: Long, name: String): Boolean { val n = name.trim(); if (n.length < 3 || n.length > 80 || !LessonBook.canStandFor(n)) return false; update(id) { it.copy(name = n) }; return true }
    /** Leaves one step out; a job never loses its last one. */
    fun dropStep(id: Long, at: Int) = update(id) { j -> if (j.steps.size > 1 && at in j.steps.indices) j.copy(steps = j.steps.filterIndexed { i, _ -> i != at }) else j }
    fun ask(id: Long, at: Int, each: Boolean) = update(id) { j -> j.copy(steps = j.steps.mapIndexed { i, s -> if (i == at && s.act == "type") s.copy(ask = if (each) s.mark?.label?.takeIf { it.isNotBlank() } ?: "text" else "") else s }) }
    fun ran(id: Long, ok: Boolean) = update(id) { it.copy(used = it.used + 1, worked = ok) }
    fun clear() = list.clear()

    private val lead = Regex("""^(?:do|run|start|repeat|redo|perform)\s+(?:the\s+)?(?:job\s+)?""", RegexOption.IGNORE_CASE)
    private val filler = setOf("the", "a", "an", "my", "for", "me", "again", "now", "job", "that", "you", "learnt", "learned", "i", "taught", "showed", "way", "please", "pannu", "pannunga", "podu", "seiyu", "marupadiyum", "thirumba").map(Translit::key).toSet()
    private fun words(s: String) = LessonBook.sound(s).split(' ').filter { it.isNotEmpty() && it !in filler }

    /** The job the owner names, said nearly the way it was taught. Every word of it has to be there and nothing else. */
    fun find(text: String): TaughtJob? {
        val said = words(Orders.clean(text).replace(lead, "")); if (said.isEmpty()) return null
        return list.lastOrNull { j -> val w = words(j.name); w.isNotEmpty() && (w == said || w.size >= 2 && w.sorted() == said.sorted()) }
    }
    fun named(name: String): TaughtJob? = find(name) ?: words(name).toSet().let { w -> if (w.isEmpty()) null else list.map { it to words(it.name).toSet() }.filter { (_, n) -> n.intersect(w).size * 2 > maxOf(n.size, w.size) }.maxByOrNull { (_, n) -> n.intersect(w).size }?.first }

    fun toJson(): String = JarvisJson.encodeToString(ListSerializer(TaughtJob.serializer()), list)
    companion object { fun fromJson(json: String?) = TaughtBook(runCatching { JarvisJson.decodeFromString(ListSerializer(TaughtJob.serializer()), json ?: "[]") }.getOrDefault(emptyList())) }
}

/** Finds the taught thing on the screen in front. */
object Finder {
    /** What a tap did to a switch in the same row: how it stands now, or null when nothing there turned. */
    fun turned(m: Mark, before: ScreenView, after: ScreenView, h: Int): Boolean? {
        if (before.app != after.app) return null
        fun mid(n: UiNode) = (n.top + n.bottom) / 2.0 / h.coerceAtLeast(1)
        fun inRow(v: ScreenView) = v.nodes.filter { it.checked != null && kotlin.math.abs(mid(it) - m.y) < 0.035 }
        val want = norm(m.label); if (want.isNotEmpty() && after.nodes.none { norm(it.label) == want && kotlin.math.abs(mid(it) - m.y) < 0.05 }) return null
        val a = inRow(before).singleOrNull() ?: return null; val b = inRow(after).singleOrNull() ?: return null
        return b.checked.takeIf { it != a.checked }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("""\s+"""), " ").trim()
    private fun noNumbers(s: String) = norm(s).replace(Regex("""\d[\d,.]*"""), "#")

    fun find(m: Mark, view: ScreenView, w: Int, h: Int): UiNode? {
        val want = norm(m.label); val sameId = if (m.id.isEmpty()) emptyList() else view.nodes.filter { it.viewId == m.id }
        fun near(n: UiNode): Double { val dx = ((n.left + n.right) / 2.0 / w.coerceAtLeast(1)) - m.x; val dy = ((n.top + n.bottom) / 2.0 / h.coerceAtLeast(1)) - m.y; return kotlin.math.hypot(dx, dy) }
        fun middle(n: UiNode) = (n.top + n.bottom) / 2.0 / h.coerceAtLeast(1)
        // A switch often has no words of its own: they stand in the same row.
        val rows = if (m.kind == "switch" && want.isNotEmpty()) view.nodes.filter { norm(it.label) == want }.map(::middle) else emptyList()
        var best: UiNode? = null; var top = 0.0
        for (n in view.nodes) {
            if (m.kind == "field" && !n.editable) continue
            // A switch is only itself: never the page of the same name, nor a list that mentions it.
            if (m.kind == "switch" && m.turned != null && n.checked == null) continue
            val has = norm(n.label); val id = m.id.isNotEmpty() && n.viewId == m.id
            var s = when {
                n.checked != null && has.isEmpty() && rows.any { kotlin.math.abs(it - middle(n)) < 0.035 } -> 62.0
                want.isEmpty() -> if (id) 40.0 else 0.0
                has == want -> 62.0
                has.isNotEmpty() && noNumbers(has) == noNumbers(want) && '#' in noNumbers(want) -> 50.0
                want.length >= 4 && (has.startsWith("$want ") || has.startsWith("$want,")) && near(n) < 0.35 -> 46.0
                has.isNotEmpty() && !n.editable && !(id && m.only && sameId.size == 1) -> 0.0
                else -> 0.0
            }
            if (m.kind == "switch" && n.checked != null && s >= 60) s += 25
            if (id) s += if (sameId.size == 1 && m.only) 46.0 else 14.0
            if (s <= 0.0) { if (want.isEmpty() && m.id.isEmpty() && n.clickable && near(n) < 0.04) s = 46.0 - near(n) * 100 else continue }
            if (m.kind == "field" && n.editable && s < 46 && view.nodes.count { it.editable } == 1) s += 30
            s += (1 - near(n).coerceAtMost(1.0)) * 10 + if (n.clickable) 3 else 0
            if (s > top) { top = s; best = n }
        }
        // A box with no name to go by: the only one there is.
        if (top < 45 && m.kind == "field") view.nodes.filter { it.editable && !it.password }.let { if (it.size == 1) return it[0] }
        return best?.takeIf { top >= 45 }
    }
}

/** How a run of a taught job ended. */
sealed class JobEnd {
    data object Done : JobEnd()
    data object Stopped : JobEnd()
    /** The owner said no to paying or deleting. */
    data object Refused : JobEnd()
    /** The owner's own part (a PIN, a password): carry on at [next] once they've done it. */
    data class Yours(val what: String, val next: Int) : JobEnd()
    /** Step [at] wasn't there: finish the rest by eye with [goal]. */
    data class Lost(val at: Int, val step: String, val goal: String) : JobEnd()
}

/** Works a taught job again, step by step, on whatever the screen looks like today. */
class Replay(
    private val job: TaughtJob,
    private val values: Map<String, String>,
    private val observe: suspend () -> ScreenView,
    private val size: () -> Pair<Int, Int>,
    private val act: suspend (AgentStep, ScreenView) -> String,
    private val open: suspend (JobStep) -> Boolean,
    private val confirm: suspend (String) -> Boolean,
    private val onStep: (Int, Int, String) -> Unit = { _, _, _ -> },
    rules: AskRules = AskRules(),
    private val patienceMs: Long = 9_000,
    private val tick: Long = 450,
    /** 4.1.0: one quick look, without waiting for a page that's still empty. */
    private val glance: suspend () -> ScreenView = observe,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val moved: (() -> Long)? = null,
) {
    @Volatile private var stopped = false
    fun stop() { stopped = true }
    private val yes = JobYes(rules)
    // The owner showed every step themselves, so sending what they showed needs no second word.
    private val owner = "send " + job.name
    /** 3.2.0: things it pressed that changed nothing on the screen, so "done" isn't said as if they had. */
    val quiet = mutableListOf<String>()

    suspend fun run(from: Int = 0): JobEnd {
        var i = from
        while (i < job.steps.size) {
            if (stopped) return JobEnd.Stopped
            val s = job.steps[i]
            onStep(i + 1, job.steps.size, s.line())
            when (s.act) {
                "open" -> { val was = observe(); began = clock(); if (!open(s)) return lost(i); ready(AgentStep.OpenApp(s.text), was, i, there = true) }
                "back" -> { val was = observe(); began = clock(); act(AgentStep.Back, was); ready(AgentStep.Back, was, i) }
                "home" -> { val was = observe(); began = clock(); act(AgentStep.Home, was); ready(AgentStep.Home, was, i) }
                "scroll" -> act(AgentStep.Scroll(s.text != "up"), observe())
                "owner" -> return JobEnd.Yours(s.text, i + 1)
                "see" -> Unit
                "tap", "hold", "type" -> {
                    val mark = s.mark ?: Mark()
                    val (view, node) = look(mark, i) ?: if (skippable(i)) { i++; continue } else return lost(i)
                    // Already the way they left it: a tap would undo it.
                    if (s.act == "tap" && mark.turned != null && node.checked == mark.turned) { i++; continue }
                    val step = when (s.act) { "hold" -> AgentStep.LongPress(node.id); "type" -> AgentStep.Type(node.id, if (s.ask.isNotEmpty()) values[s.ask] ?: s.text else s.text); else -> AgentStep.Tap(node.id) }
                    AgentRisk.blocked(step, view)?.let { return JobEnd.Yours(it, i + 1) }
                    yes.question(step, view, owner)?.let { q -> if (!confirm(if (quiet.isEmpty()) q else "Nothing changed when I tapped ${quiet.takeLast(2).joinToString(" and ") { "\"$it\"" }}. $q")) return if (stopped) JobEnd.Stopped else JobEnd.Refused; if (stopped) return JobEnd.Stopped; yes.given(step, view) }
                    began = clock(); if (Regex("didn't|there's no", RegexOption.IGNORE_CASE).containsMatchIn(act(step, view))) return lost(i)
                    ready(step, view, i)
                    // Not pressed again: a second tap could undo the first. It's said at the end instead.
                    if (step is AgentStep.Tap && !stopped && !moved(view)) quiet += mark.label.ifBlank { s.line() }
                }
            }
            i++
        }
        return JobEnd.Done
    }

/** 4.1.0: goes on the moment the next step's button is there and stands still, not when the whole page has gone quiet. */
    private var began = 0L
    private suspend fun ready(step: AgentStep, before: ScreenView, at: Int, /** The page may already have come. */ there: Boolean = false) {
        val mark = job.steps.getOrNull(at + 1)?.takeIf { it.act in setOf("tap", "type", "hold") }?.mark; val (w, h) = size()
        Ready.wait(step, if (there) ScreenView("", emptyList()) else before, mark?.let { m -> { v -> Finder.find(m, v, w, h) } }, glance, clock, { stopped }, moved = moved, since = began)
    }

    /** Whether the screen is any different from [before]; a slow page gets a moment. */
    private suspend fun moved(before: ScreenView): Boolean { val was = print(before); repeat(4) { if (stopped || print(observe()) != was) return true; delay(tick) }; return false }
    private fun print(v: ScreenView) = v.app + v.nodes.joinToString("|") { "${it.label},${it.checked},${it.top}" }

    /** Waits for it, then scrolls down and up a little to find it. */
    private suspend fun look(mark: Mark, at: Int): Pair<ScreenView, UiNode>? {
        val (w, h) = size(); var waited = 0L; var scrolls = 0; var blank = 0L; var stuck = 0
        while (!stopped) {
            val v = observe(); Finder.find(mark, v, w, h)?.let { return v to it }
            // 3.3.0: an app that is still drawing its first page isn't a page without it.
            if (v.nodes.none { it.label.isNotBlank() } && blank < patienceMs * 2) { delay(tick); blank += tick; continue }
            if (waited < patienceMs / 2 || v.nodes.none { it.scrollable } && waited < patienceMs) { delay(tick); waited += tick; if (waited > patienceMs / 3 && skippable(at, v)) return null; continue }
            if (scrolls >= 6 || v.nodes.none { it.scrollable }) return null
            // A page that didn't move may be at its end, or only slow to answer: it gets a moment and a second push.
            act(AgentStep.Scroll(scrolls < 4), v)
            if (moved(v)) { scrolls++; stuck = 0 } else if (stuck++ > 0) { if (scrolls >= 4) return null; scrolls = 4; stuck = 0 }
        }
        return null
    }

    /** A box or tip that came up only that day: what comes after it is already here. */
    private suspend fun skippable(i: Int, v: ScreenView? = null): Boolean {
        val now = job.steps[i]; if (now.act != "tap") return false
        val next = job.steps.getOrNull(i + 1)?.takeIf { it.act in setOf("tap", "type", "hold") }?.mark ?: return false
        if (next.label.isEmpty() || next.label.equals(now.mark?.label, true)) return false
        val (w, h) = size(); return Finder.find(next, v ?: observe(), w, h) != null
    }

    private fun lost(i: Int) = JobEnd.Lost(i + 1, job.steps[i].line(), goal(job, i, values))

    companion object {
        /** The rest of the job in words, for finishing it by eye. */
        fun goal(job: TaughtJob, from: Int, values: Map<String, String> = emptyMap()): String = buildString {
            append("Finish the job \"${job.name}\". The owner showed how it's done. ")
            if (from > 0) append("Already done: ${job.steps.take(from).takeLast(4).joinToString("; ") { it.line() }}. ")
            append("Still to do, in this order: ")
            append(job.steps.drop(from).joinToString("; ") { s -> if (s.ask.isNotEmpty()) "type \"${values[s.ask] ?: s.text}\" as the ${s.ask.lowercase()}" else if (s.act == "owner") "ask the owner to do their part (${s.text})" else s.line().replaceFirstChar(Char::lowercase) })
            append(". The screen looks a little different today, so find the nearest thing that does the same. Don't do anything the owner didn't show.")
        }
    }
}
