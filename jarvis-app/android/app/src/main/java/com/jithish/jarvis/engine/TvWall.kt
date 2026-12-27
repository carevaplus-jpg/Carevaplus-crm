package com.jithish.jarvis.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.BizSite
import com.jithish.jarvis.core.BoardCount
import com.jithish.jarvis.core.BoardLane
import com.jithish.jarvis.core.BoardNext
import com.jithish.jarvis.core.BoardTile
import com.jithish.jarvis.core.DeskBook
import com.jithish.jarvis.core.Reminders
import com.jithish.jarvis.core.TvBoard
import com.jithish.jarvis.core.TvLinkProblem
import com.jithish.jarvis.core.TvLock
import com.jithish.jarvis.core.TvMeeting
import com.jithish.jarvis.core.TvMsg
import com.jithish.jarvis.core.TvShake
import com.jithish.jarvis.persona.LipTrack
import com.jithish.jarvis.persona.PersonAsk
import com.jithish.jarvis.persona.TvPerson
import com.jithish.jarvis.data.SecureStore
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.Socket

/** What the TV page shows about JARVIS on the TV. */
data class WallView(val on: Boolean = false, val linked: Boolean = false, val tv: String = "", val paired: Boolean = false, val line: String = "", val busy: Boolean = false)

/**
 * 3.7.0: keeps the command centre on the TV up to date, and takes what's said into the TV's remote. The
 * phone goes to the TV, never the other way round, so nothing on the phone waits for strangers. It runs while
 * it has been switched on and the TV's screen is there, and ends by itself when the TV has been gone for a while.
 */
class TvWall(private val e: Engine, private val context: Context, private val store: SecureStore, private val scope: CoroutineScope) {
    private val _view = MutableStateFlow(WallView(paired = store.get(KEY) != null, tv = store.get(NAME).orEmpty()))
    val view: StateFlow<WallView> = _view.asStateFlow()
    @Volatile private var meeting: TvMeeting? = null; @Volatile private var socket: Socket? = null
    private var work: Job? = null; private var last = ""
    /** For the emulator test, where the TV app runs on the same machine. */
    @Volatile var testHost = ""
    private val me: String get() = store.get(ME) ?: ("ph" + TvLock.b64(TvLock.bytes(9)).filter { it.isLetterOrDigit() }).also { store.put(ME, it) }
    val linked get() = meeting != null

    /** The first time: with the code that the TV shows. Gives what happened, in words. */
    suspend fun pair(code: String): String {
        if (TvLock.tidy(code).length != TvLock.LENGTH) return say("Type all eight letters and digits from the TV.")
        stop(); _view.update { it.copy(busy = true, line = "Looking for the TV\u2026") }
        val at = find() ?: return say("I can't find JARVIS on a TV here. Open the JARVIS app on the TV, and keep both on the same Wi-Fi.")
        return try { meet(at, code).let { m -> store.put(KEY, TvLock.b64(m.keep!!)); store.put(TV, m.id); store.put(NAME, m.name); store.put(AT, at); _view.update { it.copy(paired = true, tv = m.name) }; runCatching { m.pipe.send(TvMsg("bye")) }; runCatching { socket?.close() }; meeting = null; delay(400); start(); say("Done. I'm on ${m.name} now.") } }
        catch (x: TvLinkProblem) { say(x.message.orEmpty()) } catch (x: java.io.IOException) { say("The TV didn't answer. Try once more.") }
    }
    private fun say(line: String): String { _view.update { it.copy(line = line, busy = false) }; return line }

    private suspend fun meet(at: String, code: String?): TvMeeting = withContext(Dispatchers.IO) {
        val s = Socket(); s.connect(InetSocketAddress(at.substringBeforeLast(':'), at.substringAfterLast(':').toInt()), 3_000); s.tcpNoDelay = true; s.soTimeout = 12_000; socket = s
        try { TvShake.phone(s.getInputStream(), s.getOutputStream(), me, Build.MODEL, code) { id -> store.get(KEY)?.takeIf { store.get(TV) == id }?.let(TvLock::unb64) } } catch (x: Exception) { runCatching { s.close() }; throw x }
    }

