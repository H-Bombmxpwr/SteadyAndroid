package com.hunter.steady.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.hunter.steady.SteadyActivity
import com.hunter.steady.SteadyApp
import com.hunter.steady.domain.*
import kotlinx.coroutines.flow.first
import com.hunter.steady.data.AppSettings
import com.hunter.steady.ui.theme.ThemePalette
import com.hunter.steady.ui.theme.Tints
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.core.graphics.createBitmap
import androidx.glance.action.Action
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.TextAlign
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Compact, already-worded numbers for widgets. No weight value, no cycle, no food names (lock-screen safe). */
@Serializable
data class WidgetSnapshot(val date: String = "", val caloriesLeft: Int = 0, val calorieBudget: Int = 0, val protein: Int = 0, val proteinTarget: Int = 0,
                          val water: Double = 0.0, val waterGoal: Int = 0, val carbs: Int = 0, val carbTarget: Int? = null, val workoutDone: Boolean = false,
                          val workoutPlanned: Boolean = false, val streak: Int = 0, val trackedGoals: List<String> = emptyList(), val shopping: ShoppingSnapshot = ShoppingSnapshot(),
                          val workoutMinutes: Int = 0, val workoutNames: List<String> = emptyList(), val stops: List<PlanStop> = emptyList(), val sleepGoal: Double = 8.0)

object Widgets {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "widget-snapshot.json")
    fun load(ctx: Context): WidgetSnapshot = runCatching { json.decodeFromString(WidgetSnapshot.serializer(), file(ctx).readText()) }.getOrDefault(WidgetSnapshot())

    /** The grocery list as widgets see it: already ordered by trip stop, already worded. */
    private fun shopping(g: SteadyGraph, tc: TimeContext, lastRevision: Int): ShoppingSnapshot = runCatching {
        val store = FoodPlanningStore(g, tc); val trip = store.trip(); val sys = Units.use.food
        val items = trip.stops.flatMap { st -> st.items.map { ShoppingItem(it.line.key, it.line.name, it.line.toBuyText(sys), st.store) } } +
            trip.unassigned.map { ShoppingItem(it.key, it.name, it.toBuyText(sys), "Groceries") }
        ShoppingSnapshot(lastRevision + 1, items, emptyList())
    }.getOrDefault(ShoppingSnapshot())

    private fun write(ctx: Context, g: SteadyGraph): WidgetSnapshot? {
        val plan = g.plan ?: return null; val profile = g.profile ?: return null
        val tc = TimeContext(); val today = tc.today(); val book = TargetBook(profile, plan, tc)
        val t = book.targets(today); val d = plan.dayLog(today) ?: DayLog(date = today)
        val sessions = plan.sessions(today, tc.zone, d)
        // The dish is a food name, so a stop says which meal it is and no more.
        val stops = PlanStops.stops(SteadyGraph(profile, plan), today, tc.now(), tc)
        val snap = WidgetSnapshot(today.toString(), t.calories - d.totalCalories, t.calories, d.totalProtein, t.proteinGrams, d.water, t.waterOunces,
            d.totalFacts.carbs(t.netCarbs).roundToIntSwift(), t.carbGrams, d.workouts.isNotEmpty(), sessions.isNotEmpty(),
            CalorieEngine.streakStats(plan, book, tc).current, plan.enabledGoals.map { it.raw }, shopping(g, tc, load(ctx).shopping.revision),
            d.workoutMinutes, sessions.filter { !it.completed }.map { it.name }, stops, plan.sleepGoalHours)
        file(ctx).writeText(json.encodeToString(WidgetSnapshot.serializer(), snap))
        return snap
    }

    suspend fun publish(ctx: Context, g: SteadyGraph) {
        // First: the grocery list is worded as it's written.
        (ctx.applicationContext as SteadyApp).container.settings.current().unitSettings?.let { Units.use = it }
        val snap = write(ctx, g) ?: return
        runCatching { TodayWidget().updateAll(ctx); ProteinWidget().updateAll(ctx); GroceryWidget().updateAll(ctx) }
        runCatching { OngoingStatus.update(ctx, snap) }
    }

    /** What to draw now. After midnight the saved numbers are yesterday's, so today's are worked out first. */
    suspend fun current(ctx: Context): Pair<WidgetSnapshot, AppSettings> {
        val c = (ctx.applicationContext as SteadyApp).container
        val s = c.settings.current(); s.unitSettings?.let { Units.use = it }; ClockText.use24Hour = s.use24Hour
        var snap = load(ctx)
        if (snap.date != TimeContext().today().toString()) { if (c.repository.graph == null) runCatching { c.repository.load() }; snap = c.repository.graph?.let { runCatching { write(ctx, it) }.getOrNull() } ?: snap }
        return snap to s
    }
}

