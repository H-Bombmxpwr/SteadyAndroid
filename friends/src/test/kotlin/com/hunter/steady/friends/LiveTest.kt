package com.hunter.steady.friends

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant

class MemoryStore : FriendsStore {
    val items = linkedMapOf<String, String>(); val values = mutableMapOf<String, String>(); val secrets = mutableMapOf<String, String>(); val photos = mutableMapOf<String, ByteArray>()
    override fun items() = items.values.toList()
    override fun put(items: Map<String, String>) { this.items += items }
    override fun remove(ids: Collection<String>) { items -= ids.toSet() }
    override fun value(name: String) = values[name]
    override fun set(name: String, value: String?) { if (value == null) values -= name else values[name] = value }
    override fun secret(name: String) = secrets[name]
    override fun setSecret(name: String, value: String?) { if (value == null) secrets -= name else secrets[name] = value }
    override fun photo(id: String) = photos[id]
    override fun keepPhoto(id: String, bytes: ByteArray) { photos[id] = bytes }
    override fun clear() { items.clear(); values.clear(); photos.clear() }
}

/** Phones talking through a real server: `npm run local:clients` in SteadyServer, then STEADY_TEST_SERVER=http://127.0.0.1:8099. */
class LiveTest {
    private val server = System.getenv("STEADY_TEST_SERVER").orEmpty()
    private val http = OkHttpClient()
    @Before fun needsServer() = assumeTrue("STEADY_TEST_SERVER isn't set", server.isNotEmpty())

    private class Phone(val f: Friends, val store: MemoryStore) { val me get() = f.state.value.me!!; val s get() = f.state.value }
    private suspend fun phone(name: String, store: MemoryStore = MemoryStore()) = Phone(Friends(server, store, http = http), store).also { it.f.turnOn(); it.f.setProfile(name, null); it.f.refresh() }
    private suspend fun befriend(a: Phone, b: Phone) { b.f.accept(InviteLink.parse(a.f.invite(a.f.myName))!!, b.f.myName); a.f.refresh() }
    private suspend fun rejects(code: String, block: suspend () -> Unit) = try { block(); fail("expected $code") } catch (e: ServerProblem) { assertEquals(code, e.code) }
    private fun status(name: String) = StatusRecord(FriendStatus(name, "2026-12-30", listOf(SharedGoal("water", 0.5, false)), 3, mapOf("2026-12-30" to 0.5), Instant.now()))

    @Test fun friendsAndMessages() = runBlocking {
        val ana = phone("Ana"); val ben = phone("Ben"); val cy = phone("Cy")
        ana.f.keepRecord("status", StatusRecord.serializer(), status("Ana")); ana.f.refresh()
        befriend(ana, ben)
        assertEquals("Ben", ana.s.name(ben.me)); assertTrue(ben.me in ana.s.checked); assertTrue(ana.me in ben.s.checked)
        // What Ana already shared is sealed for Ben once he's there.
        ben.f.refresh(); assertEquals(3, ben.s.status(ana.me)?.streak)
        rejects("invite_over") { cy.f.accept(InviteLink.parse(ana.f.invite("Ana"))!!.let { InviteLink(randomBytes(16), it.secret, it.fingerprint, "") }, "Cy") }

        val photo = randomBytes(5000)
        ana.f.send(Chat(ben.me), "Morning ride? 🚴", "Ana", photo = photo, size = 100 to 80); ana.f.refresh()
        assertTrue(ana.s.outbox.isEmpty())
        val got = ben.f.refresh().items.single()
        assertEquals("Morning ride? 🚴", got.body!!.text); assertEquals(1, ben.s.unread(Chat(ana.me)))
        assertArrayEquals(photo, ben.f.photo(got.body!!.photo!!))
        ben.f.markRead(Chat(ana.me)); ben.f.react(got, "🔥"); ben.f.send(Chat(ana.me), "Yes", "Ben", topic = "reply"); ben.f.refresh(); ana.f.refresh()
        assertEquals(0, ben.s.unread(Chat(ana.me)))
        assertEquals(got.at, ana.s.readUpTo(Chat(ben.me), ben.me))
        assertEquals(ben.me to ReactionRecord(got.id, "🔥"), ana.s.records("r-", ReactionRecord.serializer()).single())
        assertEquals(listOf("Morning ride? 🚴", "Yes"), ana.s.messages(Chat(ben.me)).map { it.body!!.text })

        val mine = ana.s.messages(Chat(ben.me)).first()
        ana.f.edit(mine, "Morning run?"); ben.f.react(got, null)
        assertTrue("an edit isn't new", ben.f.refresh().items.isEmpty())
        assertEquals("Morning run?", ben.s.items.getValue(mine.id).body!!.text); assertNotNull(ben.s.items.getValue(mine.id).edited); assertArrayEquals(photo, ben.f.photo(got.body!!.photo!!))
        ana.f.refresh(); assertTrue(ana.s.records("r-", ReactionRecord.serializer()).isEmpty())
        ana.f.unsend(mine.id); ben.f.refresh(); assertEquals(1, ben.s.messages(Chat(ana.me)).size)

        // Kept on the phone: opened again as if the app had been closed.
        val again = Friends(server, ben.store, http = http).also { it.load() }
        assertEquals(ben.s.messages(Chat(ana.me)), again.state.value.messages(Chat(ana.me))); assertEquals("Ana", again.state.value.name(ana.me))

        ben.f.block(ana.me); ana.f.refresh(); assertTrue(ana.s.friends.isEmpty()); assertNull(ben.s.status(ana.me))
        ana.f.send(Chat(ben.me), "Hello?", "Ana"); ana.f.refresh(); assertEquals("You can only write to friends.", ana.s.outbox.single().failed)
    }