    /** The TV's JARVIS says where it is; the last address is tried first by [run]. */
    private suspend fun find(): String? {
        if (testHost.isNotBlank()) return testHost
        val nsd = context.getSystemService(NsdManager::class.java) ?: return null; val got = CompletableDeferred<String>()
        val lock = context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("jarvis-wall")?.apply { setReferenceCounted(false); runCatching { acquire() } }
        val want = store.get(TV)
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String?, c: Int) {}
            override fun onStopDiscoveryFailed(t: String?, c: Int) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceLost(i: NsdServiceInfo?) {}
            override fun onServiceFound(i: NsdServiceInfo) { @Suppress("DEPRECATION") runCatching { nsd.resolveService(i, object : NsdManager.ResolveListener { override fun onResolveFailed(x: NsdServiceInfo?, c: Int) {}
                override fun onServiceResolved(x: NsdServiceInfo) { val h = x.host?.hostAddress ?: return; val id = x.attributes["id"]?.let { String(it) }; if (!h.contains(':') && (_view.value.paired.not() || want == null || id == null || id == want || _view.value.busy)) got.complete("$h:${x.port}") } }) } }
        }
        return try { runCatching { nsd.discoverServices(TvShake.SERVICE, NsdManager.PROTOCOL_DNS_SD, l) }; withTimeoutOrNull(6_000) { got.await() } } finally { runCatching { nsd.stopServiceDiscovery(l) }; runCatching { lock?.release() } }
    }

    fun start() { if (work?.isActive == true || store.get(KEY) == null) return; store.put(OFF, null); _view.update { it.copy(on = true) }; WallService.start(context); work = scope.launch(Dispatchers.Default) { run() } }
    /** When the app is opened: if the TV's JARVIS is on its screen, join it. One quick knock, nothing more, and none after it was taken off the TV on purpose. */
    fun look() { if (work?.isActive == true || store.get(KEY) == null || store.get(OFF) != null) return; val at = testHost.ifBlank { store.get(AT) ?: return }; scope.launch(Dispatchers.IO) { if (runCatching { Socket().use { it.connect(InetSocketAddress(at.substringBeforeLast(':'), at.substringAfterLast(':').toInt()), 900) } }.isSuccess) start() } }
    fun stop() { store.put(OFF, "1"); work?.cancel(); work = null; val m = meeting; val s = socket; meeting = null; scope.launch(Dispatchers.IO) { runCatching { m?.pipe?.send(TvMsg("bye")) }; runCatching { s?.close() } }; _view.update { it.copy(on = false, linked = false, line = "") }; WallService.stop(context) }
    fun forget() { stop(); listOf(KEY, TV, NAME, AT).forEach { store.put(it, null) }; _view.value = WallView() }

    /** "Put yourself on the TV": opens the app there through the TV's own remote control, when that is paired, and joins it. */
    suspend fun show(): String {
        if (store.get(KEY) == null) return "Join me to the TV once: open the JARVIS app on the TV, then type its code on the TV page here."
        val opened = e.tv.openLink("jarvis-tv://wall"); start()
        var w = 0; while (!linked && w < 12_000) { delay(300); w += 300 }
        return if (linked) "I'm on the TV." else if (opened) "I've asked the TV to open me, but its screen hasn't answered yet. Is JARVIS open there?" else "Open the JARVIS app on the TV, and I'll be there."
    }

    private suspend fun run() {
        var gone = System.currentTimeMillis()
        while (true) {
            try {
                val at = store.get(AT).takeIf { testHost.isBlank() }
                val m = (at?.let { runCatching { meet(it, null) }.getOrElse { x -> if (x is TvLinkProblem && x.kind != "bad") throw x; null } }) ?: find()?.let { a -> meet(a, null).also { store.put(AT, a) } }
                if (m != null) { four = false; deck = true; meeting = m; _view.update { it.copy(linked = true, line = "") }; Log.i(TAG, "on the TV"); last = ""; serve(m); gone = System.currentTimeMillis() }
            } catch (x: TvLinkProblem) { Log.i(TAG, "TV: ${x.kind}"); if (x.kind == "unknown" || x.kind == "code") { say(x.message.orEmpty()); _view.update { it.copy(on = false, linked = false, paired = false) }; store.put(KEY, null); WallService.stop(context); return } }
            catch (x: java.io.IOException) { Log.i(TAG, "TV line: ${x.javaClass.simpleName}") }
            meeting = null; runCatching { socket?.close() }; _view.update { it.copy(linked = false) }
            // Ten minutes without the TV's screen, and JARVIS stops looking until it's asked for or the app is opened.
            if (System.currentTimeMillis() - gone > 10 * 60_000L) { Log.i(TAG, "the TV has been gone for a while"); _view.update { it.copy(on = false) }; WallService.stop(context); return }
            delay(if (System.currentTimeMillis() - gone < 60_000) 3_000 else 12_000)
        }
    }

    private suspend fun serve(m: TvMeeting) = kotlinx.coroutines.coroutineScope {
        val s = socket; s?.soTimeout = 45_000
        val reads = launch(Dispatchers.IO) { try { while (isActive) { val x = m.pipe.next(); when (x.kind) { "person" -> withContext(Dispatchers.Main) { x.person?.let(::fromTv) }; "deck" -> deck = x.n == 1L; "ask" -> withContext(Dispatchers.Main) { e.askFromTv(x.text) }; "stop" -> withContext(Dispatchers.Main) { e.hushTv() }; "bye" -> throw java.io.EOFException() } } } finally { runCatching { s?.close() } } }
        // 4.0.0: the character on the TV moves its mouth with what this phone says.
        val mouths = kotlinx.coroutines.channels.Channel<TvMsg>(200, kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
        e.lips.tell = { at, l, words -> if (four && e.settings.value.wallTalk && !e.tvTurn) mouths.trySend(TvMsg("mouth", words, data = LipTrack.pack(l), n = if (at < 0) -1 else (at - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0))) }
        val talks = launch(Dispatchers.IO) { for (x in mouths) runCatching { m.pipe.send(x) } }
        try {
            var beat = 0L; var looked = 0L
            while (isActive) {
                val now = System.currentTimeMillis(); if (deck && now - looked > 5 * 60_000) { looked = now; e.learner.ready().forEach { e.learner.refresh(it) } }
                val b = board(now); val same = com.jithish.jarvis.core.JarvisJson.encodeToString(TvBoard.serializer(), b.copy(at = 0))
                withContext(Dispatchers.IO) { if (same != last || now - beat > 60_000) { last = same; m.pipe.send(TvMsg("board", board = b)); beat = now } else if (now - beat > 12_000) { m.pipe.send(TvMsg("ping")); beat = now } }
                // What JARVIS is doing shows on the TV at once: the character there listens and thinks with the one here.
                val was = e.state.value.phase; withTimeoutOrNull(if (!deck) (if (b.mood != "calm") 700 else 8_000) else if (b.mood != "calm" || b.jobs.any { it.stage == "Working" }) 350 else 1_000) { e.state.first { it.phase != was } }
            }
        } finally { e.lips.tell = null; talks.cancel(); reads.cancel(); runCatching { s?.close() } }
    }

    /** What the TV gets to see: how the jobs go, counts, and the talk with JARVIS. No message, no contact, no caller's name or number. */
    private fun board(now: Long): TvBoard {
        val s = e.settings.value; val st = e.state.value; val names = s.wallNames; val jobs = e.missions.list.value
        val open = jobs.filter { it.open }.sortedBy { it.id }; val past = jobs.filterNot { it.open }.sortedByDescending { it.end }.take(1)
        val desk = e.desk.rules.value; val notes = e.desk.notes.value; val biz = e.learner.biz.value; val on = e.learner.ready()
        val tiles = buildList {
            if (desk.on || notes.any { now - it.id < 86_400_000 }) add(BoardTile("desk", "Front desk", if (desk.on) "" else "Switched off", DeskBook.counts(notes, now).map { BoardCount(it.first, it.second) }, e.desk.live.value != null))
            for (b in BizSite.all) if (b.id in on) add(BoardTile(b.id, b.name.removeSuffix(" shop"), biz[b.id]?.let { if (it.now.isEmpty()) it.line.ifBlank { "Looking\u2026" } else "" }.orEmpty(), biz[b.id]?.now.orEmpty().map { BoardCount(it.first, it.second) }))
        }
        val zone = java.time.ZoneId.systemDefault(); val here = java.time.ZonedDateTime.now()
        val next = if (!names) emptyList() else LaterAlarms.list().sortedBy { it.at }.take(3).map { BoardNext(Reminders.spoken(java.time.Instant.ofEpochMilli(it.at).atZone(zone), here).replaceFirstChar(Char::uppercase), it.ask.replaceFirstChar(Char::uppercase).take(80)) } + RoutineAlarms.list().filter { it.on }.map { it to it.next(here) }.sortedBy { it.second.toInstant() }.take(4).map { (r, t) -> BoardNext(Reminders.spoken(t, here).replaceFirstChar(Char::uppercase), r.ask.take(80)) }
        // What was said to the phone itself stays there, unless the owner lets the TV show it.
        val talk = e.tvTurn || s.wallTalk
        return TvBoard(now, s.addressAs.ifBlank { "sir" }, if (!talk) "calm" else when (st.phase) { Phase.Idle -> "calm"; Phase.Listening -> "listening"; Phase.Thinking -> "thinking"; Phase.Speaking -> "speaking" }, if (talk) st.heard.take(200) else "", if (talk) st.reply.take(600) else "", if (talk) st.status.take(60) else "",
            open.mapIndexed { i, m -> TvBoard.job(m, i + 1, names) } + past.map { TvBoard.job(it, open.size + 1, names) }, e.lanes().map { BoardLane(it.label, it.busy, it.restsUntil) }, tiles, next.take(5), if (st.confirm != null) (if (names && talk) st.confirm.title.take(120) else "I need your yes") else "")
    }

    /** When the TV is through with what it was given to say, as far as the phone can tell. */
    @Volatile var sayingUntil = 0L
    fun speak(text: String) { val m = meeting ?: return; val now = android.os.SystemClock.elapsedRealtime(); sayingUntil = maxOf(now, sayingUntil) + 800 + text.length * 70L
        // 4.0.0: in JARVIS's own voice where this phone has one; else in the TV's.
        if (four && e.voiceTo(text.take(1_500), { pcm, rate, words -> val b = ByteArray(pcm.size * 2); for (i in pcm.indices) { b[2 * i] = pcm[i].toByte(); b[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }; runCatching { m.pipe.send(TvMsg("sound", words.orEmpty(), data = TvLock.b64(b), n = rate.toLong())) } }, { left -> runCatching { m.pipe.send(TvMsg("say", left)) } })) return
        scope.launch(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg("say", text.take(1_500))) } } }

    // ---------- 4.0.0: the character on the TV ----------

    /** The TV's app is 4.0 or newer. */ @Volatile private var four = false
    val hasPerson get() = four
    /** The command centre can be seen on the TV; else only the character stands there, and needs far less telling. */ @Volatile private var deck = true
    /** What the TV says of its character, once when it joins and whenever it was moved there. */
    private fun fromTv(p: TvPerson) {
        val first = !four; four = true; val mine = e.settings.value.tvPerson
        val now = if (p.turn > mine.turn) p.copy(who = if (p.who.isBlank()) mine.who else p.who) else mine.copy(may = p.may, moving = p.moving); e.settings.update { it.copy(tvPerson = now) }
        Log.i(TAG, "the TV's character: ${if (now.on) "on" else "off"} at ${now.x}, ${now.y}, over apps ${now.over}/${now.may}"); if (first && p.turn < now.turn) tellPerson(now)
    }
    private fun tellPerson(p: TvPerson) { val m = meeting ?: return; scope.launch(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg("person", person = p)) } } }
    fun person(change: (TvPerson) -> TvPerson) { val was = e.settings.value.tvPerson; val now = change(was).copy(turn = was.turn + 1); e.settings.update { it.copy(tvPerson = now) }; tellPerson(now) }
    /** The TV's own page for standing over other apps, opened there. */
    fun askOver() { scope.launch { if (!linked) show(); person { it.copy(over = true) }; val m = meeting ?: return@launch; withContext(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg("over")) } } } }
    fun moveByRemote() { val m = meeting ?: return; scope.launch(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg("move")) } } }

    /** "Stand on the left on the TV", and the like. */
    fun heed(a: PersonAsk): String {
        if (store.get(KEY) == null) return "Join me to the TV first: open JARVIS on the TV and type its code on the TV page here."
        if (linked && !four) return "The TV still has an older JARVIS. Install the new JARVIS TV there, and I'll stand on it."
        val p = e.settings.value.tvPerson; val out = if (linked) "" else " The TV isn't joined right now, so you'll see it when it is."
        return when (a) {
            is PersonAsk.Show -> { person { it.copy(on = a.on) }; if (!linked && a.on) start(); (if (a.on) "I'm on the TV." else "I've stepped off the TV.") + out }
            is PersonAsk.Go -> { person { it.at(it.spot.at(a.across, a.down, 16f / 9)) }; "Right here." + out }
            is PersonAsk.Size -> { person { it.at(it.spot.copy(size = it.spot.size * if (a.bigger) 1.3f else 0.77f).kept(16f / 9)) }; (if (a.bigger) "Bigger it is." else "Smaller it is.") + out }
            is PersonAsk.Be -> { e.person.wear(a.who); "Nice to meet you like this." + out }
            is PersonAsk.Do -> { val m = meeting; if (m != null) scope.launch(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg("do", a.what)) } }; if (!p.on) "I'm not showing on the TV now. Say show yourself on the TV." else out.trim() }
        }
    }
    fun tell(kind: String) { val m = meeting ?: return; scope.launch(Dispatchers.IO) { runCatching { m.pipe.send(TvMsg(kind)) } } }

    companion object { const val TAG = "JarvisWall"; private const val KEY = "wall_key"; private const val TV = "wall_tv"; private const val NAME = "wall_name"; private const val AT = "wall_at"; private const val ME = "wall_me"; private const val OFF = "wall_off" }
}

