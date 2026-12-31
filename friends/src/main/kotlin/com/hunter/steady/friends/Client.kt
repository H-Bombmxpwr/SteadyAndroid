package com.hunter.steady.friends

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.time.Instant

/** Where Friends keeps things on this phone. Nothing in it leaves the phone but through [Friends]. */
interface FriendsStore {
    fun items(): Collection<String>
    fun put(items: Map<String, String>)
    fun remove(ids: Collection<String>)
    fun value(name: String): String?
    fun set(name: String, value: String?)
    /** Kept encrypted by the phone. */
    fun secret(name: String): String?
    fun setSecret(name: String, value: String?)
    fun photo(id: String): ByteArray?
    fun keepPhoto(id: String, bytes: ByteArray)
    /** Everything but secrets. */
    fun clear()
}

/** A conversation: with one friend, or a group. */
data class Chat(val person: String? = null, val group: String? = null) { val key get() = person?.let { "p:$it" } ?: "g:$group" }

/** A message or a record, opened. [content] is null while it can't be. */
@Serializable data class Item(val id: String, val kind: String, val owner: String, val name: String? = null, val to: String? = null, val group: String? = null, val category: String? = null,
                              val at: Long, val edited: Long? = null, val expires: Long? = null, val scheduled: Boolean = false,
                              val content: String? = null, val box: String? = null, val wrap: String? = null, val why: String? = null, /** Who a message of mine was sealed for. */ val people: List<String>? = null) {
    val isMessage get() = kind == "message"
    val time: Instant get() = Instant.ofEpochMilli(at)
    @Transient private var parsed: Pair<KSerializer<*>, Any?>? = null
    @Suppress("UNCHECKED_CAST")
    fun <T> read(type: KSerializer<T>): T? {
        parsed?.let { if (it.first === type) return it.second as T? }
        return content?.let { runCatching { json.decodeFromString(type, it) }.getOrNull() }.also { parsed = type to it }
    }
    val body: MessageBody? get() = read(MessageBody.serializer())
}

/** A message on its way. It stays until the server has it. */
@Serializable data class Outgoing(val id: String, val to: String? = null, val group: String? = null, val category: String, val content: String, val photo: PhotoRef? = null, val at: Long? = null, val made: Long,
                                  val uploaded: Boolean = false, /** Why it won't go, in words. */ val failed: String? = null)

/** Something I keep for others: what it says, and what was last sent and for whom. */
@Serializable data class Mine(val content: String, val photo: PhotoRef? = null, val uploaded: Boolean = false, val sent: String? = null, val gone: Boolean = false)

@Serializable internal data class Secrets(val person: String, val sign: String, /** Oldest first. */ val boxes: List<String>, val device: String, val deviceBox: String) {
    @Transient val signing = KeyPair.signing(sign.fromB64())
    @Transient val boxKeys = boxes.map { KeyPair.box(it.fromB64()) }
    @Transient val deviceKey = KeyPair.signing(device.fromB64())
    @Transient val deviceBoxKey = KeyPair.box(deviceBox.fromB64())
    val deviceID get() = Seal.idOf(deviceKey.public)
}

data class Snapshot(
    /** My ID, or null while Friends is off. */
    val me: String? = null, val lists: Lists = Lists(), val items: Map<String, Item> = emptyMap(), val outbox: List<Outgoing> = emptyList(), val mine: Map<String, Mine> = emptyMap(),
    /** Everyone's keys, as checked. */
    val pins: Map<String, List<PublicKeys>> = emptyMap(), val checked: Set<String> = emptySet(), val names: Map<String, String> = emptyMap(),
    /** Turned off from another device. */
    val removed: Boolean = false,
    /** Something the person should know, until they've read it. */
    val notice: String? = null,
) {
    val on get() = me != null && !removed
    val friends get() = lists.friends
    private val byOwner: Map<String, Map<String, Item>> by lazy { items.values.filter { it.name != null }.groupBy { it.owner }.mapValues { (_, l) -> l.associateBy { it.name!! } } }

    fun <T> record(owner: String, name: String, type: KSerializer<T>): T? =
        if (owner == me) mine[name]?.takeIf { !it.gone }?.let { m -> runCatching { json.decodeFromString(type, m.content) }.getOrNull() } else byOwner[owner]?.get(name)?.read(type)
    /** Everyone's records whose name starts with [prefix], mine included, by owner. */
    fun <T : Any> records(prefix: String, type: KSerializer<T>): List<Pair<String, T>> =
        mine.filter { it.key.startsWith(prefix) && !it.value.gone }.mapNotNull { (n, _) -> record(me!!, n, type)?.let { me to it } } +
            byOwner.filter { it.key != me }.flatMap { (o, all) -> all.filter { it.key.startsWith(prefix) }.mapNotNull { (_, i) -> i.read(type)?.let { o to it } } }

    fun status(person: String) = record(person, "status", StatusRecord.serializer())?.status
    fun name(person: String): String = status(person)?.name ?: names[person] ?: "Someone"
    fun group(id: String) = lists.groups.firstOrNull { it.id == id }

    fun messages(chat: Chat): List<Item> = items.values.filter { it.isMessage && it.category != "update" && if (chat.group != null) it.group == chat.group else it.group == null && (it.to == chat.person && it.owner == me || it.owner == chat.person) }
        .sortedWith(compareBy({ it.at }, { it.id }))
    fun readUpTo(chat: Chat, by: String? = me): Long = lists.reads.firstOrNull { it.person == by && if (chat.group != null) it.group == chat.group else it.with == (if (by == me) chat.person else me) }?.let { Instant.parse(it.at).toEpochMilli() } ?: 0
    fun unread(chat: Chat): Int { val mark = readUpTo(chat); return messages(chat).count { it.owner != me && it.at > mark } }
}

/** What came in that this phone hadn't seen. */
class Fresh(val items: List<Item>, val newFriends: List<String>)

/**
 * Friends on this phone: keys, what's been sent and received, and keeping up with the server. Screens read [state] and
 * call the functions here; [refresh] does the network's side of all of it, and can be run at any time.
 */
