package com.hunter.steady.platform

import com.hunter.steady.data.SteadyRepository
import com.hunter.steady.domain.ICSParser
import com.hunter.steady.domain.TimeContext
import com.hunter.steady.domain.TrainingPeaksSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Port of TrainingPeaksSync.sync: GET the private feed (never logged), validate it's a calendar, then reconcile in
 * one transaction. A failed or malformed fetch changes nothing — manual sessions are never touched.
 */
object TrainingFeed {
    suspend fun sync(repo: SteadyRepository, tc: TimeContext): Result<TrainingPeaksSync.Result> = runCatching {
        val raw = repo.graph?.plan?.trainingPeaksFeedURL ?: throw TrainingPeaksSync.SyncError.BadURL
        val uri = TrainingPeaksSync.normalize(raw) ?: throw TrainingPeaksSync.SyncError.BadURL
        val bytes = withContext(Dispatchers.IO) {
            try {
                Http.client.newCall(Request.Builder().url(uri.toString()).header("Accept", "text/calendar").header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                    if (!r.isSuccessful) throw TrainingPeaksSync.SyncError.Network("the server said ${r.code}.")
                    if ((r.body.contentLength()) > 10_000_000) throw TrainingPeaksSync.SyncError.NotCalendar
                    r.body.bytes()
                }
            } catch (e: TrainingPeaksSync.SyncError) { throw e } catch (e: Exception) { throw TrainingPeaksSync.SyncError.Network(e.javaClass.simpleName) }
        }
        val events = ICSParser.parse(TrainingPeaksSync.decodeCalendar(bytes), tc.zone)
        repo.mutate { g -> val p = g.plan!!; TrainingPeaksSync.apply(events, p, tc).also { p.trainingPeaksLastSync = tc.now() } }!!
    }
}
