package com.jithish.jarvis.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import com.jithish.jarvis.core.BraviaTv
import com.jithish.jarvis.core.GoogleTv
import com.jithish.jarvis.core.GoogleTvPairing
import com.jithish.jarvis.core.GoogleTvRemote
import com.jithish.jarvis.core.SimpleIp
import com.jithish.jarvis.core.SimpleIpTv
import com.jithish.jarvis.core.TvCast
import com.jithish.jarvis.core.TvCheck
import com.jithish.jarvis.core.TvEyes
import com.jithish.jarvis.core.TvFound
import com.jithish.jarvis.core.TvHome
import com.jithish.jarvis.core.TvIdentify
import com.jithish.jarvis.core.TvIdentity
import com.jithish.jarvis.core.TvNeed
import com.jithish.jarvis.core.TitleFinder
import com.jithish.jarvis.core.TvOrder
import com.jithish.jarvis.core.TvPhone
import com.jithish.jarvis.core.TvPilot
import com.jithish.jarvis.core.TvSetup
import com.jithish.jarvis.core.TvSpot
import com.jithish.jarvis.core.TvSweep
import com.jithish.jarvis.core.TvWay
import com.jithish.jarvis.core.WakeUp
import com.jithish.jarvis.data.SettingsRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** What the TV page shows. */
data class TvView(
    val line: String = "", val busy: Boolean = false,
    /** The TV is showing a code and waits for it. */
    val waitingCode: Boolean = false,
    /** Several TVs answered: which one is it? */
    val choices: List<TvFound> = emptyList(),
    /** The last test, line by line, and whether one is running. */
    val checks: List<TvCheck> = emptyList(), val checking: Boolean = false,
    /** 3.5.0: how the last title got onto the TV, step by step, and what came of trying the YouTube key. */
    val trail: List<String> = emptyList(), val key: String = "",
)

/**
 * 3.0.0: the phone's side of the TV: finding it on the Wi-Fi, pairing with it and keeping the line
 * open. The thinking (which way to use, finding it again, waking it) is in core's TvPilot.
 */
class TvRoom(private val context: Context, private val settings: SettingsRepo, private val who: () -> String, private val sound: suspend (String) -> ByteArray?, private val status: (String) -> Unit) : TvHome {
    private val _view = MutableStateFlow(TvView())
    val view: StateFlow<TvView> = _view.asStateFlow()
    val pilot = TvPilot(this).also { p -> p.onStep = { line -> _view.update { it.copy(line = line) }; status(line) } }
    private val one = Mutex()

    /** What the owner asked for before the TV had to be set up or paired; done as soon as that's over. */
    @Volatile private var pending: List<TvOrder> = emptyList()
    @Volatile private var pairing: Pair<GoogleTvPairing, Long>? = null
    @Volatile private var sonyPin: Pair<String, Long>? = null

    private fun say(line: String, waitingCode: Boolean = false, choices: List<TvFound> = emptyList()): String {
        _view.update { it.copy(line = line, busy = false, waitingCode = waitingCode, choices = choices) }; Log.i(TAG, line); return line
    }

    /** The last TV order while it's still the subject, so "a bit louder" means the TV. */
    fun talk(): TvOrder? = pilot.last?.takeIf { System.currentTimeMillis() - pilot.lastAt < 4 * 60_000 }

    val waitingCode: Boolean get() = pairing?.let { System.currentTimeMillis() - it.second < CODE_MS } == true || sonyPin?.let { System.currentTimeMillis() - it.second < CODE_MS } == true
    fun isCode(text: String): Boolean = (sonyPin != null && waitingCode && TvSetup.pinFrom(text) != null) || (pairing != null && waitingCode && GoogleTv.codeFrom(text) != null)

    // ---------- doing what was asked ----------

    suspend fun order(o: TvOrder): String = orders(listOf(o))