class Friends(origin: String, private val store: FriendsStore, private val platform: String = "android", http: OkHttpClient = OkHttpClient(), private val now: () -> Instant = Instant::now) {
    val origin = origin.trimEnd('/')
    private val wire = Wire(this.origin, http, now)
    private val syncing = Mutex()
    private val current = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = current
    /** Who's typing, by "person|conversation", and when they last were. */
    val typing = MutableStateFlow<Map<String, Instant>>(emptyMap())
    val connected = MutableStateFlow(false)
    private var secrets: Secrets? = null
    private var seq = 0L
    private val expecting = mutableMapOf<String, String>()
    private var refused = setOf<String>()
    private val readsToSend = mutableMapOf<Chat, Long>()
    private var loaded = false

    // MARK: Keeping

    private fun <T> read(name: String, type: KSerializer<T>): T? = store.value(name)?.let { runCatching { json.decodeFromString(type, it) }.getOrNull() }
    private fun <T> keep(name: String, type: KSerializer<T>, value: T) = store.set(name, json.encodeToString(type, value))
    private val pinType = MapSerializer(String.serializer(), ListSerializer(PublicKeys.serializer()))
    private val nameType = MapSerializer(String.serializer(), String.serializer())

    @Synchronized fun load() {
        if (loaded) return; loaded = true
        secrets = store.secret(SECRETS)?.let { runCatching { json.decodeFromString(Secrets.serializer(), it) }.getOrNull() }
        val s = secrets ?: return
        seq = store.value("seq")?.toLongOrNull() ?: 0
        read("expecting", nameType)?.let(expecting::putAll)
        refused = read("refused", SetSerializer(String.serializer())).orEmpty()
        val items = store.items().mapNotNull { runCatching { json.decodeFromString(Item.serializer(), it) }.getOrNull() }.associateBy { it.id }
        current.value = Snapshot(s.person, read("lists", Lists.serializer()) ?: Lists(), items, read("outbox", ListSerializer(Outgoing.serializer())).orEmpty(), read("mine", MapSerializer(String.serializer(), Mine.serializer())).orEmpty(),
            read("pins", pinType).orEmpty(), read("checked", SetSerializer(String.serializer())).orEmpty(), read("names", nameType).orEmpty(), store.value("removed") == "yes", store.value("notice"))
        // A newer Steady may read what the last one couldn't.
        openAgain(); expire()
    }

    @Synchronized private fun change(block: (Snapshot) -> Snapshot) {
        val before = current.value; val after = block(before); if (after === before) return
        if (after.lists !== before.lists) keep("lists", Lists.serializer(), after.lists)
        if (after.outbox !== before.outbox) keep("outbox", ListSerializer(Outgoing.serializer()), after.outbox)
        if (after.mine !== before.mine) keep("mine", MapSerializer(String.serializer(), Mine.serializer()), after.mine)
        if (after.pins !== before.pins) keep("pins", pinType, after.pins)
        if (after.checked !== before.checked) keep("checked", SetSerializer(String.serializer()), after.checked)
        if (after.names !== before.names) keep("names", nameType, after.names)
        if (after.removed != before.removed) store.set("removed", if (after.removed) "yes" else null)
        if (after.notice != before.notice) store.set("notice", after.notice)
        if (after.items !== before.items) {
            val gone = before.items.keys - after.items.keys; if (gone.isNotEmpty()) store.remove(gone)
            val changed = after.items.filter { (id, i) -> before.items[id] !== i }; if (changed.isNotEmpty()) store.put(changed.mapValues { json.encodeToString(Item.serializer(), it.value) })
        }
        current.value = after
    }
    private fun keepSecrets(s: Secrets?) { secrets = s; store.setSecret(SECRETS, s?.let { json.encodeToString(Secrets.serializer(), it) }) }
    private fun forget() { store.clear(); seq = 0; expecting.clear(); refused = emptySet(); readsToSend.clear() }
    private fun device() = secrets?.deviceKey ?: throw ServerProblem(0, "off", "Turn on Friends first.")

    // MARK: On and off

    /** Makes this phone's keys, or uses the ones it has, and signs up. Safe to repeat. */
    suspend fun turnOn() = syncing.withLock {
        load()
        val s = secrets ?: KeyPair.signing().let { sign -> Secrets(Seal.idOf(sign.public), sign.secret.b64, listOf(KeyPair.box().secret.b64), KeyPair.signing().secret.b64, KeyPair.box().secret.b64) }
        signUp(s)
    }
    private suspend fun signUp(s: Secrets) {
        val said = try {
            wire.ask("POST", "/v1/people", s.deviceKey, buildJsonObject {
                put("sign", s.signing.public.b64); put("box", s.boxKeys.last().public.b64); put("sig", Seal.sign(Seal.deviceText(s.deviceID, s.deviceBoxKey.public), s.signing).b64)
                putJsonObject("device") { put("sign", s.deviceKey.public.b64); put("box", s.deviceBoxKey.public.b64); put("platform", platform) }
            })
        } catch (e: ServerProblem) {
            // Another device of mine turned this one off, so these keys are finished.
            if (e.code == "key_replaced") { forget(); keepSecrets(null); current.value = Snapshot() }
            throw e
        }
        val person = json.parseToJsonElement(said).jsonObject.getValue("person").jsonPrimitive.content
        keepSecrets(s.copy(person = person)); store.set("device", null)
        synchronized(this) { change { it.copy(me = person, removed = false) } }
    }

    /** Friends off on every device of mine, and everything the server had gone. */
    suspend fun turnOff() = syncing.withLock {
        try { wire.ask("DELETE", "/v1/me", device()) } catch (e: ServerProblem) { if (e.code != "unknown_device") throw e }
        hangUp(); forget(); keepSecrets(null); synchronized(this) { current.value = Snapshot() }
    }

    /** This device only. The others, and what's on the server, stay. */
    suspend fun leave() = syncing.withLock { hangUp(); forget(); keepSecrets(null); synchronized(this) { current.value = Snapshot() } }

