package com.hunter.steady.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hunter.steady.MainActivity
import com.hunter.steady.R
import com.hunter.steady.SteadyApp
import com.hunter.steady.data.AppSettings
import com.hunter.steady.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Port of NotificationManager.swift. Inexact alarms (no exact-alarm permission): weigh-in, hydration nudges,
 * streak guard, workouts, supplements, prep. Rebuilt from persisted state on boot, time/zone change and after
 * every commit. Notification text never includes weight, cycle or food details (lock-screen privacy).
 */
object Reminders {
    const val CH_WEIGH = "weighin"; const val CH_WATER = "hydration"; const val CH_WORKOUT = "workouts"; const val CH_STREAK = "streak"
    const val CH_SUPP = "supplements"; const val CH_PREP = "prep"; const val CH_FRIENDS = "friends"; const val CH_STATUS = "status"
    const val ACTION_FIRE = "com.hunter.steady.REMINDER"; const val ACTION_WATER = "com.hunter.steady.LOG_WATER"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf(CH_WEIGH to "Weigh-in", CH_WATER to "Hydration", CH_WORKOUT to "Workouts", CH_STREAK to "Streak", CH_SUPP to "Supplements",
            CH_PREP to "Meal prep, thaw & pack", CH_FRIENDS to "Friends", CH_STATUS to "Ongoing status").forEach { (id, name) ->
            nm.createNotificationChannel(NotificationChannel(id, name, if (id == CH_STATUS) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
                .apply { lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE })
        }
    }

    data class Planned(val id: Int, val channel: String, val title: String, val body: String, val at: ZonedDateTime, val waterAction: Boolean = false)

    /** Pure: what should be scheduled in the next 24 h given the latest data (recomputed, never stale). */
    fun plan(s: AppSettings, g: SteadyGraph, tc: TimeContext): List<Planned> {
        val plan = g.plan ?: return emptyList(); val profile = g.profile ?: return emptyList()
        val now = tc.now().atZone(tc.zone); val out = mutableListOf<Planned>()
        fun next(h: Int, m: Int): ZonedDateTime { var t = now.withHour(h).withMinute(m).withSecond(0).withNano(0); if (!t.isAfter(now)) t = t.plusDays(1); return t }
        if (s.remindersWeighIn) out.add(Planned(1, CH_WEIGH, "Weigh-in", "Step on the scale before breakfast.", next(s.weighInHour, 0)))
        if (s.remindersWater) listOf(10, 13, 16).forEachIndexed { i, h -> out.add(Planned(10 + i, CH_WATER, "Water check", "A bottle now keeps the day on track.", next(h, 0), waterAction = true)) }
        if (s.remindersWorkouts) plan.sessions(tc.today(), tc.zone).filter { !it.completed }.forEachIndexed { i, ss ->
            val at = tc.today().atTime(ss.hour, ss.minute).atZone(tc.zone).minusMinutes(30)
            if (at.isAfter(now)) out.add(Planned(30 + i, CH_WORKOUT, "Coming up: ${ss.name}", "Starts at ${ClockText.format(ss.startMinutes)}.", at))
        }
        if (s.remindersSupplements) plan.supplements.filter { it.remind && it.isDue(tc.today()) }.forEachIndexed { i, sp ->
            val at = tc.today().atTime(sp.hour, sp.minute).atZone(tc.zone)
            if (at.isAfter(now)) out.add(Planned(50 + i, CH_SUPP, "Supplements", "Time for ${sp.name}.", at))
        }
        if (s.remindersStreak) {
            val t = CalorieEngine.targets(profile, plan, tc)
            val met = plan.dayLog(tc.today())?.let { CalorieEngine.dayCounts(it, plan, t, tc) } ?: false
            val streak = CalorieEngine.streakStats(plan, t, tc).current
            val at = now.withHour(20).withMinute(0).withSecond(0)
            if (!met && streak > 0 && at.isAfter(now)) out.add(Planned(70, CH_STREAK, "Keep your $streak-day streak", "There's still time to log today.", at))
        }
        return out
    }

