package com.hunter.steady.platform

import android.content.Context
import com.hunter.steady.data.AppSettings
import com.hunter.steady.domain.WeatherContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Snackbar/toast bus for honest, actionable errors from background work. */
class Messages {
    private val _flow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val flow: SharedFlow<String> = _flow
    fun post(message: String) { _flow.tryEmit(message) }
}

object Http {
    /** No logging interceptor: bodies may carry food text, coordinates or private feed URLs (spec §7.1). */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).build()
    const val USER_AGENT = "Steady-Android/1.0 (personal nutrition tracker)"

    /**
     * Cancellable request → (status code, body). A blocking `execute()` ignores coroutine cancellation, so deadlines
     * (`withTimeout`) and leaving a screen never stopped a slow request; this cancels the OkHttp call instead.
     */
    suspend fun await(request: okhttp3.Request): Pair<Int, String> = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (cont.isActive) cont.resumeWith(Result.failure(e)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val r = runCatching { response.use { it.code to it.body.string() } }
                if (cont.isActive) cont.resumeWith(r)
            }
        })
    }
}

/**
 * Port of 75/Services/WeatherService.swift. Manual conditions always win when set (identical domain math);
 * otherwise the last automatic reading if under 30 minutes old. Automatic readings come from Open-Meteo
 * (free tier is for non-commercial use — see OWNER_SETUP.md) using a coarse location only on explicit request.
 */
class WeatherService(private val context: Context) {
    @Volatile private var cached: WeatherContext? = null

    fun current(s: AppSettings, now: Instant = Instant.now()): WeatherContext? {
        val t = s.weatherManualTempF; val h = s.weatherManualHumidity
        if (t != null && h != null) return WeatherContext(t.toDouble(), h.toDouble(), "Entered by you", now)
        return cached?.takeIf { now.epochSecond - it.capturedAt.epochSecond < 30 * 60 }
    }

    suspend fun fetch(lat: Double, lon: Double): Result<WeatherContext> = withContext(Dispatchers.IO) {
        runCatching {
            // Rounded to ~1 km before leaving the device.
            val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                .addQueryParameter("latitude", "%.2f".format(lat)).addQueryParameter("longitude", "%.2f".format(lon))
                .addQueryParameter("current", "temperature_2m,relative_humidity_2m,weather_code")
                .addQueryParameter("temperature_unit", "fahrenheit").build()
            Http.client.newCall(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                if (!r.isSuccessful) error("Weather service returned ${r.code}")
                val cur = Json.parseToJsonElement(r.body.string()).jsonObject["current"]!!.jsonObject
                WeatherContext(cur["temperature_2m"]!!.jsonPrimitive.double, cur["relative_humidity_2m"]!!.jsonPrimitive.double,
                    "Open-Meteo", Instant.now()).also { cached = it }
            }
        }
    }
}
