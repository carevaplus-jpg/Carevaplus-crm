package com.jithish.jarvis.engine

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.DailyRoutine
import com.jithish.jarvis.core.DailyRoutines
import com.jithish.jarvis.core.JobOrder
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionRunner
import com.jithish.jarvis.core.MissionStage
import com.jithish.jarvis.core.MissionTalk
import com.jithish.jarvis.core.Rein
import com.jithish.jarvis.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * 2.0.0: runs missions in the background, keeps the finished ones, and says how they went.
 * 3.6.0: several at once. A job goes on with the screen off and while other apps are in use, is kept
 * after every part, and is picked up again after a restart or when a free brain is back.
 */
class MissionDesk(private val context: Context, private val store: SecureStore, val runner: MissionRunner, /** Makes the finished document. */ private val paper: (Mission) -> Shelf.Saved?, private val said: (Mission) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _list = MutableStateFlow(MissionRunner.fromJson(store.get(KEY)))
    val list: StateFlow<List<Mission>> = _list.asStateFlow()
    private class Hand(val job: Job, val reins: Channel<Rein>)
    private val hands = java.util.concurrent.ConcurrentHashMap<Long, Hand>()
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    private var awake: PowerManager.WakeLock? = null

    init {
        // Written after every part, but not more than twice a second.
        scope.launch { for (x in dirty) { keep(); delay(500) } }
        // Whatever was under way when Android closed JARVIS goes on by itself.
        if (_list.value.any { it.open }) scope.launch { delay(4_000); wake() }
    }

    fun find(id: Long) = _list.value.firstOrNull { it.id == id }
    /** How many jobs are being worked on right now. */
    val active: Int get() = hands.size

    /** Starts it, or says why not. */
    fun start(asked: String): String {
        val goal = asked.trim().replaceFirstChar { it.uppercase() }
        if (_list.value.count { it.open } >= MOST) return "I'm on $MOST jobs already. Stop one first, or wait for one to finish."
        val id = maxOf(System.currentTimeMillis(), (_list.value.maxOfOrNull { it.id } ?: 0) + 1)
        val m = Mission(id, goal); _list.update { l -> listOf(m) + l.filter { it.open } + l.filterNot { it.open }.take(11 - l.count { it.open }) }
        go(m); return "On it. I'll split it up, work on the parts together and tell you when it's done."
    }

    private fun go(m: Mission, first: Rein? = null) {
        synchronized(hands) {
            hands[m.id]?.let { h -> first?.let { h.reins.trySend(it) }; return }
            val reins = Channel<Rein>(Channel.UNLIMITED).apply { first?.let { trySend(it) } }
            val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try { over(runner.go(m, reins, ::show)) }
                catch (e: kotlinx.coroutines.CancellationException) { keep(); throw e }
                catch (e: Throwable) {
                    android.util.Log.w(TAG, "mission", e)
                    val b = (find(m.id) ?: return@launch).copy(stage = MissionStage.Failed, end = System.currentTimeMillis(), report = "Something went wrong and I had to stop: ${e.message ?: e.javaClass.simpleName}.")
                    show(b); keep(); said(b)
                } finally { synchronized(hands) { hands.remove(m.id) }; settle(); /* Only a job no hand is on any more is woken by the alarm. */ if (find(m.id)?.stage == MissionStage.Resting) alarm() }
            }
            hands[m.id] = Hand(job, reins); job.start()
        }
        settle()
    }

    /** It has come to an end, or to a wait. */
    private fun over(m: Mission) {
        var end = m
        if (m.stage == MissionStage.Done && (m.output == "document" || m.result.length > 900) && m.result.isNotBlank()) runCatching { paper(m) }.getOrElse { android.util.Log.w(TAG, "paper", it); null }?.let { f -> end = m.copy(file = f.name, fileUri = f.uri.toString()); show(end) }
        keep()
        if (m.stage == MissionStage.Done) android.util.Log.i(TAG, "times: ${m.steps.size} parts, together ${m.together}, work ${m.workTime} ms, clock ${m.clockTime} ms, whole ${m.end - m.id} ms")
        if (m.stage != MissionStage.Resting && m.stage != MissionStage.Paused) said(end)
    }

    private fun show(m: Mission) {
        val old = find(m.id); _list.update { l -> l.map { if (it.id == m.id) m else it } }
        if (old == null || old.stage != m.stage || old.steps.map { it.state } != m.steps.map { it.state }) { android.util.Log.i(TAG, "${m.stage}: ${m.steps.joinToString { it.state.name }}"); JobService.look(context, this) }
        if (old == null || old.log.size != m.log.size) m.log.lastOrNull()?.let { android.util.Log.i(TAG, "note: ${it.text}") }
        dirty.trySend(Unit)
    }

    // ---------- the owner's hand on it ----------

    fun pause(id: Long) { hands[id]?.reins?.trySend(Rein.Pause) ?: find(id)?.takeIf { it.open }?.let { show(it.copy(stage = MissionStage.Paused, wakeAt = 0)); alarm() } }
    fun resume(id: Long) { find(id)?.takeIf { it.open && it.stage != MissionStage.Asking }?.let { m -> go(m.copy(steps = m.steps.map { it.copy(restUntil = 0) })) } }
    fun stop(id: Long) { val h = hands[id]; if (h != null) h.job.cancel() else find(id)?.takeIf { it.open }?.let { show(it.copy(stage = MissionStage.Stopped, report = "Stopped.", end = System.currentTimeMillis())); alarm() } }
    /** Something new about a job, at work or done already. */
    fun change(id: Long, text: String) { find(id)?.let { go(it, Rein.Change(text.trim().take(600))) } }
    fun screen(id: Long, part: Int, ok: Boolean) { find(id)?.let { go(it, Rein.Screen(part, ok)) } }
    fun forget(id: Long) { _list.update { l -> l.filterNot { it.id == id && !it.open } }; dirty.trySend(Unit) }
    fun pauseAll() = _list.value.filter { it.open }.forEach { pause(it.id) }

    /** Does what was said about the jobs and gives the words to answer with. */
    fun heed(o: JobOrder): String {
        fun names(ids: List<Long>) = ids.mapNotNull(::find).let { l -> if (l.size == 1) "\"${l[0].title.take(60)}\"" else "all ${l.size} jobs" }
        return when (o) {
            is JobOrder.Start -> { val l = o.goals.map { start(it) }; if (o.goals.size > 1 && l.all { it.startsWith("On it") }) "On it: ${o.goals.size} jobs at once. I'll tell you as each one is done." else l.firstOrNull { !it.startsWith("On it") } ?: l[0] }
            is JobOrder.Status -> MissionTalk.status(o.jobs.mapNotNull(::find))
            is JobOrder.Pause -> { val n = names(o.jobs); o.jobs.forEach(::pause); "Paused $n. Say \"continue the job\" when you want me to go on." }
            is JobOrder.Resume -> { val n = names(o.jobs); o.jobs.forEach(::resume); "Going on with $n." }
            is JobOrder.Stop -> { val n = names(o.jobs); o.jobs.forEach(::stop); "Stopped $n." }
            is JobOrder.Change -> { val n = names(listOf(o.job)); change(o.job, o.text); "Noted. I'm changing $n and redoing only the parts it touches." }
            is JobOrder.Which -> MissionTalk.which(o.jobs.mapNotNull(::find), o.what)
            is JobOrder.None -> "There's no job to ${o.what} right now."
            JobOrder.Show -> "The command centre."
        }
    }

    // ---------- staying awake, and waking ----------

    /** Goes on with what can: jobs cut off by a restart, and those whose wait is over. */
    fun wake() {
        val now = System.currentTimeMillis()
        for (m in _list.value) if (m.id !in hands.keys && (m.running || m.stage == MissionStage.Resting && m.wakeAt <= now + 2_000)) { android.util.Log.i(TAG, "going on: ${m.stage}, ${m.done} of ${m.steps.size}"); go(m) }
        alarm()
    }

    private fun pending() = PendingIntent.getBroadcast(context, 1209, Intent(context, MissionReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun alarm() {
        val am = context.getSystemService(AlarmManager::class.java); val at = _list.value.filter { it.stage == MissionStage.Resting && it.id !in hands.keys }.minOfOrNull { it.wakeAt }
        if (at == null) { am.cancel(pending()); return }
        val t = maxOf(at, System.currentTimeMillis() + 2_000)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pending()) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pending())
        android.util.Log.i(TAG, "sleeping: goes on in ${(t - System.currentTimeMillis()) / 1000} s")
    }

    /** The phone's processor is kept awake, and the note shown, only while a job is really being worked on. */
    @Synchronized private fun settle() {
        if (hands.isNotEmpty()) {
            if (awake == null) awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:mission").apply { setReferenceCounted(false) }
            runCatching { awake?.acquire(45 * 60_000L) }; JobService.start(context)
        } else { runCatching { awake?.let { if (it.isHeld) it.release() } }; JobService.stop(context) }
    }

    private fun keep() = store.put(KEY, MissionRunner.toJson(_list.value))

    companion object { const val TAG = "JarvisMission"; private const val KEY = "missions_v1"; /** Open jobs at a time. */ const val MOST = 4 }
}