    /** What a password-protected backup carries, so friends survive a lost phone. */
    fun keysForBackup(): String? = secrets?.let { s -> buildJsonObject { put("person", s.person); put("sign", s.sign); putJsonArray("boxes") { s.boxes.forEach { add(it) } }
        put("pins", json.encodeToJsonElement(pinType, state.value.pins)); put("checked", json.encodeToJsonElement(SetSerializer(String.serializer()), state.value.checked)) }.toString() }
    /** Signs up as another device of the person in the backup. */
    suspend fun restore(backup: String) = syncing.withLock {
        val o = json.parseToJsonElement(backup).jsonObject; load(); hangUp(); forget()
        val s = Secrets(o.getValue("person").jsonPrimitive.content, o.getValue("sign").jsonPrimitive.content, o.getValue("boxes").jsonArray.map { it.jsonPrimitive.content }, KeyPair.signing().secret.b64, KeyPair.box().secret.b64)
        current.value = Snapshot()
        signUp(s)
        change { it.copy(pins = o["pins"]?.let { p -> json.decodeFromJsonElement(pinType, p) }.orEmpty(), checked = o["checked"]?.let { c -> json.decodeFromJsonElement(SetSerializer(String.serializer()), c) }.orEmpty()) }
    }

    // MARK: Another device of mine

    /** What the new phone shows as a code, for the one that already has Friends to scan. */
    class Pairing internal constructor(val link: String, internal val code: ByteArray, internal val secrets: Secrets, internal val box: KeyPair)
    fun startPairing(): Pairing {
        val code = randomBytes(16); val sign = KeyPair.signing(); val box = KeyPair.box(); val deviceBox = KeyPair.box()
        return Pairing("$origin/pair#c=${code.b64url}&d=${Seal.idOf(sign.public)}&b=${box.public.b64url}", code, Secrets("", KeyPair.signing().secret.b64, listOf(deviceBox.secret.b64), sign.secret.b64, deviceBox.secret.b64), box)
    }
    /** On the phone that has Friends: hand its keys to the one whose code this is. */
    suspend fun giveKeys(link: String) {
        val p = Regex("/pair#c=([\\w-]{22})&d=([\\w-]{22})&b=([\\w-]{43})").find(link)?.groupValues ?: throw ServerProblem(0, "bad_link", "That isn't a code for adding a phone.")
        val s = secrets ?: throw ServerProblem(0, "off", "Turn on Friends first.")
        val sealed = s.person.toByteArray() + Seal.keysFor(s.signing, s.boxKeys.last(), s.person, p[2], KeyPair.box(), p[3].fromB64url())
        wire.ask("PUT", "/v1/pairings/${sha256(p[1].fromB64url()).b64url}", s.deviceKey, buildJsonObject { put("sealed", sealed.b64) })
    }
    /** On the new phone: true once the keys have arrived and it's signed up. */
    suspend fun takeKeys(p: Pairing): Boolean = syncing.withLock {
        val sealed = try { json.parseToJsonElement(wire.ask("POST", "/v1/pairings/take", null, buildJsonObject { put("code", p.code.b64) })).jsonObject.getValue("sealed").jsonPrimitive.content.fromB64() }
            catch (e: ServerProblem) { if (e.status == 404) return false; throw e }
        val person = sealed.copyOf(22).decodeToString()
        val (sign, box) = Seal.openKeys(sealed.copyOfRange(22, sealed.size), person, p.secrets.deviceID, p.box)
        load(); hangUp(); forget(); current.value = Snapshot()
        signUp(p.secrets.copy(person = person, sign = sign.secret.b64, boxes = listOf(box.secret.b64)))
        true
    }

    /** Turn off a device of mine, and replace the keys it had. */
    suspend fun removeDevice(id: String) {
        refresh()
        syncing.withLock {
            val s = secrets ?: return; val snap = state.value; val chain = snap.pins[s.person].orEmpty()
            val sign = KeyPair.signing(); val box = KeyPair.box()
            val staying = snap.lists.me?.devices.orEmpty().filter { it.id != id && it.id != s.deviceID }
            val sealed = staying.associate { d ->
                val theirs = d.box?.fromB64(); val sig = d.sig?.fromB64()
                // Only for a device one of my own keys vouched for.
                if (theirs == null || sig == null || chain.none { Seal.verified(Seal.deviceText(d.id, theirs), sig, it.sign.fromB64()) }) throw ServerProblem(0, "device", "One of your other devices couldn't be checked. Remove that one first.")
                d.id to Seal.keysFor(sign, box, s.person, d.id, s.boxKeys.last(), theirs).b64
            }
            wire.ask("POST", "/v1/devices/$id/remove", s.deviceKey, buildJsonObject {
                put("sign", sign.public.b64); put("box", box.public.b64); put("sig", Seal.sign(Seal.rotateText(s.person, chain.size, sign.public, box.public), s.signing).b64)
                putJsonObject("devices") { sealed.forEach { (d, k) -> put(d, k) } }
            })
            keepSecrets(s.copy(sign = sign.secret.b64, boxes = s.boxes + box.secret.b64))
        }
        refresh()
    }

    // MARK: Keeping up

    private val wanted = Channel<Unit>(Channel.CONFLATED)
    private var line: WebSocket? = null
    /** Send and fetch soon, without waiting for it. */
    fun soon() { wanted.trySend(Unit) }

