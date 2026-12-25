package com.jithish.jarvis.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.net.Socket

/*
 * 3.0.0: one pilot for the TV. It knows every way into it, tries the best one for each order,
 * finds the TV again when its address changed, wakes it, checks that it did what was asked, and
 * when it can't, says the real reason and what to do about it.
 */

/** One way of talking to the TV. */
fun interface TvWay { suspend fun act(action: String, value: String): TvDone }

/** What the phone remembers about the TV. */
data class TvSpot(val address: String = "", val name: String = "", val simpleIp: Boolean = false, val googlePin: String = "", val restCode: String = "", val mac: String = "") {
    val host get() = address.substringBefore(":").trim()
    val known get() = address.isNotBlank()
}

data class TvFound(val host: String, val label: String, val sony: Boolean, val googleTv: Boolean) { val tv get() = sony || googleTv }

/** What the phone does for the pilot; the tests put a stand-in here. */
interface TvHome {
    fun spot(): TvSpot
    suspend fun save(spot: TvSpot)
    /** What's wrong with the phone's own network, in plain words; null when it's on a Wi-Fi. */
    fun network(): String?
    suspend fun search(): List<TvFound>
    fun simpleIp(spot: TvSpot): TvEyes?
    /** Null while the phone was never paired. */
    fun google(spot: TvSpot, typing: Boolean = false): TvWay?
    suspend fun googleState(spot: TvSpot): GoogleTvRemote.State?
    fun rest(spot: TvSpot): TvWay?
    fun cast(spot: TvSpot): TvWay?
    suspend fun wake(spot: TvSpot)
    suspend fun pause(ms: Long) = delay(ms)
    // 3.5.0: playing a title by name.
    /** Finds the exact title; null when this phone has no way to. */
    val titles: TvTitles? get() = null
    /** What the phone is playing; null when nothing is, or it can't be seen. */
    fun playing(): TvPhone? = null
    /** Stops the phone, once the TV has taken over. */
    fun hushPhone() {}
    /** [text] as sound for the TV's assistant (see [TvSound]); null when no voice is there. */
    suspend fun voice(text: String): ByteArray? = null
}

/** A way in that can also look: power, volume and the network card's number. */
interface TvEyes : TvWay { suspend fun looksOn(): Boolean?; suspend fun level(): Int?; suspend fun card(): String? }

enum class TvNeed { NOTHING, SETUP, PAIR, WIFI, TURN_ON }

/** How an order went. [say] is ready to be spoken. */
data class TvReport(val ok: Boolean, val say: String, val need: TvNeed = TvNeed.NOTHING)

class TvPilot(private val home: TvHome) {
    /** The last order and when it was given, so "a bit more" means the TV. */
    @Volatile var last: TvOrder? = null; private set
    @Volatile var lastAt = 0L; private set
    /** Said while something slow is going on ("Looking for the TV"). */
    var onStep: (String) -> Unit = {}

    suspend fun run(orders: List<TvOrder>): TvReport {
        val said = mutableListOf<TvReport>()
        for (o in orders) { val r = run(o); said += r; if (!r.ok) break }
        return if (said.size == 1) said[0] else TvReport(said.all { it.ok }, said.joinToString(" ") { it.say }, said.last().need)
    }

    suspend fun run(order: TvOrder): TvReport {
        val o = tidy(order)
        // Turning it off or opening something else ends the title.
        last = o.copy(title = if (o.action in setOf("off", "open_app", "input", "channel", "watch")) "" else last?.on.orEmpty()); lastAt = System.currentTimeMillis()
        home.network()?.let { return TvReport(false, it, TvNeed.WIFI) }
        if (!home.spot().known) return TvReport(false, "I don't know your TV yet.", TvNeed.SETUP)
        if (o.action == "ready") return ready()
        if (o.action == "watch") return watch(o)

        // Opening something on a TV that's off means turning it on first.
        if (o.action in needsPicture) ensureOn()

        var r = attempt(o)
        if (r.silent) {
            // Nothing answered. It may have a new address, or be fast asleep.
            if (findAgain()) r = attempt(o)
            if (r.silent && o.action != "off") { if (wakeUp()) r = if (o.action == "on") Tried(TvDone.Ok("The TV is on.")) else attempt(o) }
        }
        return report(o, r)
    }

