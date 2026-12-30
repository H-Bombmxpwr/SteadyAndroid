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
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hunter.steady.SteadyActivity
import com.hunter.steady.R
import com.hunter.steady.SteadyApp
import com.hunter.steady.data.AppSettings
import com.hunter.steady.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Port of NotificationManager.swift: weigh-in, hydration nudges, streak guard, workouts, supplements.
 *
 * Android alarms fire once and vanish on reboot or force stop, so the next few days are always queued up and rebuilt
 * from persisted state on app start, every commit, every delivered reminder, a nightly refresh, boot, app update and
 * time/zone change. Alarms are allowed to fire in Doze: exact when the user has allowed "Alarms & reminders",
 * otherwise inexact. Notification text never includes weight, cycle or food details (lock-screen privacy).
 */
object Reminders {
    const val CH_WEIGH = "weighin"; const val CH_WATER = "hydration"; const val CH_WORKOUT = "workouts"; const val CH_STREAK = "streak"
    const val CH_SUPP = "supplements"; const val CH_PREP = "prep"; const val CH_FRIENDS = "friends"; const val CH_STATUS = "status"; const val CH_BED = "bedtime"; const val CH_REST = "rest"
    const val ACTION_FIRE = "com.hunter.steady.REMINDER"; const val ACTION_WATER = "com.hunter.steady.LOG_WATER"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf(CH_WEIGH to "Weigh-in", CH_WATER to "Hydration", CH_WORKOUT to "Workouts", CH_STREAK to "Streak", CH_SUPP to "Supplements",
            CH_PREP to "Meal prep, thaw & pack", CH_FRIENDS to "Friends", CH_STATUS to "Ongoing status", CH_BED to "Bedtime", CH_REST to "Rest timer").forEach { (id, name) ->
            nm.createNotificationChannel(NotificationChannel(id, name, when (id) { CH_STATUS -> NotificationManager.IMPORTANCE_LOW; CH_REST -> NotificationManager.IMPORTANCE_HIGH; else -> NotificationManager.IMPORTANCE_DEFAULT })
                .apply { lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE })
        }
    }

    /** [id] names the reminder (and its notification); [key] is that reminder on one particular day. */
    data class Planned(val id: Int, val channel: String, val title: String, val body: String, val at: ZonedDateTime, val waterAction: Boolean = false) {
        val key get() = "$id-${at.toLocalDate()}"
    }

    /** Days queued ahead, so reminders keep coming even if the nightly refresh is held back. */
    const val DAYS_AHEAD = 3
    private const val BEDTIME_LEAD = 30L
    private const val PREFS = "steady_reminders"
    private const val ACTION_REFRESH = "com.hunter.steady.REFRESH_REMINDERS"
    private const val REFRESH_HOUR = 3 // before the earliest weigh-in time (4:00)

    /** Pure: every reminder from today through [DAYS_AHEAD] days, including today's that have already passed. */
    fun plan(s: AppSettings, g: SteadyGraph, tc: TimeContext): List<Planned> {
        val plan = g.plan ?: return emptyList(); val profile = g.profile ?: return emptyList()
        val out = mutableListOf<Planned>()
        for (d in 0 until DAYS_AHEAD) {
            val day = tc.today().plusDays(d.toLong())
            fun at(h: Int, m: Int) = day.atTime(h, m).atZone(tc.zone)
            if (s.remindersWeighIn) out.add(Planned(1, CH_WEIGH, "Weigh-in", "Step on the scale before breakfast.", at(s.weighInHour, 0)))
            if (s.remindersWater) listOf(10, 13, 16).forEachIndexed { i, h -> out.add(Planned(10 + i, CH_WATER, "Water check", "A bottle now keeps the day on track.", at(h, 0), waterAction = true)) }
            if (s.remindersWorkouts) plan.sessions(day, tc.zone).forEachIndexed { i, ss ->
                if (!ss.completed) out.add(Planned(30 + i, CH_WORKOUT, "Coming up: ${ss.name}", "Starts at ${ClockText.format(ss.startMinutes)}.", at(ss.hour, ss.minute).minusMinutes(30)))
            }
            if (s.remindersSupplements) plan.supplements.forEachIndexed { i, sp ->
                if (sp.remind && sp.isDue(day)) out.add(Planned(100 + i, CH_SUPP, "Supplements", "Time for ${sp.name}.", at(sp.hour, sp.minute)))
            }
        }
        if (s.remindersBedtime) {
            val sleep = runCatching { FoodJSON.json.decodeFromString(SleepWeek.serializer(), s.sleepWeek) }.getOrDefault(SleepWeek())
            // From last night: past midnight, that evening's bedtime can still be ahead. This week's short nights only say something about tonight.
            for (d in -1 until DAYS_AHEAD) {
                val day = tc.today().plusDays(d.toLong()); val bed = Bedtime.on(g, day, if (d < 1) sleep else SleepWeek(wakes = sleep.wakes), tc) ?: continue
                out.add(Planned(200, CH_BED, "In bed by ${bed.time}", bed.line(plan.sleepGoalHours), bed.moment(day, tc).atZone(tc.zone).minusMinutes(BEDTIME_LEAD)))
            }
        }
        // Today only: whether tomorrow needs saving isn't known yet. The nightly refresh queues each new day's.
        if (s.remindersStreak) {
            val book = TargetBook(profile, plan, tc)
            val met = plan.dayLog(tc.today())?.let { CalorieEngine.dayCounts(it, plan, book.targets(it.date), tc) } ?: false
            val streak = CalorieEngine.streakStats(plan, book, tc).current
            if (!met && streak > 0) out.add(Planned(70, CH_STREAK, "Keep your $streak-day streak", "There's still time to log today.", tc.today().atTime(20, 0).atZone(tc.zone)))
        }
        return out
    }

    /**
     * Which queued alarms (key → fire time) to cancel. One whose time has passed may still be on its way (inexact alarms
     * arrive late), so it's left alone as long as it's still wanted; cancelling it would silently lose the reminder.
     */
    fun toCancel(queued: Map<String, Long>, planned: List<Planned>, nowMs: Long): Set<String> {
        val byKey = planned.associateBy { it.key }
        return queued.filter { (key, at) ->
            val p = byKey[key]
            p == null || (p.at.toInstant().toEpochMilli() <= nowMs && at > nowMs)
        }.keys
    }

    @Synchronized
    fun reschedule(ctx: Context, s: AppSettings, g: SteadyGraph, tc: TimeContext = TimeContext()) {
        cancelLegacy(ctx)
        val now = tc.now().toEpochMilli()
        val planned = plan(s, g, tc)
        val queued = queued(ctx)
        val cancel = toCancel(queued, planned, now)
        cancel.forEach { cancel(ctx, it) }
        val upcoming = planned.filter { it.at.toInstant().toEpochMilli() > now }
        upcoming.forEach { p ->
            val i = fireIntent(ctx, p.key).putExtra("channel", p.channel).putExtra("title", p.title).putExtra("body", p.body)
                .putExtra("water", p.waterAction).putExtra("id", p.id)
            setAlarm(ctx, p.at.toInstant().toEpochMilli(), PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        val next = (queued - cancel) + upcoming.associate { it.key to it.at.toInstant().toEpochMilli() }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("queued", next.map { "${it.key}|${it.value}" }.toSet()).apply()

        val refresh = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_REFRESH), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (s.anyReminder) {
            val at = tc.now().atZone(tc.zone).let { n -> n.toLocalDate().atTime(REFRESH_HOUR, 0).atZone(tc.zone).let { if (it.isAfter(n)) it else it.plusDays(1) } }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), refresh)
        } else am.cancel(refresh)
    }

    /** Rebuild from what's saved on the phone, loading it first if the app was just woken up. */
    suspend fun refresh(app: SteadyApp) {
        val c = app.container
        if (c.repository.graph == null) c.repository.load()
        c.repository.graph?.let { reschedule(app, c.settings.flow.first(), it) }
    }

    /** Android 12+ needs the user's OK ("Alarms & reminders") for to-the-minute alarms. */
    fun canBeExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    internal fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        // The permission can be withdrawn between the check and the call.
        if (canBeExact(ctx)) try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); return } catch (_: SecurityException) {}
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun fireIntent(ctx: Context, key: String) = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE).setData(Uri.parse("steady-reminder://$key"))

    private fun cancel(ctx: Context, key: String) {
        PendingIntent.getBroadcast(ctx, 0, fireIntent(ctx, key), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            ?.let { ctx.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
    }

    private fun queued(ctx: Context): Map<String, Long> = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("queued", emptySet()).orEmpty()
        .mapNotNull { e -> e.substringAfter('|').toLongOrNull()?.let { e.substringBefore('|') to it } }.toMap()

    /** Alarms queued by versions that kept one per reminder ("ids"); they survive an app update and would arrive twice. */
    private fun cancelLegacy(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("ids", null) ?: return
        ids.mapNotNull { it.toIntOrNull() }.forEach { id ->
            PendingIntent.getBroadcast(ctx, id, fireIntent(ctx, "$id"), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                ?.let { ctx.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
        }
        prefs.edit().remove("ids").apply()
    }

    @Synchronized
    fun cancelAll(ctx: Context) {
        cancelLegacy(ctx)
        queued(ctx).keys.forEach { cancel(ctx, it) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("queued").apply()
    }

    /** False when the permission was never given, or notifications were switched off for Steady in system settings. */
    fun canPost(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext as SteadyApp
        when (intent.action) {
            Reminders.ACTION_FIRE -> {
                if (Reminders.canPost(ctx)) post(ctx, intent)
                refresh(app) // queue the days after this one
            }
            RestTimer.ACTION_OVER -> RestTimer.over(ctx)
            Reminders.ACTION_WATER -> {
                val op = intent.getStringExtra("op") ?: return
                val pending = goAsync()
                app.container.scope.launch {
                    try {
                        if (app.container.repository.graph == null) app.container.repository.load()
                        app.container.repository.mutate(op) { g -> g.plan?.let { p -> p.ensureDay(TimeContext().today()).addWater(p.waterStep) } }
                    } finally { pending.finish() }
                }
            }
            // Nightly refresh, boot, app update, time/zone change, "Alarms & reminders" just allowed.
            else -> refresh(app)
        }
    }

    private fun refresh(app: SteadyApp) {
        val pending = goAsync()
        app.container.scope.launch { try { runCatching { Reminders.refresh(app) } } finally { pending.finish() } }
    }

    @android.annotation.SuppressLint("MissingPermission") // canPost() checked by the caller
    private fun post(ctx: Context, intent: Intent) {
        Reminders.channels(ctx)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, SteadyActivity::class.java).setData(Uri.parse("steady://today")), PendingIntent.FLAG_IMMUTABLE)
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
