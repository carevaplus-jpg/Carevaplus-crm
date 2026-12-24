package com.jithish.jarvis.engine

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.jithish.jarvis.core.AppApis
import com.jithish.jarvis.core.AppCard
import com.jithish.jarvis.core.AppCheck
import com.jithish.jarvis.core.AppDesk
import com.jithish.jarvis.core.AppKeep
import com.jithish.jarvis.core.AppPhone
import com.jithish.jarvis.core.AppTool
import com.jithish.jarvis.core.Apps
import com.jithish.jarvis.core.ChatGptPlan
import com.jithish.jarvis.core.Handed
import com.jithish.jarvis.core.PlanKeep
import com.jithish.jarvis.core.PlanPass
import com.jithish.jarvis.core.PlanProblem
import com.jithish.jarvis.core.PlanWeek
import com.jithish.jarvis.core.DayEvent
import com.jithish.jarvis.core.ExtraApp
import com.jithish.jarvis.core.ExtraApps
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.McpClient
import com.jithish.jarvis.core.McpProblem
import com.jithish.jarvis.core.Pass
import com.jithish.jarvis.core.SignIn
import com.jithish.jarvis.core.SignInPlace
import com.jithish.jarvis.data.SecureStore
import com.jithish.jarvis.data.SettingsRepo
import com.jithish.jarvis.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import java.net.InetAddress
import java.net.ServerSocket

/** How a connected app stands, for its card on the page. */
data class AppState(val check: AppCheck? = null, val busy: Boolean = false, val note: String = "")

/**
 * 3.0.0: the owner's other apps, joined to the phone. Keys and sign-ins are kept encrypted here and
 * go only to the service they belong to. The rest (what each app can do) is core's AppDesk.
 */