    /** What came of trying every way. */
    private class Tried(val best: TvDone?, val pairing: Boolean = false, val silent: Boolean = false)

    private suspend fun attempt(o: TvOrder): Tried {
        val spot = home.spot()
        var no: TvDone? = null; var pairing = false; var silent = false; var heard = false
        for (way in ways(o.action, spot)) {
            when (val d = way.act(o.action, o.value)) {
                is TvDone.Ok -> return Tried(sure(o, d))
                is TvDone.Refused -> { heard = true; no = no.takeIf { it is TvDone.Refused } ?: d }
                is TvDone.Cant -> { if (no == null || no is TvDone.NoAnswer) no = d }
                is TvDone.NotPaired -> { heard = true; pairing = true; if (no == null || no is TvDone.NoAnswer) no = d }
                is TvDone.NoAnswer -> { silent = true; if (no == null) no = d }
            }
        }
        // Only apps, searches and typing really need the Google TV link.
        if (o.action in googleOnly && spot.googlePin.isBlank()) pairing = true
        return Tried(no, pairing, silent && !heard)
    }

    private fun ways(action: String, spot: TvSpot): List<TvWay> {
        val sip = if (spot.simpleIp) home.simpleIp(spot) else null
        val google = home.google(spot, typing = action == "type")
        val rest = home.rest(spot)
        return when (action) {
            in googleOnly -> listOfNotNull(google, rest, if (action == "open_app") home.cast(spot) else null, if (google == null) sip else null)
            // Netflix doesn't listen to the Google remote, only to the TV's own buttons.
            in pressed -> if ((google as? TvStage)?.front() == NETFLIX) listOfNotNull(sip, rest, google) else listOfNotNull(google, sip, rest)
            else -> listOfNotNull(sip, rest, google)
        }.ifEmpty { listOfNotNull(home.simpleIp(spot)) }
    }

    /** Power is checked, because a TV can say yes and stay as it was. */
    private suspend fun sure(o: TvOrder, d: TvDone): TvDone {
        if (o.action != "on" && o.action != "off") return d
        val eyes = home.spot().takeIf { it.simpleIp }?.let { home.simpleIp(it) } ?: return d
        val want = o.action == "on"
        repeat(6) { val now = eyes.looksOn() ?: return d; if (now == want) return d; home.pause(700) }
        home.google(home.spot())?.act(o.action, "")
        repeat(4) { home.pause(700); if (eyes.looksOn() == want) return d }
        return TvDone.Refused(if (want) "The TV heard me but its screen stayed off." else "The TV heard me but stayed on.")
    }

    private suspend fun ensureOn() {
        val spot = home.spot(); if (!spot.simpleIp) return
        val eyes = home.simpleIp(spot) ?: return
        if (eyes.looksOn() == false) { onStep("Turning the TV on first."); eyes.act("on", ""); repeat(14) { home.pause(700); if (eyes.looksOn() == true) { home.pause(1800); return } } }
    }

    /** The router gives out new addresses now and then: look for the same TV and remember where it is. */
    suspend fun findAgain(): Boolean {
        onStep("The TV isn't at its old address. Looking for it.")
        val spot = home.spot()
        val list = home.search()
        val same = same(spot, list) ?: return false
        if (same.host == spot.host) return true
        home.save(spot.copy(address = same.host, name = spot.name.ifBlank { same.label }))
        return true
    }

    private suspend fun wakeUp(): Boolean {
        val spot = home.spot(); if (spot.mac.isBlank()) return false
        onStep("Waking the TV.")
        repeat(3) { home.wake(spot); repeat(4) { home.pause(900); val eyes = home.simpleIp(spot) ?: return@repeat; eyes.looksOn()?.let { on -> if (!on) { eyes.act("on", ""); home.pause(1500) }; return true } } }
        return false
    }