    suspend fun orders(list: List<TvOrder>): String = one.withLock {
        if (list.singleOrNull()?.let { TvPilot.tidy(it).action } == "setup") return@withLock setUp()
        val r = pilot.run(list)
        if (list.any { TvPilot.tidy(it).action == "watch" }) { _view.update { it.copy(trail = pilot.trail) }; pilot.trail.forEach { Log.i(TAG, "play $it") } }
        // "Finding …" is over, whatever came of it.
        _view.update { it.copy(line = "") }
        Log.i(TAG, "${list.joinToString { "${it.action} ${it.value}".trim() }}: ${if (r.ok) "ok" else "not done"} (${r.need}): ${r.say}")
        when {
            r.need == TvNeed.SETUP && !r.ok -> { pending = list; setUp() }
            // The TV shows its code straight away, so the owner only has to read it out.
            r.need == TvNeed.PAIR -> { if (!r.ok) pending = list.filter { TvPilot.tidy(it).action in TvPilot.googleOnly }.ifEmpty { list }; pair() ?: r.say }
            else -> r.say
        }
    }

    /** Turns the TV on without any setting up or talking, for the welcome home. */
    suspend fun quietOn(): Boolean = spot().known && one.withLock { runCatching { pilot.run(TvOrder("on")).ok }.getOrDefault(false) }

    // ---------- the one-tap test ----------

    suspend fun test(): String {
        if (_view.value.checking) return _view.value.line
        _view.update { it.copy(checking = true, checks = emptyList(), line = "Testing every link to the TV…", choices = emptyList()) }
        val list = try { one.withLock { pilot.check { l -> _view.update { it.copy(checks = l) } } } } finally { _view.update { it.copy(checking = false) } }
        list.forEach { Log.i(TAG, "check ${it.how}: ${it.name}: ${it.line}") }
        val sum = TvCheck.sum(list)
        _view.update { it.copy(line = sum) }
        return sum
    }

    // ---------- setting up ----------

    /** Finds the TV (or uses [chosen]), learns every way into it, and pairs. */
    suspend fun setUp(chosen: String? = null): String = try { settingUp(chosen) } catch (e: kotlinx.coroutines.CancellationException) { _view.update { it.copy(busy = false, line = "") }; throw e }

    private suspend fun settingUp(chosen: String?): String {
        val before = _view.value.choices
        _view.update { TvView(line = "Looking for your TV…", busy = true, checks = it.checks) }
        closePairing()
        network()?.let { return say(it) }
        val was = spot()
        var found: TvFound? = when {
            chosen != null -> before.firstOrNull { it.host == chosen } ?: TvFound(chosen, was.name.ifBlank { "the TV" }, false, false)
            was.known && answers(was.host) -> TvFound(was.host, was.name.ifBlank { "the TV" }, false, false)
            else -> null
        }
        if (found == null) {
            val list = search()
            found = if (was.known) TvPilot.same(was, list) else null
            if (found == null) {
                val tvs = list.filter { it.tv }.ifEmpty { list }
                when {
                    tvs.isEmpty() -> return say("No TV answered on this Wi-Fi, ${who()}. Turn the TV on with its own remote and check it's on the same Wi-Fi as this phone. $STEPS")
                    tvs.size > 1 -> return say("I found ${tvs.size}: ${tvs.take(5).mapIndexed { i, c -> "${i + 1}, ${c.label}" }.joinToString("; ")}. Which one is yours?", choices = tvs.take(5))
                    else -> found = tvs.first()
                }
            }
        }
        val host = found!!.host
        val same = host == was.host
        // A TV that was paired stays paired when only its address changed.
        val keep = same || (was.name.isNotBlank() && TvPilot.same(was, listOf(found))?.let { it.label.equals(was.name, true) } == true)
        save(was.copy(address = host, name = found.label.takeIf { it != "the TV" } ?: was.name, googlePin = if (keep) was.googlePin else "", restCode = if (keep) was.restCode else "", mac = if (keep) was.mac else ""))
        _view.update { it.copy(line = "Trying ${found.label}…", busy = true) }

        val sip = withContext(Dispatchers.IO) { SimpleIpTv(host).probe() }
        val mac = if (sip) withContext(Dispatchers.IO) { SimpleIpTv(host).mac() } else null
        save(spot().copy(simpleIp = sip, mac = mac ?: spot().mac))
        Log.i(TAG, "simple ip: $sip")
        if (googleState(spot()) == GoogleTvRemote.State.Ready) return done("Your TV is ready, ${who()}: power, volume, apps, search, everything.")
        pair(sip)?.let { return it }
        if (sip) return done("Your TV is set up through Sony's Simple IP control, ${who()}: power, volume, inputs and the remote buttons work. Opening apps needs the TV's Google link, which didn't answer just now. Restart the TV and tap Test my TV to add it.")
        // Older Sony sets: their own web control, with a 4-digit code.
        return when (val r = withContext(Dispatchers.IO) { TvSetup.pair(host, CLIENT, null) }) {
            TvSetup.Pairing.ShowsPin -> { sonyPin = host to System.currentTimeMillis(); say("Your TV is showing a 4-digit code, ${who()}. Read it to me, or type it here.", waitingCode = true) }
            is TvSetup.Pairing.Paired -> { save(spot().copy(restCode = r.auth)); done("Your TV is set up, ${who()}.") }
            is TvSetup.Pairing.Failed -> say("I found ${found.label}, but it didn't let me in any way I know, ${who()}. $STEPS Then tap Find my TV again.")
        }
    }

