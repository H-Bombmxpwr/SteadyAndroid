package com.hunter.steady.data

import androidx.room.withTransaction
import com.hunter.steady.data.db.*
import com.hunter.steady.domain.SteadyGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Loading → Content, or a recovery state that never pretends an unreadable store is empty (spec §2, §5). */
sealed class LoadState {
    object Loading : LoadState()
    data class Ready(val graph: SteadyGraph, val version: Long) : LoadState()
    data class Failed(val message: String) : LoadState()
}

/**
 * The single mutation path. Every caller — screen, widget, notification action, importer —
 * goes through [mutate], which edits a fresh copy of the graph and commits only the rows that
 * changed, in one Room transaction. Side effects (widget refresh, reminders) run after commit.
 */
class SteadyRepository(
    private val db: SteadyDatabase,
    /** Runs on the working copy ahead of every change, for what has to be settled as things stood. */
    private val beforeChange: (SteadyGraph) -> Unit = {},
    private val afterCommit: suspend (SteadyGraph) -> Unit = {},
) {
    private val mutex = Mutex()
    private var rows: Rows? = null
    private val processedAt = mutableMapOf<String, Long>()
    private var version = 0L
    private val _state = MutableStateFlow<LoadState>(LoadState.Loading)
    val state: StateFlow<LoadState> = _state.asStateFlow()

    val graph: SteadyGraph? get() = (state.value as? LoadState.Ready)?.graph

    suspend fun load() = mutex.withLock {
        try {
            val r = readAll()
            r.processed.forEach { processedAt[it.id] = it.appliedAt }
            rows = r
            _state.value = LoadState.Ready(GraphMapper.toGraph(r), ++version)
        } catch (e: Exception) {
            _state.value = LoadState.Failed("Steady couldn't open your saved data. Nothing has been deleted. (${e.javaClass.simpleName}: ${e.message})")
        }
    }

    /**
     * Apply [block] to a working copy and persist the difference. If [opId] is given and was
     * already applied, nothing happens — duplicate widget/notification deliveries are no-ops.
     */
    suspend fun <T> mutate(opId: String? = null, block: (SteadyGraph) -> T): T? = mutex.withLock {
        val before = rows ?: readAll().also { rows = it }
        val working = GraphMapper.toGraph(before)
        if (opId != null && opId in working.processedOps) return@withLock null
        beforeChange(working)
        val result = block(working)
        if (opId != null) { working.processedOps.add(opId); processedAt[opId] = System.currentTimeMillis() }
        val after = GraphMapper.toRows(working) { processedAt[it] ?: System.currentTimeMillis() }
        db.withTransaction { write(before, after) }
        rows = after
        _state.value = LoadState.Ready(working, ++version)
        runCatching { afterCommit(working) }
        result
    }

    private suspend fun readAll() = Rows(
        db.profiles().all(), db.plans().all(), db.days().all(), db.workoutLogs().all(), db.foodLogs().all(), db.photos().all(),
        db.presets().all(), db.presetExercises().all(), db.setLogs().all(), db.schedule().all(), db.supplements().all(),
        db.measurements().all(), db.labs().all(), db.savedMeals().all(), db.savedMealItems().all(), db.plannedWorkouts().all(),
        db.sweatTests().all(), db.cycles().all(), db.mealSlots().all(), db.customExercises().all(), db.assignments().all(),
        db.prepSessions().all(), db.batches().all(), db.purchases().all(), db.extras().all(), db.windows().all(), db.processedOps().all(),
    )

    private suspend fun <T> sync(dao: RowDao<T>, old: List<T>, new: List<T>, id: (T) -> String) {
        val oldBy = old.associateBy(id)
        val newIds = new.map(id).toSet()
        val gone = old.filter { id(it) !in newIds }
        val changed = new.filter { oldBy[id(it)] != it }
        if (gone.isNotEmpty()) dao.delete(gone)
        if (changed.isNotEmpty()) dao.upsert(changed)
    }

    /** Parents before children on upsert; FK cascades clean children of deleted parents. */
    private suspend fun write(o: Rows, n: Rows) {
        sync(db.profiles(), o.profiles, n.profiles) { it.id }
        sync(db.plans(), o.plans, n.plans) { it.id }
        sync(db.days(), o.days, n.days) { it.id }
        sync(db.workoutLogs(), o.workouts, n.workouts) { it.id }
        sync(db.foodLogs(), o.foods, n.foods) { it.id }
        sync(db.photos(), o.photos, n.photos) { it.id }
        sync(db.presets(), o.presets, n.presets) { it.id }
        sync(db.presetExercises(), o.presetExercises, n.presetExercises) { it.id }
        sync(db.setLogs(), o.sets, n.sets) { it.id }
        sync(db.schedule(), o.schedule, n.schedule) { it.id }
        sync(db.supplements(), o.supplements, n.supplements) { it.id }
        sync(db.measurements(), o.measurements, n.measurements) { it.id }
        sync(db.labs(), o.labs, n.labs) { it.id }
        sync(db.savedMeals(), o.savedMeals, n.savedMeals) { it.id }
        sync(db.savedMealItems(), o.savedMealItems, n.savedMealItems) { it.id }
        sync(db.plannedWorkouts(), o.planned, n.planned) { it.id }
        sync(db.sweatTests(), o.sweat, n.sweat) { it.id }
        sync(db.cycles(), o.cycles, n.cycles) { it.id }
        sync(db.mealSlots(), o.slots, n.slots) { it.id }
        sync(db.customExercises(), o.customExercises, n.customExercises) { it.id }
        sync(db.assignments(), o.assignments, n.assignments) { it.uid }
        sync(db.prepSessions(), o.sessions, n.sessions) { it.uid }
        sync(db.batches(), o.batches, n.batches) { it.uid }
        sync(db.purchases(), o.purchases, n.purchases) { it.uid }
        sync(db.extras(), o.extras, n.extras) { it.uid }
        sync(db.windows(), o.windows, n.windows) { it.uid }
        sync(db.processedOps(), o.processed, n.processed) { it.id }
    }

    /** Erase everything local (Settings → Erase all). Caller also clears files/prefs/reminders. */
    suspend fun eraseAll() = mutex.withLock {
        db.withTransaction { db.clearAllTables() }
        rows = readAll(); processedAt.clear()
        _state.value = LoadState.Ready(GraphMapper.toGraph(rows!!), ++version)
    }
}
