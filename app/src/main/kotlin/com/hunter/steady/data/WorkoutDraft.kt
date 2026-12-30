package com.hunter.steady.data

import android.content.Context
import com.hunter.steady.domain.SetLog
import com.hunter.steady.domain.SetType
import com.hunter.steady.domain.WorkoutCategory
import com.hunter.steady.domain.WorkoutIntensity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.LocalDate

/**
 * The workout on the Log workout screen, written to disk as it changes so it survives Android killing the app
 * (phone in a pocket mid-workout). Cleared when the workout is saved, deleted or discarded. On launch the app
 * reopens Log workout with it.
 */
@Serializable
data class WorkoutDraft(
    val date: String,
    val editId: String? = null,
    val name: String = "",
    val minutes: Int = 45,
    val category: String = WorkoutCategory.STRENGTH.name,
    val intensity: String = WorkoutIntensity.MODERATE.name,
    val start: Int = 0,
    val outdoor: Boolean = false,
    val presetId: String? = null,
    val saveToPreset: Boolean = false,
    /** Epoch millis the workout timer started; null when not timing. */
    val timerStartedAt: Long? = null,
    val sets: List<DraftSet> = emptyList(),
    /** Exercise (lowercase) → its own rest in seconds. */
    val rests: Map<String, Int> = emptyMap(),
) {
    val localDate: LocalDate get() = LocalDate.parse(date)
    val categoryValue get() = WorkoutCategory.entries.firstOrNull { it.name == category } ?: WorkoutCategory.STRENGTH
    val intensityValue get() = WorkoutIntensity.entries.firstOrNull { it.name == intensity } ?: WorkoutIntensity.MODERATE
    fun matches(d: LocalDate, id: String?) = date == d.toString() && editId == id
}

@Serializable
data class DraftSet(val id: String, val exercise: String, val setIndex: Int, val reps: Int, val weightLbs: Double? = null,
                    val createdAt: Long, val type: String = SetType.NORMAL.raw, val superset: String? = null, val done: Boolean = false) {
    fun toSet() = SetLog(id, exercise, setIndex, reps, weightLbs, Instant.ofEpochMilli(createdAt), SetType.from(type), superset)
    companion object {
        fun of(s: SetLog, done: Boolean = false) = DraftSet(s.id, s.exerciseName, s.setIndex, s.reps, s.weightLbs, s.createdAt.toEpochMilli(), s.type.raw, s.superset, done)
    }
}

object WorkoutDrafts {
    private val json = Json { ignoreUnknownKeys = true }
    private fun file(ctx: Context) = File(ctx.filesDir, "workout_draft.json")

    @Synchronized fun load(ctx: Context): WorkoutDraft? = runCatching {
        file(ctx).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(WorkoutDraft.serializer(), it) }
    }.getOrNull()

    @Synchronized fun save(ctx: Context, d: WorkoutDraft) {
        runCatching {
            val tmp = File(ctx.filesDir, "workout_draft.json.tmp")
            tmp.writeText(json.encodeToString(WorkoutDraft.serializer(), d))
            tmp.renameTo(file(ctx))
        }
    }

    @Synchronized fun clear(ctx: Context) { file(ctx).delete() }
}