    private fun report(o: TvOrder, r: Tried): TvReport {
        val best = r.best
        if (best is TvDone.Ok) return TvReport(true, best.say)
        val name = home.spot().name.ifBlank { "the TV" }.let { if (it.startsWith("the ")) it else "the TV" }
        if (r.silent) return when (o.action) {
            "off" -> TvReport(true, "The TV isn't answering, so it's most likely off already.")
            "on" -> TvReport(false, "I couldn't wake $name. It may be unplugged, or its network goes to sleep with it: on the TV, open Settings, Network and Internet, and turn on Remote start. Turn it on with its button this once and I'll take it from there.", TvNeed.TURN_ON)
            else -> TvReport(false, "$name isn't answering anywhere on this Wi-Fi. It looks like it's off or on another network. Say \"turn on the TV\" and I'll try to wake it.".replaceFirstChar { it.uppercase() }, TvNeed.TURN_ON)
        }
        if (r.pairing) return TvReport(false, when (o.action) {
            in googleOnly -> "I need the code from your TV once before I can open things on it."
            else -> best?.say ?: "The TV needs pairing again."
        }, TvNeed.PAIR)
        return TvReport(false, best?.say ?: "I have no way into the TV yet.", if (best == null) TvNeed.SETUP else TvNeed.NOTHING)
    }

    // ---------- 3.5.0: playing a title by name ----------

    /** What was done for the last title, step by step with its time, for the TV page. */
    @Volatile var trail: List<String> = emptyList(); private set

