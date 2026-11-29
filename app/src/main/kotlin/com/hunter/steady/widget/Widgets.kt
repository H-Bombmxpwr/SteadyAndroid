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
import com.hunter.steady.MainActivity
import com.hunter.steady.SteadyApp
import com.hunter.steady.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Compact, already-worded numbers for widgets. No weight value, no cycle, no food names (lock-screen safe). */
@Serializable
data class WidgetSnapshot(val date: String = "", val caloriesLeft: Int = 0, val calorieBudget: Int = 0, val protein: Int = 0, val proteinTarget: Int = 0,
                          val water: Int = 0, val waterGoal: Int = 0, val carbs: Int = 0, val carbTarget: Int? = null, val workoutDone: Boolean = false,
                          val workoutPlanned: Boolean = false, val streak: Int = 0, val trackedGoals: List<String> = emptyList(), val shopping: ShoppingSnapshot = ShoppingSnapshot())

object Widgets {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "widget-snapshot.json")
    fun load(ctx: Context): WidgetSnapshot = runCatching { json.decodeFromString(WidgetSnapshot.serializer(), file(ctx).readText()) }.getOrDefault(WidgetSnapshot())

    /** The grocery list as widgets see it: already ordered by trip stop, already worded. */
    private fun shopping(g: SteadyGraph, tc: TimeContext, lastRevision: Int): ShoppingSnapshot = runCatching {
        val store = FoodPlanningStore(g, tc); val trip = store.trip(); val sys = g.plan!!.foodPlanning.unitSystem
        val items = trip.stops.flatMap { st -> st.items.map { ShoppingItem(it.line.key, it.line.name, it.line.toBuyText(sys), st.store) } } +
            trip.unassigned.map { ShoppingItem(it.key, it.name, it.toBuyText(sys), "Groceries") }
        ShoppingSnapshot(lastRevision + 1, items, emptyList())
    }.getOrDefault(ShoppingSnapshot())

    suspend fun publish(ctx: Context, g: SteadyGraph) {
        val plan = g.plan ?: return; val profile = g.profile ?: return
        val tc = TimeContext(); val today = tc.today()
        val t = CalorieEngine.targets(profile, plan, today, tc)
        val d = plan.dayLog(today) ?: DayLog(date = today)
        val snap = WidgetSnapshot(today.toString(), t.calories - d.totalCalories, t.calories, d.totalProtein, t.proteinGrams, d.waterOunces, t.waterOunces,
            d.totalFacts.carbsGrams.roundToIntSwift(), t.carbGrams, d.workouts.isNotEmpty(), plan.isWorkoutScheduled(today, tc.zone),
            CalorieEngine.streakStats(plan, t, tc).current, plan.enabledGoals.map { it.raw }, shopping(g, tc, load(ctx).shopping.revision))
        file(ctx).writeText(json.encodeToString(WidgetSnapshot.serializer(), snap))
        runCatching { TodayWidget().updateAll(ctx); ProteinWidget().updateAll(ctx); GroceryWidget().updateAll(ctx) }
        runCatching { OngoingStatus.update(ctx, snap) }
    }
}

private val bg = ColorProvider(Color(0xFF171C24)); private val fg = ColorProvider(Color.White); private val dim = ColorProvider(Color(0xB3FFFFFF))
private val accent = ColorProvider(Color(0xFF34D399))

