package com.hunter.steady.platform

import com.hunter.steady.data.SteadyRepository
import com.hunter.steady.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Brings planned workouts in from every linked calendar: TrainingPeaks and any others. Each private feed is fetched
 * (never logged), checked that it's a calendar, then reconciled in one transaction. A failed or malformed fetch changes
 * nothing for that calendar and doesn't hold up the rest; sessions added by hand are never touched.
 */
object TrainingFeed {
    private const val MOST_BYTES = 10_000_000L

    suspend fun sync(repo: SteadyRepository, tc: TimeContext, db: ExerciseDatabase? = null): Result<TrainingPeaksSync.Result> {
        val plan = repo.graph?.plan ?: return Result.failure(TrainingPeaksSync.SyncError.BadURL)
        val feeds = listOfNotNull(plan.trainingPeaksFeedURL?.takeIf { it.isNotBlank() }?.let { Triple("trainingpeaks", "TrainingPeaks", it) }) + plan.trainingFeeds.map { Triple(it.source, it.name, it.url) }
        if (feeds.isEmpty()) return Result.failure(TrainingPeaksSync.SyncError.BadURL)
        var total = TrainingPeaksSync.Result(0, 0, 0); var failure: Throwable? = null; var worked = 0
        for ((source, name, url) in feeds) runCatching {
            val events = ICSParser.parse(TrainingPeaksSync.decodeCalendar(fetch(name, url)), tc.zone)
            repo.mutate { g ->
                val p = g.plan!!
                TrainingPeaksSync.apply(events, p, tc, source, db).also {
                    if (source == "trainingpeaks") p.trainingPeaksLastSync = tc.now()
                    else p.trainingFeeds = p.trainingFeeds.map { f -> if (f.source == source) f.copy(lastSync = tc.now().toEpochMilli()) else f }
                }
            }!!
        }.onSuccess { total += it; worked++ }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; failure = failure ?: it }
        if (worked > 0) repo.mutate { g -> g.plan?.buildImportedWorkouts(tc.today(), tc.now(), db) }
        return failure?.let { Result.failure(it) } ?: Result.success(total)
    }

    private suspend fun fetch(name: String, raw: String): ByteArray {
        val uri = TrainingPeaksSync.normalize(raw) ?: throw TrainingPeaksSync.SyncError.BadURL
        return withContext(Dispatchers.IO) {
            try {
                Http.client.newCall(Request.Builder().url(uri.toString()).header("Accept", "text/calendar").header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                    if (!r.isSuccessful) throw TrainingPeaksSync.SyncError.Network(name, "the server said ${r.code}.")
                    // Some servers don't say how long it is, so count while reading.
                    val source = r.body.source()
                    if (source.request(MOST_BYTES + 1)) throw TrainingPeaksSync.SyncError.NotCalendar
                    source.readByteArray()
                }
            } catch (e: TrainingPeaksSync.SyncError) { throw e } catch (e: java.io.IOException) { throw TrainingPeaksSync.SyncError.Network(name, "check your connection and try again.") }
        }
    }
}