    private suspend fun watch(o: TvOrder): TvReport = coroutineScope {
        val began = System.nanoTime(); val steps = mutableListOf<String>()
        fun step(line: String) { steps += "%.1f s  %s".format(java.util.Locale.ENGLISH, (System.nanoTime() - began) / 1e9, line); trail = steps.toList() }
        fun end(ok: Boolean, say: String, need: TvNeed = TvNeed.NOTHING): TvReport { step(if (ok) "Done" else "Stopped: $say"); return TvReport(ok, say, need) }

        val fromPhone = o.value.substringBefore('|') == TvWish.PHONE
        val wish = if (!fromPhone) TvWish.of(o.value) else {
            // Nothing on the phone: "play it" means the TV's own film, waiting where it was left.
            val now = home.playing() ?: return@coroutineScope run(TvOrder("play")).let { if (it.ok) TvReport(true, "I can't see anything playing on the phone, so I pressed play on the TV.") else it }
            TvWish.of(now)
        }
        if (wish.what.isBlank()) return@coroutineScope TvReport(false, "What should I play on the TV?")
        step("Heard: ${wish.what}" + (if (wish.app.isNotBlank()) ", in ${GoogleTvApps.niceName(wish.app)}" else "") + if (fromPhone) ", from the phone" else "")
        if (home.spot().googlePin.isBlank()) return@coroutineScope end(false, "I need the code from your TV once before I can play things on it.", TvNeed.PAIR)

        // The title is looked up while the TV is being reached, so neither waits for the other.
        val video = async { if (wish.onYouTube) home.titles?.video(wish) else null }
        onStep("Finding ${wish.what}.")
        ensureOn()
        val stage = stage() ?: run { video.cancel(); return@coroutineScope end(false, "I have no way to open things on this TV.", TvNeed.PAIR) }
        var line = stage.reach()
        if (line is TvDone.NoAnswer && (findAgain() || wakeUp())) line = (stage() ?: stage).reach()
        if (line !is TvDone.Ok) { video.cancel(); return@coroutineScope end(false, if (line is TvDone.NoAnswer) report(o, Tried(line, silent = true)).say else line.say, if (line is TvDone.NotPaired) TvNeed.PAIR else TvNeed.TURN_ON) }
        val tv = stage() ?: stage
        step("The TV answers" + (tv.front()?.let { ", ${place(it)} is in front" } ?: ""))
        // A picture show or a dimmed screen would hide what opens. On a TV that's awake this does nothing.
        tv.act("wake", "")

        val app = wish.app.ifBlank { if (wish.onYouTube) "youtube" else "" }
        fun told(line: String): String = line.also { if (fromPhone) home.hushPhone() }

        // 1. The exact video, by its address.
        if (wish.onYouTube) {
            val t = video.await()
            if (t != null) {
                step("Found: ${t.name}" + if (t.by.isNotBlank()) " (${t.by})" else "")
                val r = openAt(tv, t.link, "youtube", ::step)
                val name = "“${TitleFinder.short(t.name)}”" + if (t.by.isNotBlank() && !t.name.contains(t.by, true)) " by ${t.by}" else ""
                when (r) {
                    Landed.THERE -> return@coroutineScope end(true, told("Playing $name on your TV."))
                    Landed.UNSEEN -> return@coroutineScope end(true, told("I've sent $name to YouTube on your TV."))
                    is Landed.ELSEWHERE -> return@coroutineScope end(false, "I sent $name to your TV, but it stayed on ${place(r.at)}. If it's asking which app to use, pick YouTube and Always, then say \"again\".")
                    is Landed.LOST -> return@coroutineScope end(false, r.why)
                }
            }
            home.titles?.trouble?.let { step(it) }
        }

        // 2. The TV's own assistant, which can start a title inside the paid apps.
        val had = tv.front()
        if (tv.hearsVoice()) {
            val say = Shelf.spoken(if (app.isNotBlank()) wish.copy(app = app) else wish)
            val sound = home.voice(say)
            if (sound != null) {
                onStep("Asking your TV for ${wish.what}.")
                val d = tv.speak(sound)
                step(if (d is TvDone.Ok) "Asked the TV's assistant: “$say”" else "The TV's assistant: ${d.say}")
                if (d is TvDone.Ok) when (val r = waitFor(tv, app, had, 14_000)) {
                    Landed.THERE -> { step("${place(tv.front().orEmpty())} came to the front"); return@coroutineScope end(true, told("Your TV's own assistant is starting ${wish.what} in ${place(tv.front().orEmpty())}.")) }
                    // With no app named, the assistant may show a list to choose from.
                    is Landed.ELSEWHERE -> if (app.isBlank() && r.at != had) { step("It shows what it found"); return@coroutineScope end(true, "Your TV's own assistant is showing what it found for ${wish.what}. Pick one with \"OK on the TV\", or name the app and I'll go straight there.") } else step("It stayed on ${place(r.at)}")
                    else -> { step("The TV didn't say what it opened"); return@coroutineScope end(true, told("I've asked your TV's own assistant to play ${wish.what}" + (if (app.isNotBlank()) " in ${GoogleTvApps.niceName(app)}." else ".") + " It doesn't tell me whether it did.")) }
                }
            } else step("No voice on this phone to ask the TV's assistant with")
        } else step("This TV doesn't let a phone speak to its assistant")

        // 3. The title's own page in the app, and its Play button where pressing it can't cost anything.
        if (app.isNotBlank() && app != "youtube") {
            onStep("Looking for ${wish.what} in ${GoogleTvApps.niceName(app)}.")
            val t = home.titles?.page(wish.copy(app = app))
            if (t != null) {
                step("Found its page: ${t.name}")
                val r = openAt(tv, t.link, app, ::step)
                if (r is Landed.THERE || r is Landed.UNSEEN) {
                    if (app !in Shelf.pressPlay) return@coroutineScope end(true, told("I've opened ${t.name} in ${GoogleTvApps.niceName(app)} on your TV. Say \"OK on the TV\" to start it; I don't press there by myself, because that button can be Rent or Buy."))
                    home.pause(5000)
                    val pressed = attempt(TvOrder("ok")).best is TvDone.Ok
                    step(if (pressed) "Pressed its Play button" else "Couldn't press its Play button")
                    return@coroutineScope end(true, told("I've opened ${t.name} in ${GoogleTvApps.niceName(app)} on your TV" + (if (pressed) " and pressed Play." else ". Press OK on it to start.") + " If it asks who's watching, pick, then say \"again\"."))
                }
            }
        }

        // 4. The app's search, and an honest word about it.
        val where = app.ifBlank { "youtube" }
        val link = GoogleTvApps.searchLink(wish.what, where)
        if (link != null) {
            val r = openAt(tv, link, where, ::step)
            if (r is Landed.THERE || r is Landed.UNSEEN) return@coroutineScope end(true, "I couldn't start ${wish.what} by itself, so I've opened a search for it in ${GoogleTvApps.niceName(where)} on your TV. Pick it with \"OK on the TV\"." + (home.titles?.trouble?.let { " $it" } ?: ""))
        } else if (GoogleTvApps.linkFor(where) != null && openAt(tv, GoogleTvApps.linkFor(where)!!, where, ::step).let { it is Landed.THERE || it is Landed.UNSEEN })
            return@coroutineScope end(true, "${GoogleTvApps.niceName(where)} doesn't let me go straight to ${wish.what}, so I've only opened the app on your TV.")
        end(false, "I couldn't get ${wish.what} onto your TV. Your TV page shows how far it got.")
    }