    /** Asks the TV to show its code; null when its Google link doesn't answer. */
    suspend fun pair(sip: Boolean = spot().simpleIp): String? {
        val host = spot().host.ifBlank { return null }
        closePairing()
        val p = GoogleTvPairing(host, identity(), clientName = "JARVIS")
        return when (val r = withContext(Dispatchers.IO) { p.start() }) {
            GoogleTv.Pairing.ShowsCode -> {
                pairing = p to System.currentTimeMillis()
                say("Your TV is showing a 6-character code, ${who()}. Read it to me, or type it here. It's only this once." + if (sip) " Power and volume already work without it." else "", waitingCode = true)
            }
            is GoogleTv.Pairing.Paired -> { save(spot().copy(googlePin = r.serverPin)); done("Your TV is set up, ${who()}.") }
            is GoogleTv.Pairing.Failed -> { Log.i(TAG, "google tv: ${r.reason}"); p.close(); null }
        }
    }

    /** The code the owner read out or typed. */
    suspend fun code(text: String): String {
        pairing?.let { (p, at) ->
            if (System.currentTimeMillis() - at > CODE_MS) { closePairing(); return pair() ?: say("That code has run out, and the TV didn't show a new one. Tap Test my TV.") }
            val code = GoogleTv.codeFrom(text) ?: return say("It should be 6 letters and numbers, like 4F2B9C. Try again.", waitingCode = true)
            return when (val r = withContext(Dispatchers.IO) { p.finish(code) }) {
                is GoogleTv.Pairing.Paired -> { pairing = null; remote?.close(); remote = null; save(spot().copy(googlePin = r.serverPin)); done("Paired. Your TV is all yours, ${who()}.") }
                is GoogleTv.Pairing.Failed -> { val again = p.waiting; if (!again) closePairing(); if (again) say("That code didn't match: ${r.reason}. Read it to me once more.", waitingCode = true) else pair() ?: say("That didn't work: ${r.reason}. Tap Find my TV to start again.") }
                else -> say("The TV asked for a code again.", waitingCode = true)
            }
        }
        sonyPin?.let { (host, _) ->
            val pin = TvSetup.pinFrom(text) ?: return say("That code should be 4 digits.", waitingCode = true)
            sonyPin = null
            return when (val r = withContext(Dispatchers.IO) { TvSetup.pair(host, CLIENT, pin) }) {
                is TvSetup.Pairing.Paired -> { save(spot().copy(address = host, restCode = r.auth)); done("Paired. Your TV is ready, ${who()}.") }
                is TvSetup.Pairing.Failed -> say("That didn't work: ${r.reason}. Say \"set up my TV\" to try again.")
                TvSetup.Pairing.ShowsPin -> { sonyPin = host to System.currentTimeMillis(); say("The TV has a new code. Read me that one.", waitingCode = true) }
            }
        }
        return "The TV isn't waiting for a code."
    }