    /** While Steady is open: stay connected, and do whatever [soon] asks. [came] hears what's new. */
    suspend fun stayConnected(came: suspend (Fresh) -> Unit = {}): Nothing = coroutineScope {
        load(); soon()
        launch {
            var wait = 1000L
            while (true) {
                val s = secrets
                if (s == null || !state.value.on) { delay(1000); continue }
                val closed = CompletableDeferred<Unit>(); var opened = false
                val socket = wire.live(s.deviceKey, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { opened = true; connected.value = true; soon() }
                    override fun onMessage(webSocket: WebSocket, text: String) = heard(text)
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); closed.complete(Unit) }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(Unit) }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(Unit) }
                })
                line = socket
                try { closed.await() } finally { socket.close(1000, null); if (line === socket) line = null; connected.value = false }
                // Also how a phone that was turned off hears about it.
                soon()
                wait = if (opened) 1000L else minOf(wait * 2, 60_000L); delay(wait)
            }
        }
        var wait = 5000L
        while (true) {
            wanted.receive()
            try { came(refresh()); wait = 5000L }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (e is IOException || (e as? ServerProblem)?.passing == true) launch { delay(wait); wait = minOf(wait * 2, 300_000L); soon() } }
        }
        @Suppress("UNREACHABLE_CODE") awaitCancellation()
    }
    private fun hangUp() { line?.close(1000, null); line = null }

    private fun heard(text: String) {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (o["t"]?.jsonPrimitive?.contentOrNull) {
            "sync" -> soon()
            "typing" -> { val from = o["from"]?.jsonPrimitive?.contentOrNull ?: return; val chat = o["group"]?.jsonPrimitive?.contentOrNull?.let { Chat(group = it) } ?: Chat(person = from)
                typing.update { all -> all.filterValues { it > now().minusSeconds(10) } + ("$from|${chat.key}" to now()) } }
        }
    }
    private var typedAt = Instant.EPOCH
    /** I'm typing. Call as often as you like. */
    fun typing(chat: Chat) { if (typedAt > now().minusSeconds(3)) return; typedAt = now()
        line?.send(buildJsonObject { put("t", "typing"); if (chat.group != null) put("group", chat.group) else put("to", chat.person) }.toString()) }

    /** Fetch what's new, then send what's waiting. Throws only when the network or the server failed. */
    suspend fun refresh(): Fresh = syncing.withLock {
        load(); if (!state.value.on) return Fresh(emptyList(), emptyList())
        try {
            val fresh = pull(); push(); fresh
        } catch (e: ServerProblem) {
            if (e.code != "unknown_device") throw e
            hangUp(); forget()
            synchronized(this) { current.value = Snapshot(me = secrets?.person, removed = true) }; store.set("removed", "yes")
            Fresh(emptyList(), emptyList())
        }
    }

    private suspend fun pull(): Fresh {
        val before = state.value; val fresh = mutableListOf<Item>()
        while (true) {
            val page = json.decodeFromString(Page.serializer(), wire.ask("GET", "/v1/sync?after=$seq", device()))
            fresh += take(page)
            if (!page.more) break
        }
        expire()
        val after = state.value
        return Fresh(fresh.filter { it.id in after.items }.map { after.items.getValue(it.id) }, if (before.lists.me == null) emptyList() else after.friends.map { it.id } - before.friends.map { it.id }.toSet())
    }

    @Synchronized private fun take(page: Page): List<Item> {
        if (page.reset) change { s -> s.copy(items = emptyMap(), mine = s.mine.mapValues { it.value.copy(sent = null, uploaded = false) }) }
        page.lists?.let(::takeLists)
        val me = secrets!!.person; val fresh = mutableListOf<Item>()
        change { s ->
            val items = s.items.toMutableMap(); val mine = s.mine.toMutableMap(); val names = s.names.toMutableMap()
            for (i in page.items) {
                val myOwn = i.kind == "record" && i.owner == me
                if (i.removed) { items.remove(i.id); if (myOwn && mine[i.name]?.let { it.sent != null && !it.gone } == true) mine.remove(i.name); continue }
                val item = opened(Item(i.id, i.kind, i.owner, i.name, i.to, i.group, i.category, millis(i.at), i.edited?.let(::millis), i.expires?.let(::millis), i.scheduled, null, i.box, i.wrap, null, s.items[i.id]?.people), s.pins)
                if (item.isMessage && i.owner != me && i.id !in s.items) fresh += item
                items[i.id] = item
                // Changed on another device of mine, unless there's a newer change waiting here.
                if (myOwn && item.content != null) { val had = mine[i.name!!]
                    if (had == null || had.sent != null && !had.gone && had.content != item.content) mine[i.name] = Mine(item.content, photoIn(item.content), uploaded = true) }
                nameIn(item)?.let { if (it.isNotBlank()) names[i.owner] = it }
            }
            s.copy(items = items, mine = if (mine == s.mine) s.mine else mine, names = if (names == s.names) s.names else names)
        }
        checkFriends()
        seq = page.seq; store.set("seq", "$seq")
        return fresh
    }
    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()
    private fun photoIn(content: String) = runCatching { json.decodeFromJsonElement(PhotoRef.serializer(), json.parseToJsonElement(content).jsonObject.getValue("photo")) }.getOrNull()
    private fun nameIn(i: Item): String? = when { i.isMessage -> i.body?.name; i.name == "status" -> i.read(StatusRecord.serializer())?.status?.name; i.name?.startsWith("profile-") == true -> i.read(ProfileRecord.serializer())?.name; else -> null }

    private fun opened(i: Item, pins: Map<String, List<PublicKeys>>): Item {
        val s = secrets ?: return i; if (i.box == null || i.wrap == null) return i
        return try { i.copy(content = Seal.open(i.box, i.wrap, i.owner, i.id, s.person, s.boxKeys, pins[i.owner].orEmpty().map { it.box.fromB64() }).decodeToString(), box = null, wrap = null, why = null) }
            catch (e: SealProblem) { i.copy(why = e.why.name) }
    }
    private fun openAgain() = change { s -> val again = s.items.filter { it.value.box != null }.mapValues { opened(it.value, s.pins) }.filter { it.value.content != null }; if (again.isEmpty()) s else s.copy(items = s.items + again) }
    private fun expire() { val t = now().toEpochMilli(); change { s -> val left = s.items.filter { (_, i) -> i.expires == null || i.expires > t }; if (left.size == s.items.size) s else s.copy(items = left) } }

    // MARK: Keys

    private fun takeLists(lists: Lists) {
        val s = secrets!!
        change { snap -> snap.copy(lists = lists, pins = snap.pins + lists.keys.mapNotNull { (who, chain) -> checkedChain(who, chain, snap.pins[who])?.let { who to it } }) }
        val newest = state.value.pins[s.person]?.lastOrNull()
        if (newest != null && newest.box != s.boxKeys.last().public.b64) lists.me?.newKeys?.let { sealed ->
            runCatching { Seal.openKeys(sealed.fromB64(), s.person, s.deviceID, s.deviceBoxKey) }.getOrNull()?.let { (sign, box) ->
                if (sign.public.b64 == newest.sign && box.public.b64 == newest.box) keepSecrets(s.copy(sign = sign.secret.b64, boxes = s.boxes + box.secret.b64))
            }
        }
        openAgain()
    }
    /** Someone's keys as far as they check out. Never goes back on what's been seen before. */
    private fun checkedChain(who: String, chain: List<PublicKeys>, known: List<PublicKeys>?): List<PublicKeys>? {
        val first = chain.firstOrNull() ?: return known
        if (runCatching { Seal.idOf(first.sign.fromB64()) }.getOrNull() != who) return known
        val good = mutableListOf(first)
        for (n in 1 until chain.size) { val k = chain[n]
            val ok = runCatching { Seal.verified(Seal.rotateText(who, n, k.sign.fromB64(), k.box.fromB64()), k.sig!!.fromB64(), good.last().sign.fromB64()) }.getOrDefault(false)
            if (ok) good += k else break }
        return if (known != null && (good.size < known.size || known.indices.any { good[it].sign != known[it].sign || good[it].box != known[it].box })) known else good
    }

    /** New friends came by an invite, which says whose keys to expect. */
    private fun checkFriends() {
        val snap = state.value; val invites = invites()
        for (f in snap.friends.filter { it.id !in snap.checked && it.id !in refused }) {
            val keys = snap.pins[f.id]?.firstOrNull() ?: continue; val sign = keys.sign.fromB64(); val box = keys.box.fromB64()
            val good: Boolean = expecting[f.id]?.let { it == Seal.fingerprint(sign, box).b64 } ?: run {
                val link = invites.firstOrNull { it.hash.b64 == f.invite } ?: return@run null
                val ok = f.proof != null && Seal.proof(link.secret, link.code, f.id, sign, box).contentEquals(f.proof.fromB64())
                if (ok) { f.hello?.let { runCatching { json.parseToJsonElement(Seal.openHello(it.fromB64(), link.secret, link.code).decodeToString()).jsonObject.getValue("name").jsonPrimitive.content }.getOrNull() }
                    ?.let { n -> change { s -> s.copy(names = mapOf(f.id to n) + s.names) } }; dropInvite(link) }
                ok
            } ?: continue
            if (good) { change { it.copy(checked = it.checked + f.id) }; expecting.remove(f.id); keep("expecting", nameType, expecting) }
            else { refused = refused + f.id; keep("refused", SetSerializer(String.serializer()), refused); change { it.copy(notice = "Someone's keys didn't match their invite, so they weren't added. Make a new invite and send it again.") } }
        }
    }

    // MARK: Sending

    private fun boxKey(person: String): ByteArray? = if (person == secrets?.person) secrets!!.boxKeys.last().public else state.value.pins[person]?.lastOrNull()?.box?.fromB64()
    private fun JsonObjectBuilder.sealed(content: String, item: String, people: Collection<String>) {
        val s = secrets!!; val keys = (people + s.person).toSet().associateWith { boxKey(it) ?: throw ServerProblem(409, "members_changed", "Someone's key hasn't arrived yet. Try again.") }
        val made = Seal.item(content.toByteArray(), s.person, item, s.boxKeys.last(), keys)
        put("box", made.box); putJsonObject("keys") { made.keys.forEach { (k, v) -> put(k, v) } }
    }
    private suspend fun upload(ref: PhotoRef) { store.photo(ref.id)?.let { wire.putBytes("/v1/blobs/${ref.id}", Seal.photo(it, ref.id, ref.key.fromB64()), device()) } ?: throw ServerProblem(404, "photo_missing", "The photo isn't on this phone any more.") }

    private suspend fun push() {
        sendOutbox(); tidyMine(); profiles(); sendMine(); regroup()
        for (id in refused.filter { r -> state.value.friends.any { it.id == r } }) wire.ask("DELETE", "/v1/friends/$id", device())
        synchronized(this) { readsToSend.toMap() }.forEach { (chat, at) ->
            wire.ask("PUT", "/v1/read", device(), buildJsonObject { if (chat.group != null) put("group", chat.group) else put("person", chat.person); put("at", Instant.ofEpochMilli(at).toString()) })
            synchronized(this) { if (readsToSend[chat] == at) readsToSend.remove(chat) }
        }
        store.value("device-wanted")?.let { if (it != store.value("device")) { wire.ask("PUT", "/v1/device", device(), json.parseToJsonElement(it).jsonObject); store.set("device", it) } }
    }

    private suspend fun sendOutbox() {
        for (id in state.value.outbox.filter { it.failed == null }.map { it.id }) {
            var again = false
            while (true) {
                val o = state.value.outbox.firstOrNull { it.id == id } ?: break; val people = peopleIn(Chat(o.to, o.group))
                try {
                    if (o.photo != null && !o.uploaded) { upload(o.photo); outgoing(id) { it.copy(uploaded = true) } }
                    val said = wire.ask("POST", "/v1/messages", device(), buildJsonObject {
                        put("id", id); if (o.group != null) put("group", o.group) else put("to", o.to); put("category", o.category)
                        o.at?.let { put("at", Instant.ofEpochMilli(it).toString()) }; o.photo?.let { p -> putJsonArray("blobs") { add(p.id) } }
                        sealed(o.content, id, people)
                    })
                    val at = runCatching { millis(json.parseToJsonElement(said).jsonObject.getValue("at").jsonPrimitive.content) }.getOrDefault(now().toEpochMilli())
                    change { s -> s.copy(outbox = s.outbox.filter { it.id != id }, items = s.items + (id to Item(id, "message", s.me!!, null, o.to, o.group, o.category, at, scheduled = o.at != null && o.at > now().toEpochMilli(), content = o.content, people = people))) }
                    break
                } catch (e: ServerProblem) {
                    if (e.passing || e.status == 401) throw e
                    if (!again && (e.code == "members_changed" || e.code == "photo_missing" && o.photo != null)) { again = true; if (e.code == "photo_missing") outgoing(id) { it.copy(uploaded = false) } else pull(); continue }
                    outgoing(id) { it.copy(failed = e.message) }; break
                }
            }
        }
    }
    private fun outgoing(id: String, block: (Outgoing) -> Outgoing) = change { s -> s.copy(outbox = s.outbox.map { if (it.id == id) block(it) else it }) }
    /** Everyone else in a conversation. */
    fun peopleIn(chat: Chat): List<String> = chat.person?.let { listOf(it) } ?: state.value.group(chat.group!!)?.members.orEmpty().filter { it != state.value.me }

    /** Write to a friend or a group. It's sent as soon as it can be, and kept until then. */
    fun send(chat: Chat, text: String, name: String, kind: String = "cheer", topic: String? = null, photo: ByteArray? = null, size: Pair<Int, Int>? = null, at: Instant? = null): String {
        val ref = photo?.let { newPhoto(it, size) }
        return queue(chat, if (kind == "nudge") "nudge" else "message", json.encodeToString(MessageBody.serializer(), MessageBody(text, kind, topic, name, ref)), ref, at)
    }
    /** Closed every goal, or a streak: a notification for each friend, and not in the conversation. */
    fun tell(news: NewsBody) { val body = json.encodeToString(NewsBody.serializer(), news); state.value.friends.filter { it.id !in refused }.forEach { queue(Chat(it.id), "update", body) } }
    private fun queue(chat: Chat, category: String, content: String, photo: PhotoRef? = null, at: Instant? = null): String {
        val o = Outgoing(newFriendsID(), chat.person, chat.group, category, content, photo, at?.toEpochMilli(), now().toEpochMilli())
        change { it.copy(outbox = it.outbox + o) }; soon(); return o.id
    }
    fun newPhoto(bytes: ByteArray, size: Pair<Int, Int>? = null) = PhotoRef(newFriendsID(), randomBytes(32).b64, size?.first ?: 0, size?.second ?: 0).also { store.keepPhoto(it.id, bytes) }
    fun tryAgain(id: String) { outgoing(id) { it.copy(failed = null) }; soon() }
    fun discard(id: String) = change { s -> s.copy(outbox = s.outbox.filter { it.id != id }) }

    /** Change a message of mine: within 15 minutes, or any time before a scheduled one goes. */
    suspend fun edit(message: Item, text: String, at: Instant? = null) {
        val body = (message.body ?: return).copy(text = text); val content = json.encodeToString(MessageBody.serializer(), body)
        wire.ask("PUT", "/v1/messages/${message.id}", device(), buildJsonObject { sealed(content, message.id, message.people ?: peopleIn(Chat(message.to, message.group))); at?.let { put("at", it.toString()) }; body.photo?.let { p -> putJsonArray("blobs") { add(p.id) } } })
        change { s -> s.copy(items = s.items + (message.id to message.copy(content = content, at = at?.toEpochMilli() ?: message.at, edited = if (message.scheduled) null else now().toEpochMilli()))) }
    }
    /** Take a message back from everyone. */
    suspend fun unsend(id: String) { try { wire.ask("DELETE", "/v1/messages/$id", device()) } catch (e: ServerProblem) { if (e.status != 404) throw e }; change { it.copy(items = it.items - id) } }

    fun markRead(chat: Chat) {
        val s = state.value; val last = s.messages(chat).filter { !it.scheduled }.maxOfOrNull { it.at } ?: return; if (last <= s.readUpTo(chat)) return
        synchronized(this) { readsToSend[chat] = last }
        change { it.copy(lists = it.lists.copy(reads = it.lists.reads.filter { r -> !(r.person == it.me && r.with == chat.person && r.group == chat.group) } + ReadMark(it.me!!, chat.person, chat.group, Instant.ofEpochMilli(last).toString()))) }
        soon()
    }

    // MARK: What I keep for others

    fun <T> keepRecord(name: String, type: KSerializer<T>, value: T, photo: PhotoRef? = null) {
        val content = json.encodeToString(type, value)
        change { s -> val had = s.mine[name]; if (had != null && !had.gone && had.content == content) s else s.copy(mine = s.mine + (name to Mine(content, photo, uploaded = photo != null && photo == had?.photo && had.uploaded, sent = null))) }
        soon()
    }
    fun dropRecord(name: String) { change { s -> s.mine[name]?.let { s.copy(mine = s.mine + (name to it.copy(gone = true, sent = null))) } ?: s }; soon() }
    fun react(message: Item, emoji: String?) { val name = "r-" + sha256(message.id.toByteArray()).copyOf(16).b64url
        if (emoji == null) dropRecord(name) else keepRecord(name, ReactionRecord.serializer(), ReactionRecord(message.id, emoji)) }

    private class Audience(val people: Collection<String>, val group: String? = null)
    /** Who a record of mine is for now. Null leaves it as it was last sent. */
    private fun audience(name: String, content: String): Audience? {
        val s = state.value; val friends = s.friends.map { it.id } - refused
        fun <T> read(t: KSerializer<T>) = runCatching { json.decodeFromString(t, content) }.getOrNull()
        fun among(people: List<String>?) = people?.let { p -> Audience(friends.filter { it in p }) }
        return when {
            name == "own" -> Audience(emptyList())
            name == "coachgrant" -> among(read(CoachGrant.serializer())?.let { listOf(it.grantedTo) })
            name.startsWith("coachplan-") -> among(read(CoachPlan.serializer())?.let { listOf(it.coaching) })
            name.startsWith("challenge-") -> among(read(Challenge.serializer())?.participantIDs)
            name.startsWith("offer-") -> among(read(FriendOffer.serializer())?.to)
            name.startsWith("reply-") -> { val about = read(FriendReply.serializer())?.about ?: return null
                Coaching.offeredBy(about)?.let { return among(listOf(it)) }
                among(s.records("offer-", FriendOffer.serializer()).firstOrNull { it.second.id == about }?.second?.let { it.to + it.fromID } ?: s.records("challenge-", Challenge.serializer()).firstOrNull { it.second.id == about }?.second?.let { it.participantIDs + it.creatorID }) }
            name.startsWith("r-") -> { val m = read(ReactionRecord.serializer())?.on?.let { s.items[it] } ?: return null
                if (m.group != null) s.group(m.group)?.let { g -> Audience(g.members - s.me!!, m.group) } else among(listOf(if (m.owner == s.me) m.to!! else m.owner)) }
            name.startsWith("profile-") -> { val id = name.drop(8); s.group(id)?.let { g -> Audience(g.members - s.me!!, id) } }
            else -> Audience(friends)
        }
    }
    private fun daysLeft(name: String, content: String): Int? {
        fun left(until: Instant) = (java.time.Duration.between(now(), until).toHours() / 24 + 1).toInt().coerceIn(1, 90)
        return when {
            name.startsWith("post-") -> runCatching { left(json.decodeFromString(PostRecord.serializer(), content).post.at.plusSeconds(FeedPost.KEEP_DAYS * 86400)) }.getOrDefault(90)
            name.startsWith("r-") -> runCatching { left(Instant.ofEpochMilli(state.value.items.getValue(json.decodeFromString(ReactionRecord.serializer(), content).on).expires!!)) }.getOrDefault(90)
            else -> null
        }
    }

    private suspend fun sendMine() {
        for (name in state.value.mine.keys.toList()) {
            var again = false
            while (true) {
                val m = state.value.mine[name] ?: break
                try {
                    if (m.gone) { wire.ask("DELETE", "/v1/records/$name", device()); change { s -> if (s.mine[name]?.gone == true) s.copy(mine = s.mine - name) else s }; break }
                    val to = audience(name, m.content) ?: break
                    val mark = sha256((m.content + "|" + to.group + "|" + (to.people + state.value.me!!).sorted().joinToString { "$it:${boxKey(it)?.b64}" }).toByteArray()).b64
                    if (m.sent == mark) break
                    if (m.photo != null && !m.uploaded) { upload(m.photo); mine(name, m) { it.copy(uploaded = true) } }
                    wire.ask("PUT", "/v1/records/$name", device(), buildJsonObject { sealed(m.content, "${state.value.me}/$name", to.people)
                        to.group?.let { put("group", it) }; daysLeft(name, m.content)?.let { put("days", it) }; m.photo?.let { p -> putJsonArray("blobs") { add(p.id) } } })
                    mine(name, m) { it.copy(sent = mark) }; break
                } catch (e: ServerProblem) {
                    if (e.passing || e.status == 401) throw e
                    if (again) break; again = true
                    when (e.code) { "photo_missing" -> { if (store.photo(m.photo!!.id) == null) { runCatching { photo(m.photo) }; if (store.photo(m.photo.id) == null) break }; mine(name, m) { it.copy(uploaded = false) } }; "members_changed" -> pull(); else -> break }
                }
            }
        }
    }
    /** Only while it still says what was sent. */
    private fun mine(name: String, was: Mine, block: (Mine) -> Mine) = change { s -> val m = s.mine[name]; if (m == null || m.gone || m.content != was.content) s else s.copy(mine = s.mine + (name to block(m))) }

    /** Things nobody needs any more. */
    private fun tidyMine() {
        val s = state.value; val t = now(); val month = t.minusSeconds(40 * 86400L); val old = mutableListOf<String>()
        s.records("offer-", FriendOffer.serializer()).filter { it.first == s.me && (it.second.endsAt ?: it.second.createdAt) < month }.mapTo(old) { "offer-${it.second.id}" }
        s.records("challenge-", Challenge.serializer()).filter { it.first == s.me && it.second.repeats == null && (DayKey.date(it.second.end)?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant() ?: t) < month }.mapTo(old) { "challenge-${it.second.id}" }
        val about = (s.records("offer-", FriendOffer.serializer()).map { it.second.id } + s.records("challenge-", Challenge.serializer()).map { it.second.id }).toSet()
        s.records("reply-", FriendReply.serializer()).filter { it.first == s.me && it.second.at < month && it.second.about !in about }.mapTo(old) { "reply-${it.second.about}" }
        for (n in s.mine.keys) if (n.startsWith("post-")) runCatching { json.decodeFromString(PostRecord.serializer(), s.mine.getValue(n).content) }.getOrNull()?.let { if (it.post.at.plusSeconds(FeedPost.KEEP_DAYS * 86400) < t) old += n }
        for (n in s.mine.keys) if (n.startsWith("profile-") && s.group(n.drop(8)) == null) old += n
        // The server drops these by itself, or already has.
        if (old.isNotEmpty()) change { it.copy(mine = it.mine.mapValues { (n, m) -> if (n in old && !m.gone) m.copy(gone = true, sent = null) else m }) }
    }

    // MARK: Me

    /** My name and photo, as friends and people in my groups see them. */
    fun setProfile(name: String, avatar: ByteArray?) {
        store.set("name", name)
        if (avatar != null) { val ref = newPhoto(avatar, 256 to 256); keepRecord("avatar", AvatarRecord.serializer(), AvatarRecord(ref), ref) } else if (state.value.mine["avatar"]?.gone == false) dropRecord("avatar")
        // Each group gets its own copy, made again with the new one.
        change { s -> s.copy(mine = s.mine.filterKeys { !it.startsWith("profile-") }) }; soon()
    }
    /** On a phone that took over from another one: the name is already out there. */
    fun knownAs(name: String) = store.set("name", name)
    val myName get() = store.value("name").orEmpty()
    private fun profiles() {
        val s = state.value; val name = myName.ifEmpty { return }
        for (g in s.lists.groups.filter { s.mine["profile-${it.id}"] == null }) {
            val photo = s.record(s.me!!, "avatar", AvatarRecord.serializer())?.photo?.let { store.photo(it.id) }?.let { newPhoto(it, 256 to 256) }
            keepRecord("profile-${g.id}", ProfileRecord.serializer(), ProfileRecord(name, photo), photo)
        }
    }
    fun avatarOf(person: String): PhotoRef? { val s = state.value; return s.record(person, "avatar", AvatarRecord.serializer())?.photo
        ?: s.lists.groups.firstNotNullOfOrNull { s.record(person, "profile-${it.id}", ProfileRecord.serializer())?.photo } }

    suspend fun photo(ref: PhotoRef): ByteArray? = store.photo(ref.id) ?: runCatching { Seal.openPhoto(wire.getBytes("/v1/blobs/${ref.id}", device()), ref.id, ref.key.fromB64()) }.getOrNull()?.also { store.keepPhoto(ref.id, it) }

    /** Where notifications go, and which. Null [token] when there's no push. */
    fun setDevice(token: String?, messages: Boolean, nudges: Boolean, updates: Boolean) {
        store.set("device-wanted", buildJsonObject { put("token", token); putJsonObject("notify") { put("message", messages); put("nudge", nudges); put("update", updates) } }.toString()); soon()
    }
    suspend fun setReceipts(on: Boolean) { wire.ask("PATCH", "/v1/me", device(), buildJsonObject { put("receipts", on) }); refresh() }

    // MARK: Friends

    private fun invites(): List<InviteLink> = state.value.let { s -> s.me?.let { s.record(it, "own", OwnRecord.serializer()) } }?.invites.orEmpty().filter { it.expires > now() }.mapNotNull { InviteLink.parse(it.link) }
    private fun setInvites(block: (List<OwnRecord.Invite>) -> List<OwnRecord.Invite>) = keepRecord("own", OwnRecord.serializer(),
        OwnRecord(block(state.value.record(state.value.me!!, "own", OwnRecord.serializer())?.invites.orEmpty().filter { it.expires > now() })))
    private fun dropInvite(link: InviteLink) = setInvites { all -> all.filter { InviteLink.parse(it.link) != link } }

    /** A link for one friend, good for a week. */
    suspend fun invite(name: String): String {
        val s = secrets ?: throw ServerProblem(0, "off", "Turn on Friends first."); val first = state.value.pins[s.person]?.firstOrNull()
        // The keys everyone's ID and first check rest on are the ones I started with.
        val sign = first?.sign?.fromB64() ?: s.signing.public; val box = first?.box?.fromB64() ?: s.boxKeys.first().public
        val link = InviteLink(randomBytes(16), randomBytes(16), Seal.fingerprint(sign, box), name)
        val expires = Instant.parse(json.parseToJsonElement(wire.ask("POST", "/v1/invites", s.deviceKey, buildJsonObject { put("hash", link.hash.b64) })).jsonObject.getValue("expires").jsonPrimitive.content)
        setInvites { it + OwnRecord.Invite(link.url(origin), expires) }
        return link.url(origin)
    }
    /** Accept someone's invite. Returns their ID; throws with words for the person. */
    suspend fun accept(link: InviteLink, name: String): String {
        val s = secrets ?: throw ServerProblem(0, "off", "Turn on Friends first.")
        val mine = state.value.pins[s.person]?.firstOrNull()
        val sign = mine?.sign?.fromB64() ?: s.signing.public; val box = mine?.box?.fromB64() ?: s.boxKeys.first().public
        val hello = buildJsonObject { put("name", name) }.toString().toByteArray()
        val person = json.parseToJsonElement(wire.ask("POST", "/v1/invites/accept", s.deviceKey, buildJsonObject {
            put("code", link.code.b64); put("proof", Seal.proof(link.secret, link.code, s.person, sign, box).b64); put("hello", Seal.hello(hello, link.secret, link.code).b64)
        })).jsonObject.getValue("person").jsonPrimitive.content
        synchronized(this) { expecting[person] = link.fingerprint.b64; keep("expecting", nameType, expecting); if (link.name.isNotBlank()) change { it.copy(names = mapOf(person to link.name) + it.names) } }
        refresh()
        if (person in refused) throw ServerProblem(0, "keys", "This invite's keys don't match, so it may have been tampered with. Ask for a new one.")
        return person
    }
    private suspend fun act(method: String, path: String, body: JsonObject? = null) { wire.ask(method, path, device(), body); refresh() }
    suspend fun removeFriend(id: String) = act("DELETE", "/v1/friends/$id")
    suspend fun block(id: String) = act("PUT", "/v1/blocks/$id")
    suspend fun unblock(id: String) = act("DELETE", "/v1/blocks/$id")
    suspend fun mute(chat: Chat, on: Boolean) = act("PATCH", if (chat.group != null) "/v1/groups/${chat.group}" else "/v1/friends/${chat.person}", buildJsonObject { put("muted", on) })
    suspend fun report(person: String, reason: String, content: String) { wire.ask("POST", "/v1/reports", device(), buildJsonObject { put("about", person); put("reason", reason); put("content", content.take(10_000)) }) }

    // MARK: Groups

    fun groupName(id: String): String? { val g = state.value.group(id) ?: return null; val s = secrets ?: return null
        return runCatching { json.decodeFromString(GroupRecord.serializer(), Seal.open(g.box, g.wrap, g.by, "group/$id", s.person, s.boxKeys, state.value.pins[g.by].orEmpty().map { it.box.fromB64() }).decodeToString()).name }.getOrNull() }
    private suspend fun putGroup(method: String, path: String, id: String, name: String, people: Collection<String>) = wire.ask(method, path, device(), buildJsonObject {
        if (method == "POST") put("id", id); sealed(json.encodeToString(GroupRecord.serializer(), GroupRecord(name)), "group/$id", people) })
    suspend fun makeGroup(name: String, people: Collection<String>): String { val id = newFriendsID(); putGroup("POST", "/v1/groups", id, name, people); refresh(); return id }
    /** A new name, or more people. */
    suspend fun changeGroup(id: String, name: String? = null, add: Collection<String> = emptyList()) {
        refresh(); val g = state.value.group(id) ?: throw ServerProblem(404, "not_found", "You're not in that group.")
        putGroup("PUT", "/v1/groups/$id", id, name ?: groupName(id) ?: "Group", g.members + add); refresh()
    }
    suspend fun leaveGroup(id: String, person: String? = null) = act("DELETE", "/v1/groups/$id/members/${person ?: state.value.me}")
    /** After my keys change, my copy of a group's name is for the old one. */
    private suspend fun regroup() { val s = secrets ?: return; if (s.boxKeys.size < 2) return
        for (g in state.value.lists.groups) if (!g.wrap.fromB64().copyOfRange(33, 65).contentEquals(s.boxKeys.last().public)) groupName(g.id)?.let { n ->
            try { putGroup("PUT", "/v1/groups/${g.id}", g.id, n, g.members) } catch (e: ServerProblem) { if (e.passing) throw e } } }

    // MARK: From Hunter

    suspend fun announcements(): List<Announcement> = json.decodeFromJsonElement(ListSerializer(Announcement.serializer()), json.parseToJsonElement(wire.ask("GET", "/v1/announcements", device())).jsonObject.getValue("announcements"))
        .filter { it.platform == null || it.platform == "android" }
    suspend fun feedback(): List<FeedbackLine> = json.decodeFromJsonElement(ListSerializer(FeedbackLine.serializer()), json.parseToJsonElement(wire.ask("GET", "/v1/feedback", device())).jsonObject.getValue("feedback"))
    suspend fun giveFeedback(text: String, app: String) { wire.ask("POST", "/v1/feedback", device(), buildJsonObject { put("text", text); put("app", app) }) }
    fun noticeRead() = change { it.copy(notice = null) }

    /** What a notification carries, opened without the network. Null when it can't be. */
    fun peek(item: String, from: String, box: String, wrap: String): Item? { load(); val s = secrets ?: return null
        return runCatching { Item(item, "message", from, at = now().toEpochMilli(), content = Seal.open(box, wrap, from, item, s.person, s.boxKeys, state.value.pins[from].orEmpty().map { it.box.fromB64() }).decodeToString()) }.getOrNull() }

    private companion object { const val SECRETS = "friends.keys" }
}
