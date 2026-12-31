package com.hunter.steady.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hunter.steady.SteadyApp
import com.hunter.steady.data.AppSettings
import com.hunter.steady.data.LoadState
import com.hunter.steady.domain.*
import com.hunter.steady.platform.HealthConnect
import com.hunter.steady.platform.TrainingFeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

/** Thin UI façade: state from the repository/settings, writes via the repository's single mutation path. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as SteadyApp).container
    val repo = c.repository
    val settingsStore = c.settings
    val exercises get() = c.exerciseDb
    val state: StateFlow<LoadState> = repo.state
    val settings: StateFlow<AppSettings> = settingsStore.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val lock get() = c.lock
    val social get() = c.social
    val messages = c.messages
    val undo = UndoCenter()
    val gemini by lazy { com.hunter.steady.platform.Gemini(getApplication()) { settings.value } }
    val coach by lazy { com.hunter.steady.platform.Coach(gemini) }
    init { CalorieEngine.todaysWeather = { c.weather.current(settings.value) } }

    /** Fresh each call so day boundaries and time-zone changes are always current. */
    val tc: TimeContext get() {
        val clock = Clock.systemDefaultZone()
        val first: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        return TimeContext(clock, clock.zone, first)
    }
    val today: LocalDate get() = tc.today()

    fun mutate(opId: String? = null, block: (SteadyGraph) -> Unit) {
        viewModelScope.launch { repo.mutate(opId) { g -> block(g) } }
    }

    fun mutatePlan(block: (Plan, SteadyGraph) -> Unit) = mutate { g -> g.plan?.let { block(it, g) } }

    fun updateSettings(change: (AppSettings) -> AppSettings) { viewModelScope.launch { settingsStore.update(change) } }

    fun launch(block: suspend () -> Unit) { viewModelScope.launch { block() } }

    fun weatherNow(): WeatherContext? = c.weather.current(settings.value)

    /** Every day's targets, each with its own training and goals. For streaks, stats and the calendar. */
    fun book(g: SteadyGraph): TargetBook? { val p = g.plan ?: return null; val pr = g.profile ?: return null
        p.saltLoss = SaltLoss.from(settings.value.saltLoss) ?: SaltLoss.TYPICAL
        return TargetBook(pr, p, tc)
    }

    /** Add (or with a negative amount, take back) water, with an Undo on offer. */
    fun addWater(ounces: Double, date: LocalDate = today) {
        mutatePlan { p, _ -> p.ensureDay(date).addWater(ounces) }
        if (ounces > 0) undo.add(UndoCenter.Kind.WATER, ounces) { g -> g.plan?.ensureDay(date)?.addWater(-ounces) } else undo.clear()
    }

    /** Hours slept, by the day someone woke up. */
    val nights = MutableStateFlow<Map<LocalDate, Double>>(emptyMap())
    fun sleepWeek(): SleepWeek = runCatching { FoodJSON.json.decodeFromString(SleepWeek.serializer(), settings.value.sleepWeek) }.getOrDefault(SleepWeek())
    fun loadSleep() { viewModelScope.launch {
        if (!settingsStore.current().healthConnectEnabled) return@launch
        val hc = HealthConnect(getApplication()); if (hc.status() != HealthConnect.Status.Available) return@launch
        val intervals = runCatching { hc.sleep(14, tc) }.getOrNull() ?: return@launch
        nights.value = HealthImport.sleepByWakeDay(intervals, tc)
        val week = FoodJSON.json.encodeToString(SleepWeek.serializer(), HealthImport.sleepWeek(intervals, tc))
        if (week != settings.value.sleepWeek) settingsStore.update { it.copy(sleepWeek = week) }
    } }

    /** What came in while Steady was closed: a watch's workouts and weigh-ins, and changes to the training plan. */
    fun syncOnOpen() { viewModelScope.launch {
        if (settingsStore.current().healthConnectEnabled) { runCatching { importHealth(7) }; loadSleep() }
        repo.graph?.takeIf { it.plan != null }?.let { com.hunter.steady.platform.AutoBackup(getApplication()).runIfDue(it, today) }
        val plan = repo.graph?.plan ?: return@launch
        val last = plan.oldestFeedSync
        if (plan.hasTrainingFeed && (last == null || last.isBefore(tc.now().minusSeconds(4 * 3600)))) TrainingFeed.sync(repo, tc, exercises)
    } }

    data class Imported(val weights: Int, val workouts: Int, val steps: Long?, val missing: Set<String>)
    suspend fun importHealth(days: Long): Imported {
        val app = getApplication<Application>(); val snap = HealthConnect(app).read(days, tc)
        val n = if (snap.weights.isEmpty() && snap.sessions.isEmpty()) null else repo.mutate { g -> val p = g.plan!!
            val w = HealthImport.mergeWeights(p, snap.weights, app.packageName, tc); val s = HealthImport.mergeWorkouts(p, snap.sessions, app.packageName, tc)
            HealthImport.mergeDuplicateWorkouts(p, tc); w to s }
        return Imported(n?.first ?: 0, n?.second ?: 0, snap.stepsToday, snap.missing)
    }

    fun targets(g: SteadyGraph, date: LocalDate): DailyTargets? {
        val p = g.plan ?: return null; val pr = g.profile ?: return null
        p.saltLoss = SaltLoss.from(settings.value.saltLoss) ?: SaltLoss.TYPICAL
        val phase = if (pr.cycleTracking) CycleEngine.status(p.cycles, date)?.phase else null
        return CalorieEngine.targets(pr, p, date, tc, weather = c.weather.current(settings.value), cyclePhase = phase)
    }
}