private class Look(s: AppSettings, ctx: Context) {
    val dark = when (s.appearance) { "dark" -> true; "light" -> false; else -> ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES }
    val palette = ThemePalette.from(s.palette)
    val background = if (dark) Color(0xFF0A0D13) else Color(0xFFEFF2F7)
    val ink = if (dark) Color.White else Color(0xFF0A0D13)
    val fg = ColorProvider(ink); val dim = ColorProvider(ink.copy(alpha = .62f)); val tile = ColorProvider(if (dark) Color(0xFF1C222D) else Color.White); val accent = ColorProvider(palette.a)
}

private fun openLink(ctx: Context, path: String) = actionStartActivity(Intent(ctx, SteadyActivity::class.java).setData(Uri.parse("steady://$path")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

class AddWaterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val c = (context.applicationContext as SteadyApp).container
        if (c.repository.graph == null) c.repository.load()
        // Each tap is a fresh op id; the repository drops a re-delivered id.
        c.repository.mutate("widget-water-${System.nanoTime()}") { g -> g.plan?.let { p -> p.ensureDay(TimeContext().today()).addWater(p.waterStep) } }
    }
}

/** One metric, however it's best shown: a dial toward a target where there is one, a plain value where there isn't. */
class Reading(val label: String, val headline: String, val caption: String, val tint: Color, val progress: Double? = null, val over: Boolean = false)

fun WidgetSnapshot.reading(m: WidgetMetric, now: Int, sleep: SleepWeek): Reading {
    fun share(a: Number, b: Int) = a.toDouble() / maxOf(1, b)
    return when (m) {
        WidgetMetric.CALORIES -> Reading("Calories", "%,d".format(kotlin.math.abs(caloriesLeft)), if (caloriesLeft >= 0) "cal left" else "cal over", Tints.food, share(calorieBudget - caloriesLeft, calorieBudget), caloriesLeft < 0)
        WidgetMetric.PROTEIN -> Reading("Protein", "$protein", "of $proteinTarget g", Tints.workout, share(protein, proteinTarget))
        WidgetMetric.WATER -> Reading("Water", Units.waterTotalAmount(water), "of ${Units.waterGoal(waterGoal)}", Tints.water, share(water, waterGoal))
        WidgetMetric.CARBS -> Reading("Carbs", "$carbs", carbTarget?.let { "of $it g" } ?: "g carbs", Tints.macro, carbTarget?.let { share(carbs, it) })
        WidgetMetric.WORKOUT -> when {
            workoutDone -> Reading("Workout", if (workoutMinutes > 0) "$workoutMinutes" else "Done", if (workoutMinutes > 0) "min done" else "workout", Tints.workout, 1.0)
            workoutNames.isNotEmpty() -> Reading("Workout", workoutNames[0], if (workoutNames.size > 1) "+${workoutNames.size - 1} more" else "planned", Tints.workout, 0.0)
            else -> Reading("Workout", "Rest", "rest day", Tints.workout)
        }
        // Half an hour's grace: lunch is still next at ten past twelve.
        WidgetMetric.NEXT -> stops.firstOrNull { it.minutes + 30 > now }?.let { Reading("Next up", it.title, it.time, Tints.food) } ?: Reading("Next up", "Clear", "nothing left", Tints.food)
        WidgetMetric.SLEEP -> sleep.nights.firstOrNull()?.let { Reading("Sleep", sleepText(it), "latest night", Tints.sleep, it / maxOf(1.0, sleepGoal)) } ?: Reading("Sleep", "—", "no sleep yet", Tints.sleep, 0.0)
        // The weight itself is never shown on a widget.
        WidgetMetric.WEIGHT -> Reading("Streak", "$streak", if (streak == 1) "day" else "days", Tints.weight)
    }
}