    private fun stage(): TvStage? = home.google(home.spot(), typing = true) as? TvStage

    /** Where the TV went after being sent somewhere. */
    private sealed class Landed { data object THERE : Landed(); data object UNSEEN : Landed(); data class ELSEWHERE(val at: String) : Landed(); data class LOST(val why: String) : Landed() }

    /** Sends an address and sees that its app comes to the front; once more when it doesn't, since a cold app can miss the first. */
    private suspend fun openAt(tv: TvStage, link: String, app: String, step: (String) -> Unit): Landed {
        var last: Landed = Landed.UNSEEN
        repeat(2) { n ->
            val was = tv.front(); val d = tv.open(link)
            if (d !is TvDone.Ok) return Landed.LOST(d.say)
            step(if (n == 0) "Sent it to the TV" else "Sent it once more")
            last = waitFor(tv, app, null, 7000)
            when (last) {
                Landed.THERE -> {
                    step("${GoogleTvApps.niceName(app)} is in front")
                    // The paid apps ask who's watching when they start from nothing, and can forget the address over it.
                    if (n == 0 && app in Shelf.pressPlay && was != null && was != GoogleTvApps.packageOf(app)) { home.pause(COLD); tv.open(link); step("Sent it again, now that the app is awake") }
                    return last }
                Landed.UNSEEN -> return last
                else -> {}
            }
        }
        return last
    }

    /** Waits until [app] is in front. With no app, any other than [had], the home screen and the assistant will do. */
    private suspend fun waitFor(tv: TvStage, app: String, had: String?, ms: Long): Landed {
        val want = if (app.isBlank()) null else GoogleTvApps.packageOf(app)
        var left = ms; var moved = false
        while (left > 0) {
            val now = tv.front()
            if (now != null && had != null && now != had) moved = true
            if (now != null && (if (want != null) now == want && (had == null || had != want || moved) else now != had && !own(now))) return Landed.THERE
            home.pause(250); left -= 250
        }
        return tv.front()?.let { if (it == want) Landed.UNSEEN else Landed.ELSEWHERE(it) } ?: Landed.UNSEEN
    }

    private fun own(pkg: String) = Regex("""katniss|launcher|tvsettings|\.dream|backdrop|systemui|packageinstaller""").containsMatchIn(pkg)
    private fun place(pkg: String): String = when { pkg.isBlank() -> "an app"; "launcher" in pkg || "apps.tv.launcherx" in pkg -> "the home screen"; "katniss" in pkg -> "the assistant"; Regex("dream|backdrop").containsMatchIn(pkg) -> "the screensaver"; "resolver" in pkg || pkg == "android" -> "a question"; else -> GoogleTvApps.nameOf(pkg) ?: pkg }

    private suspend fun ready(): TvReport {
        var r = attempt(TvOrder("status"))
        if (r.silent && findAgain()) r = attempt(TvOrder("status"))
        val ok = r.best as? TvDone.Ok ?: return if (r.silent) TvReport(false, "I know your TV, but it isn't answering. Say \"turn on the TV\" and I'll wake it.", TvNeed.TURN_ON) else TvReport(false, r.best?.say ?: "I have no way into the TV yet.", TvNeed.SETUP)
        if (home.spot().googlePin.isBlank()) return TvReport(true, "${ok.say} Power, volume, inputs and the remote buttons are mine already. For apps I need the code your TV shows, once.", TvNeed.PAIR)
        return TvReport(true, "${ok.say} It's under your control: tell me what to do with it.")
    }

