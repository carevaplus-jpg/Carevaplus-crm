package com.jithish.jarvis.engine

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithish.jarvis.JarvisApp
import com.jithish.jarvis.core.Reminder
import com.jithish.jarvis.core.Reminders
import com.jithish.jarvis.ui.Orb

/**
 * 0.9.0: reminders that ring like an alarm. JARVIS keeps them in its encrypted settings and
 * asks Android to wake the phone at the time, even after a restart.
 */
object ReminderAlarms {
    private const val CHANNEL = "jarvis_reminders"
    const val EXTRA_ID = "reminder_id"
    const val SNOOZE_MIN = 10L

    fun list(): List<Reminder> = Reminders.fromJson(JarvisApp.engine.settings.value.reminders).sortedBy { it.atMillis }

    fun add(context: Context, atMillis: Long, text: String): Reminder {
        val r = Reminder(System.currentTimeMillis(), atMillis, text.trim().ifBlank { "your reminder" })
        save(list() + r)
        schedule(context, r)
        return r
    }

    fun remove(context: Context, id: Long) {
        cancel(context, id)
        save(list().filterNot { it.id == id })
    }

    fun snooze(context: Context, id: Long) {
        val r = list().firstOrNull { it.id == id } ?: return
        val again = r.copy(atMillis = System.currentTimeMillis() + SNOOZE_MIN * 60_000)
        save(list().map { if (it.id == id) again else it })
        schedule(context, again)
    }

    /** After a restart or an update, set every reminder again; ones missed while off ring now. */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        list().forEach { r -> schedule(context, if (r.atMillis < now) r.copy(atMillis = now + 5_000) else r) }
    }

    private fun save(list: List<Reminder>) {
        JarvisApp.engine.settings.update { it.copy(reminders = Reminders.toJson(list)) }
    }

    private fun pending(context: Context, id: Long, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(
            context, (id % Int.MAX_VALUE).toInt(),
            Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun schedule(context: Context, r: Reminder) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, r.id) ?: return
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) {
            val show = PendingIntent.getActivity(context, 7, Intent(context, com.jithish.jarvis.ui.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(r.atMillis, show), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.atMillis, pi)
        }
    }

    private fun cancel(context: Context, id: Long) {
        pending(context, id, PendingIntent.FLAG_NO_CREATE)?.let { context.getSystemService(AlarmManager::class.java).cancel(it) }
        context.getSystemService(NotificationManager::class.java).cancel((id % Int.MAX_VALUE).toInt())
    }

    fun ring(context: Context, id: Long) {
        val r = list().firstOrNull { it.id == id } ?: return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the reminder screen rings itself
                enableVibration(true)
            })
        }
        val open = Intent(context, ReminderActivity::class.java).putExtra(EXTRA_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val full = PendingIntent.getActivity(context, (id % Int.MAX_VALUE).toInt(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(label: String, what: String) = Notification.Action.Builder(null, label,
            PendingIntent.getBroadcast(context, (id % 100000).toInt() * 3 + what.length, Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id).putExtra("do", what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("JARVIS reminder")
            .setContentText(r.text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .addAction(action("Done", "done"))
            .addAction(action("Snooze ${SNOOZE_MIN} min", "snooze"))
            .build()
        runCatching { nm.notify((id % Int.MAX_VALUE).toInt(), n) }
        // On many phones the full-screen screen only shows while locked; open it directly too.
        runCatching { context.startActivity(open) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderAlarms.EXTRA_ID, -1)
        if (id < 0) return
        when (intent.getStringExtra("do")) {
            "done" -> { ReminderActivity.current?.finish(); ReminderAlarms.remove(context, id) }
            "snooze" -> { ReminderActivity.current?.finish(); context.getSystemService(NotificationManager::class.java).cancel((id % Int.MAX_VALUE).toInt()); ReminderAlarms.snooze(context, id) }
            else -> ReminderAlarms.ring(context, id)
        }
    }
}

/** The ringing screen: JARVIS says the reminder, then the alarm rings until Done or Snooze. */
class ReminderActivity : ComponentActivity() {
    private var tone: Ringtone? = null
    private var id = -1L
    private val stopper = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        id = intent.getLongExtra(ReminderAlarms.EXTRA_ID, -1)
        val r = ReminderAlarms.list().firstOrNull { it.id == id }
        if (r == null) { finish(); return }
        val engine = JarvisApp.engine
        val line = engine.reminderLine(r.text)
        setContent { RingScreen(r.text, onDone = { done() }, onSnooze = { snooze() }) }
        engine.sayReminder(line)
        // Let JARVIS speak first, then ring.
        stopper.postDelayed({ startTone() }, 3500)
        stopper.postDelayed({ stopTone() }, 3500 + 90_000)
    }

    private fun startTone() {
        if (isFinishing) return
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        tone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            runCatching { play() }
        }
    }

    private fun stopTone() { runCatching { tone?.stop() }; tone = null }

    private fun done() { ReminderAlarms.remove(this, id); finish() }
    private fun snooze() {
        getSystemService(NotificationManager::class.java).cancel((id % Int.MAX_VALUE).toInt())
        ReminderAlarms.snooze(this, id)
        JarvisApp.engine.sayReminder("Very well. I'll remind you again in ${ReminderAlarms.SNOOZE_MIN} minutes.")
        finish()
    }

    override fun onDestroy() {
        stopper.removeCallbacksAndMessages(null)
        stopTone()
        if (current === this) current = null
        super.onDestroy()
    }

    companion object { @Volatile var current: ReminderActivity? = null }
}

@Composable
private fun RingScreen(text: String, onDone: () -> Unit, onSnooze: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF02060C), Color(0xFF061420), Color(0xFF02060C)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
            Text("REMINDER", color = Color(0xFF52D8FF), fontSize = 13.sp, letterSpacing = 4.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(28.dp))
            Orb(Phase.Speaking, 0.4f, size = 170.dp)
            Spacer(Modifier.height(28.dp))
            Text(text.replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center, lineHeight = 32.sp)
            Spacer(Modifier.height(48.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pill("Snooze ${ReminderAlarms.SNOOZE_MIN} min", Color(0x22FFFFFF), onSnooze)
                Pill("Done", Color(0xFF1FA8D6), onDone)
            }
        }
    }
}

@Composable
private fun Pill(label: String, fill: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(28.dp)).background(fill).border(1.dp, Color(0x5552D8FF), RoundedCornerShape(28.dp))
            .clickable(onClick = onClick).padding(horizontal = 26.dp, vertical = 16.dp),
    ) { Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}