private fun openLink(ctx: Context, path: String) = actionStartActivity(Intent(ctx, MainActivity::class.java).setData(Uri.parse("steady://$path")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

class AddWaterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val c = (context.applicationContext as SteadyApp).container
        if (c.repository.graph == null) c.repository.load()
        // Each tap is a fresh op id; the repository drops a re-delivered id.
        c.repository.mutate("widget-water-${System.nanoTime()}") { g -> g.plan?.let { p -> p.ensureDay(TimeContext().today()).waterOunces += maxOf(1, p.waterStepOunces) } }
    }
}

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(androidx.compose.ui.unit.DpSize(120.dp, 120.dp), androidx.compose.ui.unit.DpSize(250.dp, 120.dp), androidx.compose.ui.unit.DpSize(250.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = Widgets.load(context)
        val stale = s.date != TimeContext().today().toString()
        provideContent { TodayContent(context, s, stale) }
    }
    @Composable private fun TodayContent(ctx: Context, s: WidgetSnapshot, stale: Boolean) {
        val size = LocalSize.current
        val metrics = WidgetLayout.defaults(if (size.width < 200.dp) WidgetSize.SMALL else if (size.height < 200.dp) WidgetSize.MEDIUM else WidgetSize.LARGE, s.trackedGoals)
        Column(GlanceModifier.fillMaxSize().background(bg).padding(12.dp).cornerRadius(20.dp).clickable(openLink(ctx, "today"))) {
            Text(if (stale) "Steady — open to refresh" else "Today", style = TextStyle(color = dim, fontSize = 12.sp))
            metrics.forEach { m ->
                val (label, value) = when (m) {
                    WidgetMetric.CALORIES -> "Calories" to if (stale) "—" else (if (s.caloriesLeft >= 0) "${s.caloriesLeft} left" else "${-s.caloriesLeft} over")
                    WidgetMetric.PROTEIN -> "Protein" to if (stale) "—" else "${s.protein}/${s.proteinTarget} g"
                    WidgetMetric.WATER -> "Water" to if (stale) "—" else "${s.water}/${s.waterGoal} oz"
                    WidgetMetric.CARBS -> "Carbs" to if (stale) "—" else "${s.carbs}${s.carbTarget?.let { "/$it" } ?: ""} g"
                    WidgetMetric.WORKOUT -> "Workout" to if (s.workoutDone) "Done" else if (s.workoutPlanned) "Planned" else "Rest"
                    WidgetMetric.WEIGHT -> "Streak" to "${s.streak} days" // weight value is never shown on a widget
                }
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) { Text(label, GlanceModifier.defaultWeight(), style = TextStyle(color = dim)); Text(value, style = TextStyle(color = fg, fontWeight = FontWeight.Bold)) }
            }
            if (size.width >= 200.dp) Row(GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
                Button("Food", openLink(ctx, "log-food"), GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                Button("+Water", actionRunCallback<AddWaterAction>(), GlanceModifier.defaultWeight())
            }
        }
    }
}

class ProteinWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = Widgets.load(context); val stale = s.date != TimeContext().today().toString()
        provideContent {
            Column(GlanceModifier.fillMaxSize().background(bg).padding(12.dp).cornerRadius(20.dp).clickable(openLink(context, "log-food")),
                horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                Text("Protein", style = TextStyle(color = dim, fontSize = 12.sp))
                Text(if (stale) "—" else "${s.protein} g", style = TextStyle(color = accent, fontSize = 28.sp, fontWeight = FontWeight.Bold))
                Text("of ${s.proteinTarget} g", style = TextStyle(color = dim, fontSize = 12.sp))
            }
        }
    }
}

class GroceryWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = Widgets.load(context).shopping
        provideContent {
            Column(GlanceModifier.fillMaxSize().background(bg).padding(12.dp).cornerRadius(20.dp).clickable(openLink(context, "groceries"))) {
                Text(snap.currentStore ?: "Groceries", style = TextStyle(color = dim, fontSize = 12.sp))
                if (snap.items.isEmpty()) Text("No list yet — plan meals in Steady.", style = TextStyle(color = fg))
                else if (snap.isDone) Text("All done ✓", style = TextStyle(color = accent, fontWeight = FontWeight.Bold))
                else snap.next(5).forEach { i -> Text("• ${i.name.take(32)}  ${i.amount}", style = TextStyle(color = fg)) }
            }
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
        val open = android.app.PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).setData(Uri.parse("steady://today")), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, Reminders.CH_STATUS).setSmallIcon(com.hunter.steady.R.drawable.ic_stat_steady)
            .setContentTitle(if (s.caloriesLeft >= 0) "${s.caloriesLeft} cal left" else "${-s.caloriesLeft} cal over")
            .setContentText("Protein ${s.protein}/${s.proteinTarget} g · Water ${s.water}/${s.waterGoal} oz").setOngoing(false).setOnlyAlertOnce(true)
            .setSilent(true).setContentIntent(open).setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(androidx.core.app.NotificationCompat.Builder(ctx, Reminders.CH_STATUS).setSmallIcon(com.hunter.steady.R.drawable.ic_stat_steady).setContentTitle("Steady").build()).build()
        runCatching { nm.notify(4242, n) }
    }
}