    /** The one-tap test: every link of the chain in order, each fixed on the way when it can be. */
    suspend fun check(seen: (List<TvCheck>) -> Unit = {}): List<TvCheck> {
        val out = mutableListOf<TvCheck>()
        fun add(c: TvCheck) { out += c; seen(out.toList()) }
        val net = home.network()
        if (net != null) { add(TvCheck("Your phone's Wi-Fi", TvCheck.How.BAD, net, TvNeed.WIFI)); return out }
        add(TvCheck("Your phone's Wi-Fi", TvCheck.How.GOOD, "The phone is on a Wi-Fi."))

        var spot = home.spot()
        suspend fun answers(s: TvSpot): Boolean = home.simpleIp(s)?.looksOn() != null || home.googleState(s).let { it != null && it != GoogleTvRemote.State.NoAnswer } || (home.rest(s)?.act("status", "") is TvDone.Ok)
        if (!spot.known || !answers(spot)) {
            val was = spot
            onStep("Looking for the TV.")
            val list = home.search()
            val it = if (was.known) same(was, list) else list.filter { it.tv }.singleOrNull()
            if (it == null) {
                val woke = was.mac.isNotBlank() && wakeUp()
                if (!woke) {
                    add(when {
                        list.count { it.tv } > 1 -> TvCheck("Finding the TV", TvCheck.How.BAD, "I see more than one TV: ${list.filter { it.tv }.joinToString { it.label }}. Pick yours.", TvNeed.SETUP)
                        else -> TvCheck("Finding the TV", TvCheck.How.BAD, "No TV answered on this Wi-Fi. Turn it on with its own button, and check that it's on the same Wi-Fi as the phone, then test again.", TvNeed.TURN_ON)
                    }); return out
                }
                add(TvCheck("Finding the TV", TvCheck.How.FIXED, "It was asleep. I woke it."))
            } else {
                if (it.host != was.host) home.save(was.copy(address = it.host, name = was.name.ifBlank { it.label }))
                add(when { !was.known -> TvCheck("Finding the TV", TvCheck.How.FIXED, "Found it: ${it.label}."); it.host != was.host -> TvCheck("Finding the TV", TvCheck.How.FIXED, "Your router had given it a new address. I've got the new one."); else -> TvCheck("Finding the TV", TvCheck.How.GOOD, "It's there.") })
            }
            spot = home.spot()
        } else add(TvCheck("Finding the TV", TvCheck.How.GOOD, "It's where I left it."))

        val eyes = home.simpleIp(spot)
        val on = eyes?.looksOn()
        val sip = on != null
        if (sip != spot.simpleIp) { spot = spot.copy(simpleIp = sip); home.save(spot) }
        add(if (sip) TvCheck("Power, volume and inputs", TvCheck.How.GOOD, if (on == true) "Working. The TV is on." else "Working. The TV is in standby.")
            else if (home.rest(spot) != null) TvCheck("Power, volume and inputs", TvCheck.How.GOOD, "Working through the TV's own web control.")
            else TvCheck("Power, volume and inputs", if (spot.googlePin.isNotBlank()) TvCheck.How.WEAK else TvCheck.How.BAD, "Simple IP control isn't answering. On the TV: Settings, Network and Internet, Local network setup, IP control, then turn on Simple IP control."))

        add(when (home.googleState(spot)) {
            GoogleTvRemote.State.Ready -> TvCheck("Apps, search and typing", TvCheck.How.GOOD, "Paired and working.")
            GoogleTvRemote.State.NotPaired, GoogleTvRemote.State.Stranger -> TvCheck("Apps, search and typing", TvCheck.How.BAD, "The TV has forgotten this phone. Pair again: it shows a code, you type it here once.", TvNeed.PAIR)
            GoogleTvRemote.State.NoAnswer -> TvCheck("Apps, search and typing", TvCheck.How.BAD, "The TV's Google link isn't answering. Restart the TV (hold its power button, choose Restart), then test again.", TvNeed.PAIR)
            null -> TvCheck("Apps, search and typing", TvCheck.How.BAD, "Not paired yet. The TV shows a code, you type it here once.", TvNeed.PAIR)
        })

        // 3.5.0: what "play … on the TV" has to work with.
        stage()?.let { tv -> if (tv.reach() is TvDone.Ok) {
            val trouble = home.titles.let { t -> if (t == null) "I can't look titles up." else { t.video(TvWish("A R Rahman songs")); t.trouble } }
            add(when { trouble == null -> TvCheck("Playing what you name", TvCheck.How.GOOD, "Ready: I can find a title and open it" + (if (tv.hearsVoice()) ", and speak to the TV's own assistant for the other apps." else ". For Netflix and the like I can open pages, but this TV doesn't let me speak to its assistant."))
                tv.hearsVoice() -> TvCheck("Playing what you name", TvCheck.How.WEAK, "$trouble I'll ask the TV's own assistant instead.")
                else -> TvCheck("Playing what you name", TvCheck.How.WEAK, "$trouble Until then I can only open a search.") })
        } }

        if (sip && spot.mac.isBlank()) eyes?.card()?.let { spot = spot.copy(mac = it); home.save(spot) }
        add(if (spot.mac.isNotBlank()) TvCheck("Waking it from sleep", TvCheck.How.GOOD, "Ready. Keep Remote start on in the TV's network settings.")
            else TvCheck("Waking it from sleep", TvCheck.How.WEAK, "I can turn it on from standby. If it ever stays asleep, turn on Remote start in the TV's network settings."))

        // One real order that nobody notices: set the volume to what it already is.
        if (sip && on == true) {
            val now = eyes?.level()
            val d = now?.let { eyes.act("volume", "$it") }
            add(when (d) { is TvDone.Ok -> TvCheck("A real order", TvCheck.How.GOOD, "The TV took an order from me (volume stays at $now).")
                null -> TvCheck("A real order", TvCheck.How.WEAK, "The TV doesn't say its volume. If sound comes from a soundbar, that's normal.")
                else -> TvCheck("A real order", TvCheck.How.WEAK, "The TV wouldn't set its volume. If sound comes from a soundbar, that's normal: louder and quieter still work.") })
        }
        return out
    }