    /** Set up at last: now do what was asked in the first place. */
    private suspend fun done(line: String): String {
        val todo = pending; pending = emptyList()
        if (todo.isEmpty()) return say(line)
        say(line); delay(600)
        val r = pilot.run(todo)
        if (todo.any { TvPilot.tidy(it).action == "watch" }) _view.update { it.copy(trail = pilot.trail) }
        return say("$line ${r.say}")
    }

    private fun closePairing() { pairing?.first?.close(); pairing = null; sonyPin = null; _view.update { it.copy(waitingCode = false) } }

    fun forget() {
        closePairing(); remote?.close(); remote = null; pending = emptyList()
        settings.update { it.copy(tvAddress = "", tvCode = "", tvLink = "", tvGtvPin = "", tvSimpleIp = false, tvName = "", tvMac = "") }
        _view.value = TvView()
    }

    // ---------- TvHome ----------

    override fun spot(): TvSpot = settings.value.let { TvSpot(it.tvAddress, it.tvName, it.tvSimpleIp, it.tvGtvPin, it.tvCode, it.tvMac) }

    override suspend fun save(spot: TvSpot) {
        val link = when { spot.googlePin.isNotBlank() -> "gtv"; spot.simpleIp -> "sip"; spot.restCode.isNotBlank() -> "rest"; else -> "" }
        settings.update { it.copy(tvAddress = spot.address, tvName = spot.name, tvSimpleIp = spot.simpleIp, tvGtvPin = spot.googlePin, tvCode = spot.restCode, tvMac = spot.mac, tvLink = link) }
    }