/** Everything a widget draws that isn't text: its sky, and the dials' marks. */
private object WidgetArt {
    fun gauge(px: Int, value: Double, tint: Color, ink: Color, ticks: Int): Bitmap {
        val b = createBitmap(px, px); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val mid = px / 2f; val outer = mid - px * .02f; val lit = value.coerceIn(0.0, 1.0)
        for (i in 0 until ticks) {
            val f = i.toDouble() / (ticks - 1); val a = Math.toRadians(135 + 270 * f); val major = i % 10 == 0; val inner = outer - px * if (major) .125f else .085f
            p.color = (if (lit > 0 && f <= lit + .001) tint else ink.copy(alpha = if (major) .28f else .16f)).toArgb(); p.strokeWidth = px * if (major) .024f else .018f
            c.drawLine(mid + cos(a).toFloat() * outer, mid + sin(a).toFloat() * outer, mid + cos(a).toFloat() * inner, mid + sin(a).toFloat() * inner, p)
        }
        return b
    }

    /** The app's sky, holding still: right for the hour, its planet's edge lit by the day. */
    fun sky(w: Int, h: Int, look: Look, progress: Double): Bitmap {
        val b = createBitmap(w, h); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val phase = SkyPhase.at(java.time.Instant.now(), java.time.ZoneId.systemDefault())
        val (top, low) = phase.colors(look.dark); val y = h * .34f; val solid = 0xFF000000.toInt()
        c.drawColor(look.background.toArgb())
        p.shader = LinearGradient(0f, 0f, 0f, y + h * .12f, top or solid, low or solid, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), y + h * .2f, p); p.shader = null
        val rng = kotlin.random.Random(75); val star = if (look.dark) Color(0xFFEAF1FF) else Color(0xFF4A5B7C)
        repeat(46) { p.color = star.copy(alpha = ((.2f + .6f * rng.nextFloat()) * phase.starStrength).toFloat()).toArgb(); c.drawCircle(rng.nextFloat() * w, rng.nextFloat() * (y + h * .1f), w * (.0014f + .002f * rng.nextFloat()), p) }
        val r = w * 1.55f; val cy = y + r; val lit = progress.coerceIn(0.0, 1.0).toFloat(); val deg = Math.toDegrees(kotlin.math.asin((w / 2f / r).toDouble())).toFloat() + 1
        p.style = Paint.Style.STROKE
        for ((width, a) in listOf(.05f to .07f, .025f to .09f)) { p.strokeWidth = w * width; p.color = look.palette.a.copy(alpha = a + .1f * lit).toArgb(); c.drawCircle(w / 2f, cy, r, p) }
        p.style = Paint.Style.FILL; p.color = look.background.toArgb(); c.drawCircle(w / 2f, cy, r, p); c.drawRect(0f, y + h * .2f, w.toFloat(), h.toFloat(), p)
        p.style = Paint.Style.STROKE; val box = RectF(w / 2f - r, y, w / 2f + r, y + 2 * r)
        p.strokeWidth = w * .003f; p.color = look.ink.copy(alpha = .14f).toArgb(); c.drawArc(box, -90 - deg, 2 * deg, false, p)
        if (lit > 0) { p.strokeWidth = w * .006f; p.strokeCap = Paint.Cap.ROUND; p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, look.palette.a.toArgb(), look.palette.b.toArgb(), Shader.TileMode.CLAMP); c.drawArc(box, -90 - deg * lit, 2 * deg * lit, false, p) }
        return b
    }
}