    companion object {
        /** Things only the Google TV link (or an app list) can do. */
        val googleOnly = setOf("open_app", "find", "type", "watch")
        private const val NETFLIX = "com.netflix.ninja"
        /** How long an app gets to wake before it's sent to the title a second time. */
        const val COLD = 3500L
        /** Buttons: quickest over the line that stays open, and apps listen to it best. */
        val pressed = setOf("play", "pause", "play_pause", "stop", "next", "previous", "forward", "rewind", "home", "back", "up", "down", "left", "right", "ok", "options", "menu", "settings", "guide", "info", "subtitles")
        private val needsPicture = setOf("open_app", "find", "type", "home", "input", "channel", "channel_up", "channel_down")

        /** The same TV in a fresh list: by name first, then the only one of its kind. */
        fun same(was: TvSpot, list: List<TvFound>): TvFound? {
            list.firstOrNull { it.host == was.host && it.tv }?.let { return it }
            fun key(s: String) = s.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 }.toSet()
            val name = key(was.name)
            if (name.isNotEmpty()) list.filter { key(it.label).let { k -> k.isNotEmpty() && (k.containsAll(name) || name.containsAll(k)) } }.singleOrNull()?.let { return it }
            return list.filter { it.sony }.singleOrNull() ?: list.filter { it.tv }.singleOrNull()
        }

        private val alias = mapOf("power_on" to "on", "turn_on" to "on", "wake" to "on", "power_off" to "off", "turn_off" to "off", "standby" to "off", "sleep" to "off",
            "volume_up" to "volume:up", "volume_down" to "volume:down", "louder" to "volume:up", "quieter" to "volume:down", "set_volume" to "volume",
            "app" to "open_app", "open" to "open_app", "launch" to "open_app", "launch_app" to "open_app", "search" to "find", "play_video" to "watch", "play_this" to "watch", "cast" to "watch", "select" to "ok", "enter" to "ok", "return" to "back", "resume" to "play",
            "source" to "input", "hdmi" to "input", "skip" to "next", "fast_forward" to "forward", "captions" to "subtitles", "write" to "type", "state" to "status", "go_home" to "home")

        /** The model's many words for the same thing, made one. */
        fun tidy(o: TvOrder): TvOrder {
            val a = o.action.trim().lowercase().replace(Regex("""[\s-]+"""), "_")
            if (a in setOf("youtube", "netflix", "prime", "prime_video", "hotstar", "spotify")) return if (o.value.isBlank()) TvOrder("open_app", a.replace('_', ' ')) else TvOrder("watch", "${o.value}|${a.replace('_', ' ')}")
            Regex("""hdmi_?(\d)""").matchEntire(a)?.let { return TvOrder("input", "hdmi ${it.groupValues[1]}") }
            // "play" with a title is that title; on its own it's the button.
            if (a in setOf("play", "start", "put_on", "show") && o.value.isNotBlank() && o.value.trim().lowercase() !in setOf("it", "this", "tv", "video", "on")) return TvOrder("watch", o.value.trim())
            val m = alias[a] ?: a
            if (':' in m) return TvOrder(m.substringBefore(':'), o.value.trim().takeIf { it.matches(Regex("""\d{1,3}""")) }?.let { (if (m.endsWith("up")) "+" else "-") + it } ?: m.substringAfter(':'))
            return TvOrder(m, o.value.trim())
        }
    }
}