/** Says that JARVIS is on the TV, with a button to take it off, and keeps the line up with the phone's screen off. */
class WallService : android.app.Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try { if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, note(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE, note()); up = true } catch (x: Exception) { Log.w(TvWall.TAG, "without its own service: ${x.message}"); stopSelf() }
        if (i?.action == OFF) JarvisApp.engine.wall.stop()
        if (!JarvisApp.engine.wall.view.value.on) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onDestroy() { up = false; super.onDestroy() }
    private fun note(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("wall", "JARVIS on the TV", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) })
        val off = PendingIntent.getService(this, 47, Intent(this, WallService::class.java).setAction(OFF), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "wall").setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setOngoing(true).setOnlyAlertOnce(true).setContentTitle("JARVIS is on the TV").setContentText("The command centre follows this phone.").setContentIntent(PendingIntent.getActivity(this, 48, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).addAction(Notification.Action.Builder(null, "Take it off", off).build()).build()
    }
    companion object { private const val NOTE = 1247; private const val OFF = "off"; @Volatile private var up = false
        fun start(c: Context) { if (!up) runCatching { c.startForegroundService(Intent(c, WallService::class.java)) }.onFailure { Log.w(TvWall.TAG, "service not allowed now: ${it.message}") } }
        fun stop(c: Context) { if (up) c.stopService(Intent(c, WallService::class.java)) } }
}
