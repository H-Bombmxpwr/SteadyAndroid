package com.hunter.steady.platform

import com.hunter.steady.domain.FoodJSON
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Which Gemini model to ask, and what to do when it says no. Port of 75/Services/GeminiTransport.swift.
 *
 * The free tier's limits are counted per model, and a model that's over capacity says nothing about its siblings. So a
 * model that answers 429 or 503 rests, the next one is asked, and an error comes back only when every one of them is out.
 */
object GeminiTransport {
    /** Fast models first: about a second, and the roomiest free limits. The `-latest` alias goes last so the app still works after every name here is retired. */
    val fast = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.6-flash", "gemini-flash-lite-latest")
    /** "Higher accuracy": full Flash first, the fast ones if it's busy. */
    val accurate = listOf("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-flash-latest")
    /** With Google Search attached. 2.5 Flash-Lite is the one whose free tier includes it. */
    val search = listOf("gemini-2.5-flash-lite", "gemini-3.5-flash-lite")

    /** "key|model" → when to ask it again. In memory only: a restart, or a different key, starts fresh. */
    private val resting = ConcurrentHashMap<String, Long>()
    fun reset() = resting.clear()

    /** How long a refusal is good for, in seconds. Google says whether it was the per-minute or the per-day limit. */
    fun restPeriod(status: Int, body: String, now: Instant = Instant.now()): Double = when (status) {
        404 -> 24 * 3600.0 // retired model
        429 -> if ("PerDay" in body) maxOf(60.0, (nextReset(now).epochSecond - now.epochSecond).toDouble()) else retryDelay(body) ?: 60.0
        else -> 15.0 // over capacity: brief
    }
    fun retryDelay(body: String): Double? = Regex("\"retryDelay\"\\s*:\\s*\"([0-9.]+)s\"").find(body)?.groupValues?.get(1)?.toDoubleOrNull()?.coerceIn(1.0, 3600.0)
    /** Daily limits reset at midnight Pacific. */
    private fun nextReset(now: Instant): Instant { val z = ZoneId.of("America/Los_Angeles"); return now.atZone(z).toLocalDate().plusDays(1).atStartOfDay(z).toInstant() }

    fun failure(status: Int, body: String, grounded: Boolean): AIError {
        val msg = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content }.getOrNull()
        return when {
            status == 429 -> AIError.Quota(grounded)
            status == 401 || status == 403 || status == 400 && (msg ?: "").contains("api key", true) -> AIError.InvalidKey(msg)
            status >= 500 -> AIError.Overloaded
            else -> AIError.Server(status, msg)
        }
    }

    /**
     * Asks the first model that will take it. [attemptMs] bounds one model and [budgetMs] the whole thing, so falling through
     * several never adds up to an endless spinner. One slow extra lap for models that were merely over capacity; a spent
     * quota isn't retried, since waiting a second won't help. [fetch] gets the model's name and returns status and body.
     */
    suspend fun send(models: List<String>, key: String, grounded: Boolean = false, attemptMs: Long = 20_000, budgetMs: Long = 45_000,
                     clock: () -> Long = System::currentTimeMillis, fetch: suspend (String) -> Pair<Int, String>): String {
        val deadline = clock() + budgetMs; var last: AIError? = null
        for (lap in 0..1) {
            var overload = false
            for (model in models) {
                val id = "$key|$model|$grounded"; val now = clock()
                if ((resting[id] ?: 0) > now && !(lap == 1 && last === AIError.Overloaded)) continue
                val left = deadline - now
                if (left < 1000) throw last ?: AIError.TimedOut
                val reply = try { withTimeoutOrNull(minOf(attemptMs, left)) { fetch(model) } }
                    catch (e: CancellationException) { throw e }
                    catch (e: java.io.InterruptedIOException) { null } // a socket timeout
                    catch (e: IOException) { throw AIError.Offline } // no connection is no connection, whichever model is asked
                if (reply == null) { last = AIError.TimedOut; continue }
                val (status, body) = reply
                if (status == 200) return body
                val f = failure(status, body, grounded)
                if (status != 404 && status != 429 && status < 500) throw f // a bad key or a bad request fails everywhere
                resting[id] = clock() + (restPeriod(status, body) * 1000).toLong()
                if (status >= 500) overload = true
                // "Try in a minute" beats "wait for tomorrow" as the thing to report.
                if (last !== AIError.Overloaded) last = f
            }
            if (lap == 1 || !overload) break
            delay(Random.nextLong(800, 1800))
        }
        throw last ?: AIError.Quota(grounded) // everything was already resting: nothing was sent at all
    }
}

/** Answers already paid for. The same words get the same numbers back instantly, without spending a request. */
class EstimateCache(private val file: File) {
    @Serializable data class Entry(val json: String, val sources: List<String> = emptyList(), val saved: Long)
    private var loaded: MutableMap<String, Entry>? = null
    private val serializer = MapSerializer(String.serializer(), Entry.serializer())
    private fun all() = loaded ?: runCatching { FoodJSON.json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyMap()).toMutableMap().also { loaded = it }

    @Synchronized fun get(key: String, now: Long = System.currentTimeMillis()): Entry? = all()[key]?.takeIf { now - it.saved < MAX_AGE }
    @Synchronized fun put(key: String, e: Entry) {
        val m = all(); m[key] = e
        if (m.size > LIMIT) m.entries.sortedBy { it.value.saved }.take(m.size - LIMIT).map { it.key }.forEach(m::remove)
        runCatching { val tmp = File(file.path + ".tmp"); tmp.writeText(FoodJSON.json.encodeToString(serializer, m)); tmp.renameTo(file) }
    }
    @Synchronized fun clear() { loaded = mutableMapOf(); file.delete() }

    companion object {
        const val LIMIT = 300; const val MAX_AGE = 60L * 24 * 3600 * 1000
        /** "Two eggs,  toast!" and "two eggs, toast" are the same meal. Commas and decimals keep their meaning. */
        fun key(kind: String, text: String, accurate: Boolean) = "$kind|${if (accurate) "a" else "f"}|" + text.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").trim(' ', '.', '!', '?', ',')
        @Volatile private var shared: EstimateCache? = null
        fun of(c: android.content.Context) = shared ?: synchronized(this) { shared ?: EstimateCache(File(c.cacheDir, "estimate-cache.json")).also { shared = it } }
    }
}