/** A free brain is back, so a sleeping job goes on. */
class MissionReceiver : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { JarvisApp.engine.missions.wake() } }

/**
 * 3.6.0: tells Android that JARVIS is at work for the owner, so jobs keep the processor and the
 * internet with the screen off. Its note shows how far they are, with a button to pause them.
 */
class JobService : android.app.Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val desk = JarvisApp.engine.missions
        if (intent?.action == PAUSE) desk.pauseAll()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, note(this, desk), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE, note(this, desk))
            up = true
        } catch (e: Exception) { android.util.Log.w(MissionDesk.TAG, "without its own service: ${e.message}"); stopSelf() }
        if (desk.active == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onDestroy() { up = false; super.onDestroy() }

    companion object {
        private const val NOTE = 1210; private const val CHANNEL = "jarvis_jobs"; private const val PAUSE = "pause"
        @Volatile private var up = false; @Volatile private var shownAt = 0L

        /** From the background Android may refuse; the job then runs on beside "Hey Jarvis" or on the wake lock alone. */
        fun start(context: Context) { if (up) return; runCatching { context.startForegroundService(Intent(context, JobService::class.java)) }.onFailure { android.util.Log.w(MissionDesk.TAG, "service not allowed now: ${it.message}") } }
        fun stop(context: Context) { if (up) context.stopService(Intent(context, JobService::class.java)) }
        fun look(context: Context, desk: MissionDesk) { val t = System.currentTimeMillis(); if (!up || desk.active == 0 || t - shownAt < 700) return; shownAt = t; runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTE, note(context, desk)) } }

        private fun note(context: Context, desk: MissionDesk): Notification {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Jobs at work", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) })
            val l = desk.list.value.filter { it.running }; val busy = l.sumOf { it.busy }; val done = l.sumOf { it.done }; val all = l.sumOf { it.steps.size }
            val open = PendingIntent.getActivity(context, 12, Intent(context, com.jithish.jarvis.ui.MainActivity::class.java).putExtra(com.jithish.jarvis.ui.MainActivity.EXTRA_MISSIONS, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val pause = PendingIntent.getService(context, 14, Intent(context, JobService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(context, CHANNEL).setSmallIcon(com.jithish.jarvis.R.drawable.ic_tile).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
                .setContentTitle(when (l.size) { 0 -> "JARVIS"; 1 -> l[0].title; else -> "${l.size} jobs at once" })
                .setContentText(if (all == 0) "Splitting it into parts" else "$done of $all parts done" + if (busy > 1) ", $busy at once" else "")
                .setProgress(maxOf(all, 1), done, all == 0).addAction(Notification.Action.Builder(null, "Pause", pause).build()).build()
        }
    }
}

/** 2.0.0: daily routines, woken by Android's own alarm clock so they run with the phone asleep and after a restart. */
object RoutineAlarms {
    const val EXTRA = "routine_id"; private const val CHANNEL = "jarvis_routines"

    fun list(): List<DailyRoutine> = DailyRoutines.fromJson(JarvisApp.engine.settings.value.dailyRoutines).sortedBy { it.hour * 60 + it.minute }
    private fun save(l: List<DailyRoutine>) = JarvisApp.engine.settings.update { it.copy(dailyRoutines = DailyRoutines.toJson(l)) }

    fun add(context: Context, r: DailyRoutine): String {
        val same = list().firstOrNull { it.hour == r.hour && it.minute == r.minute && it.ask.equals(r.ask, true) }
        if (same == null) { save(list() + r); schedule(context, r) }
        val days = when (r.when_) { "Every day" -> "Every day"; "Weekdays" -> "On weekdays"; "Weekends" -> "At weekends"; else -> "On ${r.when_}" }
        return "$days at ${r.clock}, I'll do this: ${r.ask.replaceFirstChar { it.lowercase() }}."
    }

    fun set(context: Context, id: Long, on: Boolean) { save(list().map { if (it.id == id) it.copy(on = on) else it }); list().firstOrNull { it.id == id }?.let { if (on) schedule(context, it) else cancel(context, id) } }
    fun remove(context: Context, id: Long) { cancel(context, id); save(list().filterNot { it.id == id }) }

    fun rescheduleAll(context: Context) = list().filter { it.on }.forEach { schedule(context, it) }

    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(context, (id % Int.MAX_VALUE).toInt(), Intent(context, RoutineReceiver::class.java).putExtra(EXTRA, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun cancel(context: Context, id: Long) = context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))

    fun schedule(context: Context, r: DailyRoutine) {
        val at = r.next(ZonedDateTime.now()).toInstant().toEpochMilli(); val am = context.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, r.id)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, r.id))
        android.util.Log.i("JarvisRoutine", "next: ${r.clock} ${r.when_}: ${r.ask}")
    }

    /** Shows what the routine came to, for when the phone wasn't in earshot. */
    fun note(context: Context, r: DailyRoutine, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily routines", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(context, 11, Intent(context, com.jithish.jarvis.ui.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching { nm.notify((r.id % Int.MAX_VALUE).toInt(), Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(r.ask).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()) }
    }
}

class RoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val r = RoutineAlarms.list().firstOrNull { it.id == intent.getLongExtra(RoutineAlarms.EXTRA, -1) && it.on } ?: return
        RoutineAlarms.schedule(context, r)
        JarvisApp.engine.runRoutine(r)
    }
}

/** 3.0.0: an order kept for a later time ("turn off the TV in 20 minutes"), done by itself when the time comes. */
@kotlinx.serialization.Serializable
data class LaterOrder(val id: Long, val at: Long, val ask: String)

object LaterAlarms {
    const val EXTRA = "later_id"; private const val TAG = "JarvisLater"
    private val shape = kotlinx.serialization.builtins.ListSerializer(LaterOrder.serializer())

    fun list(): List<LaterOrder> = runCatching { com.jithish.jarvis.core.JarvisJson.decodeFromString(shape, JarvisApp.engine.settings.value.laters) }.getOrDefault(emptyList()).sortedBy { it.at }
    private fun save(l: List<LaterOrder>) = JarvisApp.engine.settings.update { it.copy(laters = com.jithish.jarvis.core.JarvisJson.encodeToString(shape, l)) }

    fun add(context: Context, at: ZonedDateTime, ask: String): String {
        val o = LaterOrder(System.currentTimeMillis(), at.toInstant().toEpochMilli(), ask.trim().trimEnd('.'))
        save(list() + o); schedule(context, o)
        return "${com.jithish.jarvis.core.Reminders.spoken(at, ZonedDateTime.now()).replaceFirstChar { it.uppercase() }}: ${o.ask.replaceFirstChar { it.lowercase() }}. I'll do it by myself then."
    }

    fun take(id: Long): LaterOrder? = list().firstOrNull { it.id == id }?.also { o -> save(list().filterNot { it.id == o.id }) }
    fun remove(context: Context, id: Long) { context.getSystemService(AlarmManager::class.java).cancel(pending(context, id)); save(list().filterNot { it.id == id }) }

    /** After a restart: what was missed by a few minutes is still done; anything older is only told. */
    fun rescheduleAll(context: Context) = list().forEach { schedule(context, it) }

    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(context, (id % Int.MAX_VALUE).toInt(), Intent(context, LaterReceiver::class.java).putExtra(EXTRA, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun schedule(context: Context, o: LaterOrder) {
        val am = context.getSystemService(AlarmManager::class.java); val at = maxOf(o.at, System.currentTimeMillis() + 3000)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, o.id)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, o.id))
        android.util.Log.i(TAG, "set: ${o.ask}")
    }
}

class LaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { LaterAlarms.take(intent.getLongExtra(LaterAlarms.EXTRA, -1))?.let { JarvisApp.engine.runLater(it) } }
}
