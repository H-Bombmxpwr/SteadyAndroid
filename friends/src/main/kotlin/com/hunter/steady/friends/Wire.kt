package com.hunter.steady.friends

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// What the server says, and asking it. SteadyServer/docs/format.md.

@Serializable data class PublicKeys(val sign: String, val box: String, val sig: String? = null)
@Serializable data class Device(val id: String, val platform: String, val box: String? = null, val sig: String? = null, val added: String, val seen: String, val `this`: Boolean = false)
@Serializable data class Me(val id: String, val receipts: Boolean = true, val newKeys: String? = null, val devices: List<Device> = emptyList())
@Serializable data class Friend(val id: String, val since: String, val muted: Boolean = false, val invite: String? = null, val proof: String? = null, val hello: String? = null)
@Serializable data class Group(val id: String, val creator: String, val by: String, val muted: Boolean = false, val members: List<String>, val box: String, val wrap: String)
@Serializable data class ReadMark(val person: String, val with: String? = null, val group: String? = null, val at: String)
@Serializable data class Lists(val me: Me? = null, val keys: Map<String, List<PublicKeys>> = emptyMap(), val friends: List<Friend> = emptyList(), val groups: List<Group> = emptyList(),
                               val reads: List<ReadMark> = emptyList(), val blocked: List<String> = emptyList())

@Serializable internal data class ServerItem(val id: String, val kind: String, val owner: String, val name: String? = null, val to: String? = null, val group: String? = null, val category: String? = null, val at: String,
                                             val edited: String? = null, val expires: String? = null, val scheduled: Boolean = false, val removed: Boolean = false, val box: String? = null, val wrap: String? = null)
@Serializable internal data class Page(val seq: Long, val more: Boolean = false, val reset: Boolean = false, val items: List<ServerItem> = emptyList(), val lists: Lists? = null)

@Serializable data class Announcement(val id: Long, val title: String, val body: String, val platform: String? = null, val at: String)
@Serializable data class FeedbackLine(val id: Long, val answer: Boolean, val text: String, val at: String)

/** The server said no. [message] is words for the person. */
class ServerProblem(val status: Int, val code: String, override val message: String) : Exception(message) {
    /** Worth trying again by itself later. */
    val passing get() = status >= 500 || code == "slow_down" || code == "clock"
}

/** Signs each request with this device's key, and sets its clock by the server's when they disagree. */
internal class Wire(val origin: String, base: OkHttpClient, private val now: () -> Instant) {
    private val http = base.newBuilder().callTimeout(60, TimeUnit.SECONDS).build()
    private val lines = base.newBuilder().pingInterval(25, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    @Volatile private var ahead = 0L

    private fun signed(method: String, path: String, body: ByteArray, device: KeyPair?) = Request.Builder().url(origin + path).apply {
        if (device != null) header("Authorization", Seal.authorization(method, path, body, device, now().toEpochMilli() + ahead))
    }

    private suspend fun send(method: String, path: String, body: ByteArray?, type: String, device: KeyPair?): ByteArray {
        var tries = 0
        while (true) {
            val request = signed(method, path, body ?: ByteArray(0), device).method(method, body?.toRequestBody(type.toMediaType()) ?: if (method == "GET" || method == "DELETE") null else ByteArray(0).toRequestBody()).build()
            val (response, bytes) = http.newCall(request).await()
            if (response.isSuccessful) return bytes
            val said = runCatching { json.parseToJsonElement(bytes.decodeToString()).jsonObject }.getOrNull()
            val code = said?.get("error")?.jsonPrimitive?.contentOrNull ?: "server"
            if (code == "clock" && tries++ == 0) {
                val date = response.header("Date")?.let { runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull() }
                if (date != null) { ahead = date.toEpochMilli() - now().toEpochMilli(); continue }
            }
            throw ServerProblem(response.code, code, said?.get("message")?.jsonPrimitive?.contentOrNull ?: "Steady's server isn't answering properly. Try again.")
        }
    }

    suspend fun ask(method: String, path: String, device: KeyPair?, body: JsonObject? = null): String =
        send(method, path, body?.toString()?.toByteArray(), "application/json", device).decodeToString()
    suspend fun putBytes(path: String, bytes: ByteArray, device: KeyPair) { send("PUT", path, bytes, "application/octet-stream", device) }
    suspend fun getBytes(path: String, device: KeyPair) = send("GET", path, null, "", device)

    fun live(device: KeyPair, listener: WebSocketListener): WebSocket = lines.newWebSocket(signed("GET", "/v1/live", ByteArray(0), device).build(), listener)

    /** The body is read off the main thread, before anyone waits on it. */
    private suspend fun Call.await(): Pair<Response, ByteArray> = withContext(Dispatchers.IO) { suspendCancellableCoroutine { go ->
        go.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (go.isActive) go.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val read = runCatching { response.use { it to it.body.bytes() } }
                if (go.isActive) read.fold({ go.resume(it) }, { go.resumeWithException(it) })
            }
        })
    } }
}
