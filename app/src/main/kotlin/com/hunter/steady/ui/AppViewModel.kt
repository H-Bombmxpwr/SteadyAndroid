package com.hunter.steady.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hunter.steady.SteadyApp
import com.hunter.steady.data.AppSettings
import com.hunter.steady.data.LoadState
import com.hunter.steady.domain.*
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
    val messages = c.messages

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

    fun targets(g: SteadyGraph, date: LocalDate): DailyTargets? {
        val p = g.plan ?: return null; val pr = g.profile ?: return null
        p.saltLoss = SaltLoss.from(settings.value.saltLoss) ?: SaltLoss.TYPICAL
        val phase = if (pr.cycleTracking) CycleEngine.status(p.cycles, date)?.phase else null
        return CalorieEngine.targets(pr, p, date, tc, weather = c.weather.current(settings.value), cyclePhase = phase)
    }
}