    override fun network(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        // A VPN on top hides the Wi-Fi under it, so look at every network and not only the active one.
        @Suppress("DEPRECATION")
        val lan = cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } == true }
        if (lan) null else "Your phone isn't on Wi-Fi right now, so it can't reach the TV. Join the same Wi-Fi as the TV and tell me again."
    }.getOrNull()

    override fun simpleIp(spot: TvSpot): TvEyes? = if (spot.known) SimpleIpTv(spot.address) else null
    override fun rest(spot: TvSpot): TvWay? = if (spot.known && spot.restCode.isNotBlank()) BraviaTv(spot.address, spot.restCode) else null
    override fun cast(spot: TvSpot): TvWay? = if (spot.known) TvCast(spot.host) else null

    /** The line to the TV stays open between orders, so each one lands at once. */
    @Volatile private var remote: GoogleTvRemote? = null
    private var remoteFor = ""

    private fun remote(spot: TvSpot, typing: Boolean): GoogleTvRemote? {
        if (!spot.known || spot.googlePin.isBlank()) return null
        val id = TvIdentity.load(settings.value.tvGtvId) ?: return null
        val key = "${spot.host}|${spot.googlePin}|$typing"
        synchronized(this) {
            // 3.5.0: a line that can do more does for less, so "pause" right after a title doesn't wait for a new one.
            remote?.takeIf { remoteFor == key || !typing && remoteFor == "${spot.host}|${spot.googlePin}|true" && it.alive }?.let { return it }
            remote?.close()
            return GoogleTvRemote(spot.host, id, spot.googlePin, typing = typing).also { remote = it; remoteFor = key }
        }
    }

    /** 3.7.0: asks the TV to open an address, through its own remote control; false when that isn't paired or doesn't answer. */
    suspend fun openLink(link: String): Boolean { val s = spot(); if (!s.known) return false; if (!quietOn()) return false; val r = remote(s, false) ?: return false; return withContext(Dispatchers.IO) { runCatching { r.openLink(link); true }.getOrDefault(false) } }

    override fun google(spot: TvSpot, typing: Boolean): TvWay? = remote(spot, typing)
    override suspend fun googleState(spot: TvSpot): GoogleTvRemote.State? = remote(spot, false)?.let { r -> withContext(Dispatchers.IO) { r.state() } }

    override suspend fun wake(spot: TvSpot) = withContext(Dispatchers.IO) {
        val net = ownAddress()?.substringBeforeLast('.')
        runCatching { WakeUp.send(spot.mac, *listOfNotNull("255.255.255.255", net?.let { "$it.255" }, spot.host.ifBlank { null }).toTypedArray()) }
        Unit
    }

    // 3.5.0: a TV that isn't paired yet gets a certificate of the newer kind; a paired one keeps what it knows.
    private suspend fun identity(): TvIdentity = TvIdentity.load(settings.value.tvGtvId)?.takeIf { it.full || settings.value.tvGtvPin.isNotBlank() }
        ?: withContext(Dispatchers.Default) { TvIdentity.create() }.also { n -> settings.update { it.copy(tvGtvId = n.save()) } }

    private suspend fun answers(host: String): Boolean = TvSweep.find(listOf(host), DOORS, 1200).isNotEmpty()

    // ---------- 3.5.0: playing a title by name ----------

    /** Stand-ins for the emulator test; empty means the real ones. */
    @Volatile var youtubeBase = ""
    @Volatile var webBase: () -> String = { "" }

    override val titles: TitleFinder = TitleFinder(
        youtubeKey = { settings.value.appKeys[YOUTUBE].orEmpty() }, webKey = { settings.value.keys["groq"].orEmpty() }, region = java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "IN",
        youtube = { youtubeBase.ifBlank { "https://youtube.googleapis.com" } }, site = { youtubeBase.ifBlank { "https://www.youtube.com" } }, web = { webBase().ifBlank { "https://api.groq.com/openai/v1" } },
    )

    override fun playing(): TvPhone? = com.jithish.jarvis.services.NotificationReader.playing(context)
    override fun hushPhone() { com.jithish.jarvis.services.NotificationReader.pausePlaying(context) }
    override suspend fun voice(text: String): ByteArray? = sound(text)

    /** Keeps the owner's YouTube key and tries it with one search. */
    suspend fun youtubeKey(key: String): String {
        settings.update { it.copy(appKeys = if (key.isBlank()) it.appKeys - YOUTUBE else it.appKeys + (YOUTUBE to key.trim())) }
        val line = if (key.isBlank()) "" else { _view.update { it.copy(key = "Trying it…") }; titles.tryKey() }
        _view.update { it.copy(key = line) }; return line
    }

    // ---------- finding it ----------

    private fun ownAddress(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.filter { n -> cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } == true }
            .firstNotNullOfOrNull { n -> cm.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.address?.hostAddress }
    }.getOrNull()

    /** Everything that answers like a TV: when called by name first, then by knocking on every door of the home network. */
    override suspend fun search(): List<TvFound> = withContext(Dispatchers.IO) {
        coroutineScope {
            val called = async { ssdp() }; val named = async { announced() }
            val knocked = async { ownAddress()?.let { TvSweep.find(TvSweep.around(it), DOORS) }.orEmpty() }
            val answers = called.await().distinctBy { it.host }.map { f -> async { f to describe(f.location) } }.map { it.await() }
            val google = named.await(); val open = knocked.await()
            val hosts = (answers.map { it.first.host } + google.keys + open.keys).distinct()
            val all = hosts.map { h ->
                val a = answers.firstOrNull { it.first.host == h }; val name = google[h]; val ports = open[h].orEmpty()
                val sony = a?.first?.sony == true || a?.second?.isSony == true || name?.contains("sony", true) == true || name?.contains("bravia", true) == true || SimpleIp.PORT in ports
                val label = listOfNotNull(name?.takeIf { it.isNotBlank() }, a?.second?.label?.takeIf { it != "Unknown device" }).distinct().joinToString(", ").ifBlank { if (sony) "Sony TV" else if (GoogleTv.REMOTE_PORT in ports) "Google TV" else "A device" }
                TvFound(h, label, sony, name != null || GoogleTv.REMOTE_PORT in ports)
            }
            Log.i(TAG, "found ${all.size}: ${all.joinToString { "${it.label}${if (it.sony) " sony" else ""}${if (it.googleTv) " googletv" else ""}" }}")
            val tvs = all.filter { it.tv || Regex("""\btv\b|television""", RegexOption.IGNORE_CASE).containsMatchIn(it.label) }
            tvs.ifEmpty { all }.sortedWith(compareByDescending<TvFound> { it.sony }.thenByDescending { it.googleTv })
        }
    }

    private fun describe(location: String) = TvIdentify.describe(runCatching {
        quick.newCall(okhttp3.Request.Builder().url(location).build()).execute().use { it.body?.string().orEmpty() }
    }.getOrDefault(""))

    private val quick by lazy { okhttp3.OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build() }

    private fun multicast(tag: String): WifiManager.MulticastLock? = context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock(tag)?.apply { setReferenceCounted(false); runCatching { acquire() } }

    private fun ssdp(): List<TvSetup.Found> {
        val lock = multicast("jarvis-tv"); val found = mutableListOf<TvSetup.Found>()
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = 500
                val group = InetAddress.getByName(TvSetup.SSDP_HOST)
                repeat(2) {
                    for (st in TvSetup.searchTargets + "upnp:rootdevice") { val b = TvSetup.search(st).toByteArray(); runCatching { sock.send(DatagramPacket(b, b.size, group, TvSetup.SSDP_PORT)) } }
                    val until = System.currentTimeMillis() + 1900; val buf = ByteArray(2048)
                    while (System.currentTimeMillis() < until) {
                        val pkt = DatagramPacket(buf, buf.size)
                        if (runCatching { sock.receive(pkt) }.isFailure) continue
                        TvSetup.parse(String(pkt.data, 0, pkt.length), pkt.address.hostAddress ?: continue)?.let { found += it }
                    }
                }
            }
        } catch (e: Exception) { Log.w(TAG, "SSDP search failed: ${e.message}") } finally { runCatching { lock?.release() } }
        return found
    }

    /** Google TVs announce their remote service on the network; address to name. */
    private suspend fun announced(): Map<String, String> {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return emptyMap()
        val out = ConcurrentHashMap<String, String>(); val lock = multicast("jarvis-tv-nsd")
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String?, code: Int) {}
            override fun onStopDiscoveryFailed(t: String?, code: Int) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceLost(info: NsdServiceInfo?) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(i: NsdServiceInfo?, code: Int) {}
                        override fun onServiceResolved(i: NsdServiceInfo) { val h = i.host?.hostAddress ?: return; if (!h.contains(':')) out[h] = i.serviceName.orEmpty() }
                    })
                }
            }
        }
        try { runCatching { nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }; delay(3600) }
        finally { runCatching { nsd.stopServiceDiscovery(listener) }; runCatching { lock?.release() } }
        return out
    }

    companion object {
        private const val TAG = "JarvisTv"
        const val YOUTUBE = "youtube"
        private const val CODE_MS = 5 * 60_000L
        private val DOORS = listOf(SimpleIp.PORT, GoogleTv.REMOTE_PORT)
        private val CLIENT = "JARVIS:${android.os.Build.MODEL}"
        const val STEPS = "On the TV: Settings, Network and Internet, Local network setup, IP control, turn on Simple IP control. Under Remote start, choose On."
    }
}