/** How far through the day, for the planet's edge. */
private fun WidgetSnapshot.dayProgress(): Double {
    val goals = trackedGoals.ifEmpty { listOf("calories", "protein", "water", "workout") }
    val parts = listOf(WidgetMetric.CALORIES, WidgetMetric.PROTEIN, WidgetMetric.WATER, WidgetMetric.WORKOUT).filter { it.raw in goals && !(it == WidgetMetric.WORKOUT && !workoutPlanned && !workoutDone) }
        .map { reading(it, 0, SleepWeek()).let { r -> if (r.over) 0.0 else minOf(1.0, r.progress ?: 0.0) } }
    return if (parts.isEmpty()) 0.0 else parts.average()
}

@Composable
private fun Backdrop(look: Look, progress: Double, onClick: Action, content: @Composable () -> Unit) {
    val size = LocalSize.current; val w = 480; val h = (w * size.height.value / maxOf(1f, size.width.value)).toInt().coerceIn(120, 640)
    Box(GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(ImageProvider(WidgetArt.sky(w, h, look, progress)), ContentScale.FillBounds).clickable(onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Dial(r: Reading, look: Look, side: Dp, modifier: GlanceModifier = GlanceModifier) {
    val tint = if (r.over) Tints.danger else r.tint; val long = r.headline.length
    Box(modifier.semantics { contentDescription = "${r.label}, ${r.headline} ${r.caption}" }, contentAlignment = Alignment.Center) {
        r.progress?.let { Image(ImageProvider(WidgetArt.gauge(150, it, tint, look.ink, if (side < 90.dp) 31 else 41)), null, GlanceModifier.size(side)) }
        Column(GlanceModifier.width(if (r.progress == null) side else side * .64f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(r.headline, style = TextStyle(color = if (r.over) ColorProvider(tint) else look.fg, fontSize = (side.value * if (long <= 4) .24f else if (long <= 6) .2f else .14f).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), maxLines = if (long > 8) 2 else 1)
            Text(r.caption, style = TextStyle(color = look.dim, fontSize = maxOf(9f, side.value * .1f).sp, textAlign = TextAlign.Center), maxLines = 1)
        }
    }
}

@Composable
private fun WidgetButton(a: WidgetAction, ctx: Context, look: Look, modifier: GlanceModifier) = Box(modifier.height(36.dp).cornerRadius(12.dp).background(look.tile)
    .clickable(a.path?.let { openLink(ctx, it) } ?: actionRunCallback<AddWaterAction>()).semantics { contentDescription = a.label }, contentAlignment = Alignment.Center) {
    Text(if (a == WidgetAction.LOG_WATER) "+ Water" else a.shortLabel, style = TextStyle(color = look.fg, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
}

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(120.dp, 120.dp), DpSize(250.dp, 120.dp), DpSize(250.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) { val (s, settings) = Widgets.current(context); provideContent { TodayContent(context, s, settings) } }

    @Composable private fun TodayContent(ctx: Context, s: WidgetSnapshot, settings: AppSettings) {
        val size = LocalSize.current; val look = Look(settings, ctx)
        val kind = if (size.width < 200.dp) WidgetSize.SMALL else if (size.height < 200.dp) WidgetSize.MEDIUM else WidgetSize.LARGE
        fun String.parts() = split(",").filter { it.isNotBlank() }
        val custom = when (kind) { WidgetSize.SMALL -> settings.widgetLayoutSmall; WidgetSize.MEDIUM -> settings.widgetLayoutMedium; WidgetSize.LARGE -> settings.widgetLayoutLarge }
        val now = TimeContext().let { it.minutesOfDay(it.now()) }; val sleep = runCatching { FoodJSON.json.decodeFromString(SleepWeek.serializer(), settings.sleepWeek) }.getOrDefault(SleepWeek())
        val all = WidgetLayout.metrics(kind, custom.parts(), s.trackedGoals).map { s.reading(it, now, sleep) }
        val buttons = WidgetLayout.buttons(kind, settings.widgetButtons.parts())
        Backdrop(look, s.dayProgress(), openLink(ctx, "today")) {
            Column(GlanceModifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                if (s.date.isEmpty()) { Text("Open Steady to get started", style = TextStyle(color = look.fg, textAlign = TextAlign.Center)); return@Column }
                if (kind == WidgetSize.SMALL) { all.firstOrNull()?.let { Dial(it, look, minOf(size.width, size.height) - 30.dp); Text(it.label, style = TextStyle(color = look.dim, fontSize = 11.sp)) } }
                else {
                    if (kind == WidgetSize.LARGE) Row(GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp)) { Text("${s.streak}", style = TextStyle(color = look.fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)); Text(" day streak", GlanceModifier.padding(top = 4.dp), style = TextStyle(color = look.dim, fontSize = 12.sp)) }
                    all.chunked(3).forEach { row -> Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) { row.forEach { Dial(it, look, 70.dp, GlanceModifier.defaultWeight()) } } }
                    Row(GlanceModifier.fillMaxWidth()) { buttons.forEachIndexed { i, a -> if (i > 0) Spacer(GlanceModifier.width(8.dp)); WidgetButton(a, ctx, look, GlanceModifier.defaultWeight()) } }
                }
            }
        }
    }
}

class ProteinWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (s, settings) = Widgets.current(context); val look = Look(settings, context)
        provideContent { val size = LocalSize.current
            Backdrop(look, s.protein.toDouble() / maxOf(1, s.proteinTarget), openLink(context, WidgetLayout.proteinTap(settings.proteinTap).path ?: "log-food")) {
                Column(GlanceModifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    Dial(s.reading(WidgetMetric.PROTEIN, 0, SleepWeek()), look, (minOf(size.width, size.height) - 34.dp).coerceIn(56.dp, 150.dp)); Text("Protein", style = TextStyle(color = look.dim, fontSize = 11.sp))
                }
            }
        }
    }
}

class GroceryWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (s, settings) = Widgets.current(context); val snap = s.shopping; val look = Look(settings, context)
        provideContent {
            Backdrop(look, 0.0, openLink(context, "groceries")) { Column(GlanceModifier.fillMaxSize().padding(14.dp)) {
                Text(snap.currentStore ?: "Groceries", style = TextStyle(color = look.fg, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(6.dp))
                if (snap.items.isEmpty()) Text("No list yet. Plan meals in Steady.", style = TextStyle(color = look.dim))
                else if (snap.isDone) Text("All done", style = TextStyle(color = look.accent, fontWeight = FontWeight.Bold))
                else snap.next(5).forEach { i -> Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) { Text(i.name, GlanceModifier.defaultWeight(), style = TextStyle(color = look.fg), maxLines = 1); Text(i.amount, style = TextStyle(color = look.dim), maxLines = 1) } }
            } }
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TodayWidget() }
class ProteinWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = ProteinWidget() }
class GroceryWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = GroceryWidget() }