/** One line of the TV test. */
data class TvCheck(val name: String, val how: How, val line: String, val fix: TvNeed = TvNeed.NOTHING) {
    enum class How { GOOD, FIXED, WEAK, BAD }

    companion object {
        /** The whole test in one sentence. */
        fun sum(list: List<TvCheck>): String {
            val bad = list.filter { it.how == How.BAD }
            val fixed = list.filter { it.how == How.FIXED }
            return when {
                bad.isEmpty() && fixed.isEmpty() -> "Everything between us and the TV works."
                bad.isEmpty() -> "The TV works. ${fixed.joinToString(" ") { it.line }}"
                bad.size == 1 && bad[0].fix == TvNeed.PAIR && list.any { it.name.startsWith("Power") && it.how == How.GOOD } -> "Power, volume and inputs work. ${bad[0].line}"
                else -> bad[0].line
            }
        }
    }
}

/** The magic packet that wakes a sleeping network card. */
object WakeUp {
    fun packet(mac: String): ByteArray? {
        val hex = mac.filter { it.isLetterOrDigit() }
        if (hex.length != 12 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val card = ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return ByteArray(6) { -1 } + ByteArray(96) { card[it % 6] }
    }

    fun send(mac: String, vararg to: String) {
        val p = packet(mac) ?: return
        java.net.DatagramSocket().use { s -> s.broadcast = true
            for (host in to) for (port in intArrayOf(9, 7)) runCatching { s.send(java.net.DatagramPacket(p, p.size, java.net.InetAddress.getByName(host), port)) } }
    }
}

/** Knocks on every door of the home network, for TVs that don't answer when called by name. */
object TvSweep {
    fun around(own: String): List<String> = own.split('.').takeIf { it.size == 4 && Lan.isLocal(own) }?.let { p -> (1..254).map { "${p[0]}.${p[1]}.${p[2]}.$it" }.filter { it != own } }.orEmpty()

    /** Host to the ports that opened. */
    suspend fun find(hosts: List<String>, ports: List<Int> = listOf(SimpleIp.PORT, GoogleTv.REMOTE_PORT), timeoutMs: Int = 400, atOnce: Int = 64): Map<String, Set<Int>> = withContext(Dispatchers.IO) {
        coroutineScope {
            val gate = Semaphore(atOnce)
            hosts.flatMap { h -> ports.map { p -> async { gate.withPermit { if (runCatching { Socket().use { it.connect(InetSocketAddress(h, p), timeoutMs) } }.isSuccess) h to p else null } } } }
                .awaitAll().filterNotNull().groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        }
    }
}

/** Opens YouTube and Netflix through the TV's casting door, which asks for no pairing. */
class TvCast(host: String, port: Int = 8008, private val http: OkHttpClient = BraviaTv.defaultClient) : TvWay {
    private val base = "http://$host:$port/apps/"
    override suspend fun act(action: String, value: String): TvDone = withContext(Dispatchers.IO) {
        val app = when { action != "open_app" -> null; "youtube" in value.lowercase() && "music" !in value.lowercase() && "kids" !in value.lowercase() -> "YouTube"; "netflix" in value.lowercase() -> "Netflix"; else -> null }
            ?: return@withContext TvDone.Cant("I need the code from your TV once before I can open things on it.")
        val ok = runCatching { http.newCall(Request.Builder().url(base + app).header("Origin", "package:com.google.android.youtube").post(ByteArray(0).toRequestBody()).build()).execute().use { it.isSuccessful } }.getOrDefault(false)
        if (ok) TvDone.Ok("Opening $app on the TV.") else TvDone.Cant("I need the code from your TV once before I can open things on it.")
    }
}