    @Test fun groups() = runBlocking {
        val (ana, ben, cy) = listOf(phone("Ana"), phone("Ben"), phone("Cy")); befriend(ana, ben); befriend(ana, cy)
        val g = ana.f.makeGroup("Sunday riders", listOf(ben.me)); ben.f.refresh(); assertEquals("Sunday riders", ben.f.groupName(g))
        ana.f.changeGroup(g, add = listOf(cy.me)); cy.f.refresh(); ben.f.refresh(); cy.f.refresh()
        // Ben and Cy aren't friends, but know each other's names here.
        assertEquals("Ben", cy.s.name(ben.me)); ben.f.refresh(); assertEquals("Cy", ben.s.name(cy.me))
        cy.f.send(Chat(group = g), "Who's in?", "Cy"); cy.f.refresh()
        val m = ben.f.refresh().items.single(); assertEquals("Who's in?", m.body!!.text)
        ben.f.react(m, "👍"); ben.f.refresh(); cy.f.refresh(); assertEquals("👍", cy.s.records("r-", ReactionRecord.serializer()).single().second.emoji)
        // Someone leaves while a message is being written.
        ben.f.leaveGroup(g); cy.f.send(Chat(group = g), "Just us", "Cy"); cy.f.refresh(); assertTrue(cy.s.outbox.isEmpty()); ana.f.refresh()
        assertEquals("Just us", ana.s.messages(Chat(group = g)).last().body!!.text); assertTrue(ben.f.refresh().items.isEmpty())
    }

    @Test fun aLostPhone() = runBlocking {
        val ana = phone("Ana"); val ben = phone("Ben"); befriend(ana, ben)
        val lost = Phone(Friends(server, MemoryStore(), http = http), MemoryStore()); lost.f.restore(ana.f.keysForBackup()!!); lost.f.refresh()
        val code = Friends(server, MemoryStore(), http = http).let { it to it.startPairing() }
        assertFalse(code.first.takeKeys(code.second)); ana.f.giveKeys(code.second.link); assertTrue(code.first.takeKeys(code.second)); code.first.refresh()
        val tablet = Phone(code.first, MemoryStore())
        assertEquals(ana.me, tablet.me); assertEquals(ben.me, tablet.s.friends.single().id)

        ana.f.send(Chat(ben.me), "Before", "Ana"); ana.f.refresh()
        ana.f.removeDevice(lost.s.lists.me!!.devices.single { it.`this` }.id)
        lost.f.refresh(); assertTrue(lost.s.removed); assertTrue(lost.s.items.isEmpty()); rejects("key_replaced") { lost.f.turnOn() }
        tablet.f.refresh(); ben.f.refresh()
        assertEquals(2, ben.s.pins.getValue(ana.me).size)
        ben.f.send(Chat(ana.me), "New phone?", "Ben"); ben.f.refresh()
        assertEquals("New phone?", tablet.f.refresh().items.single().body!!.text); assertEquals("New phone?", ana.f.refresh().items.single().body!!.text)
        tablet.f.send(Chat(ben.me), "Yes, finally", "Ana"); tablet.f.refresh(); assertEquals("Yes, finally", ben.f.refresh().items.single().body!!.text)
        // Older ones still open with the older key.
        ana.f.refresh(); assertEquals(listOf("Before", "New phone?", "Yes, finally"), ana.s.messages(Chat(ben.me)).map { it.body!!.text })
        val invited = phone("Cy"); befriend(ana, invited); assertTrue(ana.me in invited.s.checked); assertTrue(invited.me in ana.s.checked)
    }

    @Test fun laterAndLive() = runBlocking {
        val ana = phone("Ana"); val ben = phone("Ben"); befriend(ana, ben)
        val heard = CompletableDeferred<Fresh>(); val open = launch(Dispatchers.IO) { ben.f.stayConnected { if (it.items.isNotEmpty()) heard.complete(it) } }
        val writing = launch(Dispatchers.IO) { ana.f.stayConnected() }
        withTimeout(10_000) { while (!ben.f.connected.value || !ana.f.connected.value) delay(20) }
        ana.f.typing(Chat(ben.me)); withTimeout(5_000) { while (ben.f.typing.value.keys != setOf("${ana.me}|p:${ana.me}")) delay(20) }
        ana.f.send(Chat(ben.me), "In a moment", "Ana", at = Instant.now().plusSeconds(3))
        withTimeout(5_000) { while (ana.s.messages(Chat(ben.me)).singleOrNull()?.scheduled != true) delay(20) }
        ana.f.edit(ana.s.messages(Chat(ben.me)).single(), "Now", null)
        assertTrue(ben.s.messages(Chat(ana.me)).isEmpty())
        assertEquals("Now", withTimeout(20_000) { heard.await() }.items.single().body!!.text)
        withTimeout(5_000) { while (ana.s.messages(Chat(ben.me)).single().scheduled) delay(20) }
        open.cancelAndJoin(); writing.cancelAndJoin()
        ana.f.turnOff(); ben.f.refresh(); assertTrue(ben.s.friends.isEmpty()); assertFalse(ana.s.on); assertTrue(ana.store.items.isEmpty())
    }

    @Test fun someoneElsesKeysAreRefused() = runBlocking {
        val ana = phone("Ana"); val ben = phone("Ben")
        val link = InviteLink.parse(ana.f.invite("Ana"))!!
        rejects("keys") { ben.f.accept(InviteLink(link.code, link.secret, randomBytes(16), "Ana"), "Ben") }
        ben.f.refresh(); assertTrue(ben.s.friends.isEmpty()); assertNotNull(ben.s.notice)
    }
}
