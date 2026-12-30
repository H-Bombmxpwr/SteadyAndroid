package com.hunter.steady.platform

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.hunter.steady.R
import com.hunter.steady.SteadyActivity

/**
 * The rest between sets. Kept as a start and a length, so it carries on if Android closes Steady mid-rest; an alarm says
 * when it's over if you're in another app.
 */
object RestTimer {
    data class Rest(val startedAt: Long, val seconds: Int, /** "Bench press · 135 lb × 8" */ val next: String) {
        val endsAt get() = startedAt + seconds * 1000L
        fun left(now: Long) = maxOf(0L, endsAt - now)
    }
    const val ACTION_OVER = "com.hunter.steady.REST_OVER"
    private const val PREFS = "steady_rest"; private const val NOTE = 4300
    /** Long over is forgotten, not shown the next morning. */
    private const val STALE = 10 * 60_000L

    var current by mutableStateOf<Rest?>(null); private set

    fun restore(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE); val start = p.getLong("start", 0)
        current = if (start == 0L) null else Rest(start, p.getInt("seconds", 0), p.getString("next", "") ?: "").takeIf { System.currentTimeMillis() < it.endsAt + STALE }
    }

    fun start(ctx: Context, seconds: Int, next: String) = set(ctx, Rest(System.currentTimeMillis(), seconds, next))
    fun add(ctx: Context, seconds: Int) { current?.let { set(ctx, it.copy(seconds = maxOf(1, it.seconds + seconds))) } }
    fun stop(ctx: Context) { set(ctx, null); NotificationManagerCompat.from(ctx).cancel(NOTE) }

    private fun set(ctx: Context, r: Rest?) {
        current = r
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { if (r == null) clear() else { putLong("start", r.startedAt); putInt("seconds", r.seconds); putString("next", r.next) } }
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_OVER), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (r == null) ctx.getSystemService(AlarmManager::class.java).cancel(pi) else Reminders.setAlarm(ctx, r.endsAt, pi)
    }

    /** The alarm. On screen, the bar has already said so. */
    @SuppressLint("MissingPermission")
    fun over(ctx: Context) {
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || !Reminders.canPost(ctx)) return
        if (current == null) restore(ctx)
        val next = current?.next ?: return
        Reminders.channels(ctx)
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, SteadyActivity::class.java).setAction(Intent.ACTION_MAIN).setData(Uri.parse("steady-rest://over")), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, Reminders.CH_REST).setSmallIcon(R.drawable.ic_stat_steady).setContentTitle("Rest over").setContentText(if (next.isEmpty()) "Time for your next set." else "Next: $next")
            .setContentIntent(open).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_HIGH).setTimeoutAfter(STALE).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTE, n) }
    }
}