    fun reschedule(ctx: Context, s: AppSettings, g: SteadyGraph, tc: TimeContext = TimeContext()) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        cancelAll(ctx)
        val planned = plan(s, g, tc)
        ctx.getSharedPreferences("steady_reminders", Context.MODE_PRIVATE).edit().putStringSet("ids", planned.map { "${it.id}" }.toSet()).apply()
        planned.forEach { p ->
            val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE).setData(Uri.parse("steady-reminder://${p.id}"))
                .putExtra("channel", p.channel).putExtra("title", p.title).putExtra("body", p.body).putExtra("water", p.waterAction).putExtra("id", p.id)
            val pi = PendingIntent.getBroadcast(ctx, p.id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.setWindow(AlarmManager.RTC_WAKEUP, p.at.toInstant().toEpochMilli(), 10 * 60_000L, pi)
        }
    }

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val ids = ctx.getSharedPreferences("steady_reminders", Context.MODE_PRIVATE).getStringSet("ids", emptySet()).orEmpty()
        ids.mapNotNull { it.toIntOrNull() }.forEach { id ->
            val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE).setData(Uri.parse("steady-reminder://$id"))
            PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { am.cancel(it) }
        }
    }

    fun canPost(ctx: Context) = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext as SteadyApp
        when (intent.action) {
            Reminders.ACTION_FIRE -> {
                if (!Reminders.canPost(ctx)) return
                val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setData(Uri.parse("steady://today")), PendingIntent.FLAG_IMMUTABLE)
                val b = NotificationCompat.Builder(ctx, intent.getStringExtra("channel") ?: Reminders.CH_WEIGH).setSmallIcon(R.drawable.ic_stat_steady)
                    .setContentTitle(intent.getStringExtra("title")).setContentText(intent.getStringExtra("body")).setContentIntent(open).setAutoCancel(true)
                if (intent.getBooleanExtra("water", false)) {
                    // Each delivery carries a unique op id: a retried/duplicate tap adds water once.
                    val op = "notif-water-${System.currentTimeMillis()}"
                    val wi = Intent(ctx, ReminderReceiver::class.java).setAction(Reminders.ACTION_WATER).setData(Uri.parse("steady-op://$op")).putExtra("op", op)
                    b.addAction(0, "Log a bottle", PendingIntent.getBroadcast(ctx, 9001, wi, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
                runCatching { NotificationManagerCompat.from(ctx).notify(intent.getIntExtra("id", 0), b.build()) }
            }
            Reminders.ACTION_WATER -> {
                val op = intent.getStringExtra("op") ?: return
                val pending = goAsync()
                app.container.scope.launch {
                    try {
                        if (app.container.repository.graph == null) app.container.repository.load()
                        app.container.repository.mutate(op) { g -> g.plan?.let { p -> p.ensureDay(TimeContext().today()).waterOunces += maxOf(1, p.waterStepOunces) } }
                    } finally { pending.finish() }
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val pending = goAsync()
                app.container.scope.launch {
                    try {
                        if (app.container.repository.graph == null) app.container.repository.load()
                        app.container.repository.graph?.let { Reminders.reschedule(ctx, app.container.settings.flow.first(), it) }
                    } finally { pending.finish() }
                }
            }
        }
    }
}

object Location {
    /** One coarse fix on explicit request; no background location, no continuous updates. */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun coarse(ctx: Context): Pair<Double, Double>? {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = ctx.getSystemService(android.location.LocationManager::class.java)
        val last = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null) return last.latitude to last.longitude
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            runCatching {
                lm.getCurrentLocation(android.location.LocationManager.NETWORK_PROVIDER, null, ctx.mainExecutor) { loc -> if (cont.isActive) cont.resumeWith(Result.success(loc?.let { it.latitude to it.longitude })) }
            }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(null)) }
        }
    }
}