/** Optional, user-enabled ongoing notification — the closest Android equivalent to the iOS Live Activity. Not a foreground service. */
object OngoingStatus {
    suspend fun update(ctx: Context, s: WidgetSnapshot) {
        val c = (ctx.applicationContext as SteadyApp).container
        val settings = c.settings.flow.first()
        val nm = androidx.core.app.NotificationManagerCompat.from(ctx)
        if (!settings.ongoingStatus || !Reminders.canPost(ctx)) { nm.cancel(4242); return }
        Reminders.channels(ctx)
        val open = android.app.PendingIntent.getActivity(ctx, 1, Intent(ctx, SteadyActivity::class.java).setData(Uri.parse("steady://today")), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, Reminders.CH_STATUS).setSmallIcon(com.hunter.steady.R.drawable.ic_stat_steady)
            .setContentTitle(if (s.caloriesLeft >= 0) "${s.caloriesLeft} cal left" else "${-s.caloriesLeft} cal over")
            .setContentText("Protein ${s.protein}/${s.proteinTarget} g · Water ${Units.waterTotalAmount(s.water)}/${Units.waterGoal(s.waterGoal)}").setOngoing(false).setOnlyAlertOnce(true)
            .setSilent(true).setContentIntent(open).setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(androidx.core.app.NotificationCompat.Builder(ctx, Reminders.CH_STATUS).setSmallIcon(com.hunter.steady.R.drawable.ic_stat_steady).setContentTitle("Steady").build()).build()
        runCatching { nm.notify(4242, n) }
    }
}