class AppDock(
    private val context: Context, private val store: SecureStore, private val settings: SettingsRepo, private val scope: CoroutineScope,
    private val made: (Shelf.Saved) -> Unit, private val live: suspend (String) -> String,
    /** Asks the ChatGPT plan alone. */ private val ask: suspend (String) -> String = { "" }, private val notice: (String) -> Unit = {},
) : AppKeep, AppPhone {
    private val _view = MutableStateFlow<Map<String, AppState>>(emptyMap())
    val view: StateFlow<Map<String, AppState>> = _view.asStateFlow()

    val desk = AppDesk(this, this, AppApis(keep = { name, mime, bytes -> Shelf.save(context, name, mime, bytes).also(made).name }), voice = { settings.value.elevenVoiceId }, at = { id -> elevenBase.takeIf { id == "elevenlabs" && it.isNotBlank() } })

    // ---------- 3.2.0: the ChatGPT plan ----------

    /** For the emulator test: stand-ins for OpenAI and ElevenLabs. */
    @Volatile var planBase = ""
    @Volatile var elevenBase = ""

    val plan = ChatGptPlan(object : PlanKeep {
        @Volatile private var held: PlanPass? = null
        override fun load(): PlanPass? = held ?: store.get("plan_pass")?.let { runCatching { JarvisJson.decodeFromString(PlanPass.serializer(), it) }.getOrNull() }?.also { held = it }
        override fun save(p: PlanPass) { held = p; store.put("plan_pass", JarvisJson.encodeToString(PlanPass.serializer(), p)); if (settings.value.planSignedIn != p.mayThink) settings.update { it.copy(planSignedIn = p.mayThink) } }
    }, auth = { planBase.ifBlank { ChatGptPlan.AUTH } }, api = { if (planBase.isBlank()) ChatGptPlan.API else "$planBase/v1" })

    /** Which models the plan offers, and how much JARVIS has used this week. */
    data class PlanFace(val models: List<com.jithish.jarvis.core.PlanModel> = emptyList(), val week: PlanWeek = PlanWeek(), /** Just signed in: say once whose plan this is. */ val welcome: Boolean = false)
    private val _planFace = MutableStateFlow(PlanFace(week = store.get("plan_week")?.let { runCatching { JarvisJson.decodeFromString(PlanWeek.serializer(), it) }.getOrNull() } ?: PlanWeek()))
    val planFace: StateFlow<PlanFace> = _planFace.asStateFlow()
    fun planSeen() = _planFace.update { it.copy(welcome = false) }

    /** One more request went to the plan. At the owner's own ceiling JARVIS stops using it till Monday, and says so once. */
    @Synchronized fun planUsed(tokens: Long) {
        val now = System.currentTimeMillis(); val cap = settings.value.planCap; val was = _planFace.value.week.full(cap, now)
        val w = _planFace.value.week.plus(tokens, now); _planFace.update { it.copy(week = w) }; store.put("plan_week", JarvisJson.encodeToString(PlanWeek.serializer(), w))
        if (!was && w.full(cap, now)) notice("I've used your ChatGPT plan $cap times this week, the most you allow. I'm on my free brains till Monday.")
    }
    fun planFull() = _planFace.value.week.full(settings.value.planCap, System.currentTimeMillis())

    /** Signed in is enough to ask OpenAI which models the plan has; JARVIS thinks with it once one is known. */
    override fun planReady() = settings.value.let { it.planSignedIn && it.planOn }
    override suspend fun planCheck(): AppCheck = try {
        val l = learnModels()
        if (l.isEmpty()) AppCheck(false, "You're signed in, but your plan offers no model for other apps.")
        else AppCheck(true, if (planFull()) "Resting till Monday: it's at the most you allow a week." else "Using your ChatGPT plan · ${settings.value.planName}")
    } catch (e: PlanProblem) { if (e.signIn) settings.update { it.copy(planSignedIn = false) }; AppCheck(false, e.message!!.replaceFirstChar { it.uppercase() } + if (e.signIn) ". Tap Continue with ChatGPT to sign in again." else ".") }
    override suspend fun planAsk(question: String): String = ask(question)

    private suspend fun learnModels(): List<com.jithish.jarvis.core.PlanModel> {
        val l = plan.models(); _planFace.update { it.copy(models = l) }
        val s = settings.value; val quick = l.firstOrNull { it.slug == s.planModel } ?: ChatGptPlan.quick(l); val deep = l.firstOrNull { it.slug == s.planDeep } ?: ChatGptPlan.deep(l)
        settings.update { it.copy(planModel = quick?.slug.orEmpty(), planName = quick?.name.orEmpty(), planDeep = deep?.slug.orEmpty(), planDeepName = deep?.name.orEmpty()) }
        return l
    }
    fun planPick(slug: String) { val m = _planFace.value.models.firstOrNull { it.slug == slug } ?: return; settings.update { it.copy(planModel = m.slug, planName = m.name) }; put("chatgpt") { AppState() } }

    /** Continue with ChatGPT: OpenAI's own page in the browser, and back here by itself. JARVIS never sees the password. */
    fun signInPlan() {
        signing?.cancel(); signingId = "chatgpt"
        signing = scope.launch {
            put("chatgpt") { it.copy(busy = true, note = "Opening OpenAI's page…") }
            var door: ServerSocket? = null
            try {
                val start = withContext(Dispatchers.IO) { plan.start(ChatGptPlan.RETURN) }
                door = withContext(Dispatchers.IO) { ServerSocket(Uri.parse(ChatGptPlan.RETURN).port, 4, InetAddress.getByName("127.0.0.1")) }
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(start.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                put("chatgpt") { it.copy(note = "Waiting for you to allow JARVIS in the browser…") }
                val path = withContext(Dispatchers.IO) { knock(door, Uri.parse(ChatGptPlan.RETURN).path!!) { p -> if ("state=${start.state}" in p) Result.success(p) else Result.failure(McpProblem("the sign-in didn't match, so I dropped it")) } }.getOrThrow()
                put("chatgpt") { it.copy(note = "Signing in…") }
                val pass = plan.finish(start, path)
                if (!pass.mayThink) put("chatgpt") { AppState(AppCheck(false, "You signed in, but didn't let JARVIS use your plan. Tap the button once more and allow it.")) }
                else { settings.update { it.copy(planSignedIn = true, planOn = true) }; if (checkNow("chatgpt").ok) _planFace.update { it.copy(welcome = true) } }
                Log.i(TAG, "plan sign-in: ${pass.mayThink}")
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_APPS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            } catch (e: kotlinx.coroutines.CancellationException) { put("chatgpt") { AppState() }; throw e }
            catch (e: Exception) { put("chatgpt") { AppState(AppCheck(false, "The sign-in didn't work: ${if (e is java.net.SocketTimeoutException) "nobody came back from the browser in time" else e.message ?: e.javaClass.simpleName}.")) } }
            finally { runCatching { door?.close() } }
        }
    }

    fun signOutPlan() = scope.launch {
        put("chatgpt") { it.copy(busy = true, note = "Signing out…") }
        val told = plan.signOut(); settings.update { it.copy(planSignedIn = false, planModel = "", planName = "", planDeep = "", planDeepName = "") }; _planFace.update { it.copy(models = emptyList(), welcome = false) }
        put("chatgpt") { AppState(if (told) null else AppCheck(false, "Signed out here, but I couldn't tell OpenAI. Take JARVIS off in ChatGPT's settings too.")) }
    }

    /** Opens the app with the words already in it, for the owner to send. If it won't take them, they're copied instead. */
    override suspend fun hand(card: AppCard, text: String, link: String): Handed = withContext(Dispatchers.Main) {
        val pkg = packageOf(card); val new = Intent.FLAG_ACTIVITY_NEW_TASK
        fun go(i: Intent) = runCatching { context.startActivity(i.addFlags(new)) }.isSuccess
        com.jithish.jarvis.ui.VoiceActivity.current?.finish()
        if (link.isNotBlank()) return@withContext if (pkg != null && go(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg)) || go(Intent(Intent.ACTION_VIEW, Uri.parse(link)))) Handed.READY else Handed.NO
        if (pkg == null) return@withContext Handed.NO
        if (text.isNotBlank()) {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg)
            if (context.packageManager.resolveActivity(share, 0) != null && go(share)) { Log.i(TAG, "handed to ${card.id}"); return@withContext Handed.READY }
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("JARVIS", text))
        }
        val open = context.packageManager.getLaunchIntentForPackage(pkg)
        if (open != null && go(open)) { Log.i(TAG, "opened ${card.id}"); if (text.isBlank()) Handed.READY else Handed.COPIED } else Handed.NO
    }

    private fun put(id: String, s: (AppState) -> AppState) = _view.update { it + (id to s(it[id] ?: AppState())) }

    // ---------- connecting ----------

    /** Asks the service something real, so "Connected" always means it works. */
    fun check(id: String) = scope.launch { checkNow(id) }

    suspend fun checkNow(id: String): AppCheck {
        put(id) { it.copy(busy = true, note = "Checking…") }
        val c = runCatching { withContext(Dispatchers.IO) { desk.check(id) } }.getOrElse { AppCheck(false, "The check stopped: ${it.message ?: it.javaClass.simpleName}.") }
        Log.i(TAG, "check $id: ${if (c.ok) "ok" else "no"}: ${c.line}")
        put(id) { AppState(c) }
        return c
    }

    fun checkAll() = scope.launch { for (c in Apps.all) if (desk.way(c.id) != null) checkNow(c.id); for (e in extras()) checkNow(e.id) }

    fun setKey(id: String, value: String) {
        val v = value.trim()
        settings.update { when (id) { "gemini" -> it.copy(keys = it.keys + ("gemini" to v)); "elevenlabs" -> it.copy(elevenKey = v); "chatgpt" -> it.copy(openaiKey = v); else -> it.copy(appKeys = it.appKeys + (id to v)) } }
        put(id) { AppState() }
    }

    fun switch(id: String, on: Boolean) { settings.update { it.copy(appsOff = if (on) it.appsOff - id else it.appsOff + id) }; put(id) { AppState() } }

    /** Takes the key or sign-in away, and everything the app had told JARVIS it can do. */
    fun remove(id: String) {
        signing?.takeIf { signingId == id }?.cancel()
        if (id == "chatgpt" && settings.value.planSignedIn) { signOutPlan(); return }
        // Signing out of ElevenLabs leaves the key for JARVIS's own voice alone.
        if (id == "elevenlabs" && tokens(id) != null) { desk.forget(id); store.put("app_place_$id", null); _view.update { it - id }; return }
        desk.forget(id); store.put("app_place_$id", null)
        if (Apps.byId(id) != null) setKey(id, "") else settings.update { it.copy(extraApps = ExtraApps.toJson(extras().filterNot { e -> e.id == id }), appKeys = it.appKeys - id) }
        if (id == "canva") settings.update { it.copy(appKeys = it.appKeys - "canva" - "canva_secret") }
        _view.update { it - id }
    }

    /** Adds any service that speaks MCP, by its address: with a key, a sign-in, or neither. */
    fun add(name: String, address: String, key: String) = scope.launch {
        val url = address.trim().let { if ("://" in it) it else "https://$it" }
        if (!McpClient.safe(url)) { put(ADD) { AppState(AppCheck(false, "That address can't be used. It has to start with https, or be on your home Wi-Fi.")) }; return@launch }
        val id = ExtraApps.id(name.ifBlank { Uri.parse(url).host.orEmpty() }, extras().map { it.id }.toSet() + Apps.all.map { it.id })
        settings.update { it.copy(extraApps = ExtraApps.toJson(extras() + ExtraApp(id, name.trim().ifBlank { Uri.parse(url).host.orEmpty() }, url)), appKeys = if (key.isBlank()) it.appKeys else it.appKeys + (id to key.trim())) }
        put(ADD) { AppState() }
        val c = checkNow(id)
        if (!c.ok && key.isBlank() && Regex("sign|401|unauthor", RegexOption.IGNORE_CASE).containsMatchIn(c.line)) signIn(id)
    }

    @Volatile private var signing: Job? = null
    private var signingId = ""

    /** Signs in on the service's own page in the phone's browser. The browser comes back to a door only this phone can reach. */
    fun signIn(id: String) {
        signing?.cancel(); signingId = id
        signing = scope.launch {
            put(id) { it.copy(busy = true, note = "Opening the sign-in page…") }
            var door: ServerSocket? = null
            try {
                val place = place(id) ?: if (id == "canva") throw McpProblem("paste the client ID and the secret first") else {
                    val url = desk.url(id) ?: throw McpProblem("there's no address for it")
                    SignIn().discover(url, null, Apps.RETURN).also { store.put("app_place_$id", JarvisJson.encodeToString(Place.serializer(), Place.of(it))) }
                }
                val flow = SignIn(); val start = flow.start(place, Apps.RETURN)
                door = withContext(Dispatchers.IO) { ServerSocket(Uri.parse(Apps.RETURN).port, 4, InetAddress.getByName("127.0.0.1")) }
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(start.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                put(id) { it.copy(note = "Waiting for you to allow JARVIS in the browser…") }
                val code = withContext(Dispatchers.IO) { knock(door, Uri.parse(Apps.RETURN).path!!) { SignIn.answer(it, start.state) } }.getOrThrow()
                put(id) { it.copy(note = "Signing in…") }
                save(id, flow.finish(place, start, code))
                val c = checkNow(id)
                Log.i(TAG, "sign-in $id: ${c.ok}")
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_APPS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            } catch (e: kotlinx.coroutines.CancellationException) { put(id) { AppState() }; throw e }
            catch (e: Exception) { put(id) { AppState(AppCheck(false, "The sign-in didn't work: ${if (e is java.net.SocketTimeoutException) "nobody came back from the browser in time" else e.message ?: e.javaClass.simpleName}.")) } }
            finally { runCatching { door?.close() } }
        }
    }

    /** Waits at the door for the browser, up to five minutes, and tells the owner they can go back. */
    private fun knock(door: ServerSocket, back: String, read: (String) -> Result<String>): Result<String> {
        val until = System.currentTimeMillis() + 5 * 60_000
        while (true) {
            door.soTimeout = (until - System.currentTimeMillis()).coerceAtLeast(1).toInt()
            door.accept().use { s ->
                s.soTimeout = 4000
                val path = runCatching { s.getInputStream().bufferedReader().readLine() }.getOrNull()?.split(' ')?.getOrNull(1).orEmpty()
                val mine = path.startsWith("$back?")
                val got = if (mine) read(path) else null
                val words = when { got == null -> "JARVIS"; got.isSuccess -> "That's it. You can go back to JARVIS."; else -> "That didn't work. Go back to JARVIS and try again." }
                val page = "<!doctype html><meta name=viewport content='width=device-width'><title>JARVIS</title><body style='background:#04060b;color:#e8f6ff;font:20px sans-serif;display:grid;place-items:center;height:90vh;text-align:center'><p>$words</p>"
                runCatching { s.getOutputStream().apply { write("HTTP/1.1 ${if (mine) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${page.toByteArray().size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n$page".toByteArray()); flush() } }
                if (got != null) return got
            }
        }
    }

    // ---------- AppKeep: what's kept, encrypted ----------

    @Serializable private data class SavedPass(val a: String, val r: String = "", val e: Long = 0)
    @Serializable private data class SavedTool(val n: String, val d: String, val s: JsonObject)
    @Serializable private data class Place(val authorize: String, val token: String, val id: String, val secret: String = "", val scope: String = "", val resource: String = "") {
        fun get() = SignInPlace(authorize, token, id, secret, scope, resource)
        companion object { fun of(p: SignInPlace) = Place(p.authorize, p.token, p.clientId, p.clientSecret, p.scope, p.resource) }
    }

    override fun key(id: String): String = settings.value.let { when (id) { "gemini" -> it.keys["gemini"]; "elevenlabs" -> it.elevenKey; "chatgpt" -> it.openaiKey; "canva" -> ""; else -> it.appKeys[id] }.orEmpty() }
    override fun tokens(id: String): Pass? = store.get("app_pass_$id")?.let { runCatching { JarvisJson.decodeFromString(SavedPass.serializer(), it) }.getOrNull() }?.let { Pass(it.a, it.r, it.e) }
    override fun save(id: String, t: Pass?) = store.put("app_pass_$id", t?.let { JarvisJson.encodeToString(SavedPass.serializer(), SavedPass(it.access, it.refresh, it.expiresAt)) })
    override fun place(id: String): SignInPlace? = if (id == "canva") settings.value.appKeys.let { k ->
        val cid = k["canva"].orEmpty(); val secret = k["canva_secret"].orEmpty()
        if (cid.isBlank() || secret.isBlank()) null else SignInPlace("https://www.canva.com/api/oauth/authorize", "https://api.canva.com/rest/v1/oauth/token", cid, secret)
    } else store.get("app_place_$id")?.let { runCatching { JarvisJson.decodeFromString(Place.serializer(), it).get() }.getOrNull() }
    override fun extras(): List<ExtraApp> = ExtraApps.fromJson(settings.value.extraApps)
    private val toolCache = java.util.concurrent.ConcurrentHashMap<String, List<AppTool>>()
    override fun tools(id: String): List<AppTool> = toolCache.getOrPut(id) { store.get("app_tools_$id")?.let { runCatching { JarvisJson.decodeFromString(ListSerializer(SavedTool.serializer()), it) }.getOrNull() }.orEmpty().map { AppTool(id, it.n, it.d, it.s) } }
    override fun saveTools(id: String, t: List<AppTool>) { toolCache[id] = t; store.put("app_tools_$id", if (t.isEmpty()) null else JarvisJson.encodeToString(ListSerializer(SavedTool.serializer()), t.map { SavedTool(it.name, it.description, it.schema) })) }
    override fun off(id: String) = id in settings.value.appsOff

    // ---------- AppPhone: the phone's own side ----------

    override fun installed(card: AppCard): Boolean = packageOf(card) != null
    fun packageOf(card: AppCard): String? = card.packages.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
    override suspend fun work(job: String): String = live(job)

    private fun may(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    override fun calendarAllowed() = may(Manifest.permission.READ_CALENDAR) && may(Manifest.permission.WRITE_CALENDAR)

    override suspend fun events(from: Long, to: Long): List<DayEvent> = withContext(Dispatchers.IO) {
        val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.VISIBLE, CalendarContract.Instances.RRULE, CalendarContract.Instances.STATUS)
        runCatching {
            CalendarContract.Instances.query(context.contentResolver, cols, from, to)?.use { c -> buildList {
                while (c.moveToNext()) if (c.getInt(6) != 0 && c.getInt(8) != CalendarContract.Events.STATUS_CANCELED) add(DayEvent(c.getLong(0), c.getString(1).orEmpty().ifBlank { "An event" }, c.getLong(2), c.getLong(3), c.getInt(4) == 1, c.getString(5).orEmpty(), !c.getString(7).isNullOrBlank()))
            } }.orEmpty()
        }.getOrElse { Log.w(TAG, "calendar: ${it.message}"); emptyList() }
    }

    /** The calendar new events go into: the owner's own main one, if it can be written to. */
    private fun writable(): Long? = runCatching {
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.Calendars.VISIBLE),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}", null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getLong(0), (if (c.getInt(1) == 1) 2 else 0) + (if (c.getInt(3) == 1) 1 else 0), c.getString(2).orEmpty())) }
        }?.maxByOrNull { (_, w, type) -> w * 2 + if (type == "com.google") 1 else 0 }?.first
    }.getOrNull()

    override suspend fun addEvent(title: String, start: Long, end: Long, place: String, note: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val v = ContentValues().apply { put(CalendarContract.Events.CALENDAR_ID, writable() ?: return@withContext false); put(CalendarContract.Events.TITLE, title); put(CalendarContract.Events.DTSTART, start); put(CalendarContract.Events.DTEND, end); put(CalendarContract.Events.EVENT_TIMEZONE, zone().id); put(CalendarContract.Events.EVENT_LOCATION, place); put(CalendarContract.Events.DESCRIPTION, note) }
            val id = ContentUris.parseId(context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return@withContext false)
            runCatching { context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply { put(CalendarContract.Reminders.EVENT_ID, id); put(CalendarContract.Reminders.MINUTES, 15); put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT) }) }
            true
        }.getOrElse { Log.w(TAG, "calendar add: ${it.message}"); false }
    }

    /** One day of a repeating event is changed or taken out by itself, never the whole series. */
    private fun oneDay(e: DayEvent, v: ContentValues) = context.contentResolver.insert(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_EXCEPTION_URI, e.id), v.apply { put(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, e.start) }) != null

    override suspend fun changeEvent(e: DayEvent, title: String?, start: Long?, end: Long?, place: String?): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val v = ContentValues().apply { title?.let { put(CalendarContract.Events.TITLE, it) }; place?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }; start?.let { put(CalendarContract.Events.DTSTART, it) }; if (!e.repeats) end?.let { put(CalendarContract.Events.DTEND, it) } else if (end != null) put(CalendarContract.Events.DURATION, "P${(end - (start ?: e.start)) / 1000}S") }
            if (v.size() == 0) false else if (e.repeats) oneDay(e, v) else context.contentResolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id), v, null, null) > 0
        }.getOrElse { Log.w(TAG, "calendar change: ${it.message}"); false }
    }

    override suspend fun removeEvent(e: DayEvent): Boolean = withContext(Dispatchers.IO) {
        runCatching { if (e.repeats) oneDay(e, ContentValues().apply { put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CANCELED) }) else context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id), null, null) > 0 }.getOrElse { Log.w(TAG, "calendar remove: ${it.message}"); false }
    }

    companion object { private const val TAG = "JarvisApps"; const val ADD = "_add" }
}
