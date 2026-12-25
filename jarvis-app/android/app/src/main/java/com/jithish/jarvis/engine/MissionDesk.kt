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
import com.jithish.jarvis.core.Mission
import com.jithish.jarvis.core.MissionRunner
import com.jithish.jarvis.core.MissionStage
import com.jithish.jarvis.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** 2.0.0: runs one mission at a time in the background, keeps the finished ones, and says how it went. */
class MissionDesk(private val context: Context, private val store: SecureStore, private val runner: MissionRunner, private val done: (Mission) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _list = MutableStateFlow(MissionRunner.fromJson(store.get(KEY)))
    val list: StateFlow<List<Mission>> = _list.asStateFlow()
    private var job: Job? = null
    val running: Mission? get() = _list.value.firstOrNull { it.running }

    /** Starts it, or says why not. */
    fun start(asked: String): String {
        val goal = asked.trim().replaceFirstChar { it.uppercase() }
        running?.let { return "I'm still on a mission: ${it.goal}. Say \"stop the mission\" first, or wait for it." }
        val id = System.currentTimeMillis()
        _list.update { (listOf(Mission(id, goal)) + it).take(12) }
        job = scope.launch {
            val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:mission").apply { acquire(12 * 60_000L) }
            try {
                val end = runner.run(goal, id) { m -> _list.update { l -> l.map { if (it.id == id) m else it } }; android.util.Log.i(TAG, "${m.stage}: ${m.steps.joinToString { it.state.name }}") }
                keep(); done(end)
            } catch (e: kotlinx.coroutines.CancellationException) { keep(); throw e }
            catch (e: Throwable) { android.util.Log.w(TAG, "mission", e); val m = (running ?: return@launch).copy(stage = MissionStage.Failed, report = "Something went wrong and I had to stop: ${e.message ?: e.javaClass.simpleName}."); _list.update { l -> l.map { if (it.id == id) m else it } }; keep(); done(m) }
            finally { runCatching { awake.release() } }
        }
        return "On it. I'll plan it, work through it and tell you when it's checked."
    }

    fun stop(): Boolean { val on = running != null; job?.cancel(); return on }
    fun forget(id: Long) { _list.update { l -> l.filterNot { it.id == id && !it.running } }; keep() }
    private fun keep() = store.put(KEY, MissionRunner.toJson(_list.value))

    companion object { const val TAG = "JarvisMission"; private const val KEY = "missions_v1" }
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
