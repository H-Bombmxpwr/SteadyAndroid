package com.hunter.steady.friends

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** The same fixed inputs and results the server and the iPhone app are checked with. */
class SealTest {
    private val v = Json.parseToJsonElement(javaClass.getResource("/vectors.json")!!.readText()).jsonObject
    private fun at(vararg path: String): JsonElement = path.fold(v as JsonElement) { e, k -> e.jsonObject.getValue(k) }
    private fun s(vararg path: String) = at(*path).jsonPrimitive.content
    private fun b(vararg path: String) = s(*path).fromB64()
    private fun box(name: String) = KeyPair.box(b("people", name, "boxSecret"))
    private fun signing(name: String) = KeyPair.signing(b("people", name, "signSecret"))

    @Test fun keysAndIDs() = listOf("ana", "ben", "cy").forEach {
        assertEquals(s("people", it, "sign"), signing(it).public.b64); assertEquals(s("people", it, "box"), box(it).public.b64)
        assertEquals(s("people", it, "id"), Seal.idOf(signing(it).public))
    }

    @Test fun itemSealsTheSame() {
        val keys = at("item", "keys").jsonObject; val names = listOf("ana", "ben", "cy").associateBy { s("people", it, "id") }
        val made = Seal.item(s("item", "content").toByteArray(), s("item", "owner"), s("item", "id"), box("ana"), keys.keys.associateWith { b("people", names.getValue(it), "box") },
            b("item", "key"), b("item", "nonce")) { b("item", "wrapNonce") }
        assertEquals(s("item", "box"), made.box); assertEquals(keys.mapValues { it.value.jsonPrimitive.content }, made.keys)
    }

    @Test fun itemOpensOnlyForWhoItsForAndFromWhoItsFrom() {
        val me = s("people", "ben", "id"); val wrap = at("item", "keys").jsonObject.getValue(me).jsonPrimitive.content
        val ana = b("people", "ana", "box")
        fun open(box: String = s("item", "box"), id: String = s("item", "id"), mine: List<KeyPair> = listOf(KeyPair.box(), box("ben")), trusted: List<ByteArray> = listOf(ana), wrapped: String = wrap) =
            String(Seal.open(box, wrapped, s("item", "owner"), id, me, mine, trusted))
        assertEquals(s("item", "content"), open())
        fun fails(why: SealProblem.Why, block: () -> Unit) = assertEquals(why, assertThrows(SealProblem::class.java) { block() }.why)
        fails(SealProblem.Why.KEY) { open(trusted = listOf(b("people", "cy", "box"))) }
        fails(SealProblem.Why.KEY) { open(mine = listOf(box("cy"))) }
        fails(SealProblem.Why.BROKEN) { open(id = newFriendsID()) }
        fails(SealProblem.Why.BROKEN) { open(box = b("item", "box").also { it[20] = (it[20] + 1).toByte() }.b64) }
        fails(SealProblem.Why.NEWER) { open(wrapped = wrap.fromB64().also { it[0] = 2 }.b64) }
    }

    @Test fun photo() {
        assertEquals(s("blob", "box"), Seal.lock(s("blob", "content").toByteArray(), b("blob", "key"), "blob|${s("blob", "id")}".toByteArray(), b("blob", "nonce")).b64)
        assertEquals(s("blob", "content"), String(Seal.openPhoto(b("blob", "box"), s("blob", "id"), b("blob", "key"))))
    }

    @Test fun deviceAndRequest() {
        val device = KeyPair.signing(b("device", "signSecret"))
        assertEquals(s("device", "id"), Seal.idOf(device.public))
        assertEquals(s("device", "sig"), Seal.sign(Seal.deviceText(s("device", "id"), KeyPair.box(b("device", "boxSecret")).public), signing("ana")).b64)
        assertEquals(s("request", "authorization"), Seal.authorization(s("request", "method"), s("request", "path"), s("request", "body").toByteArray(), device, s("request", "time").toLong(), s("request", "nonce")))
    }

    @Test fun invite() {
        val made = InviteLink(b("invite", "code"), b("invite", "secret"), Seal.fingerprint(b("people", "ana", "sign"), b("people", "ana", "box")), InviteLink.parse(s("invite", "link"))!!.name)
        assertEquals(s("invite", "link"), made.url("https://steady.hxr.life")); assertEquals(s("invite", "hash"), made.hash.b64)
        val read = InviteLink.parse("Join me on Steady: ${s("invite", "link")}\nSent from my phone")!!
        assertEquals(made, read); assertArrayEquals(made.fingerprint, read.fingerprint); assertTrue(read.name.startsWith("Zoë"))
        assertEquals(s("invite", "proof"), Seal.proof(read.secret, read.code, s("people", "ben", "id"), b("people", "ben", "sign"), b("people", "ben", "box")).b64)
        assertEquals("""{"name":"Ben"}""", String(Seal.openHello(b("invite", "hello", "box"), read.secret, read.code)))
        for (bad in listOf("", "https://steady.hxr.life/i/short#s=x", "https://steady.hxr.life/i/SAtlg6kUGCn223XtrZNF3g", "https://steady.hxr.life/i/SAtlg6kUGCn223XtrZNF3g#s=%%%&k=1")) assertNull(bad, InviteLink.parse(bad))
    }

    @Test fun newKeys() {
        val sign = KeyPair.signing(b("rotation", "signSecret")); val box = KeyPair.box(b("rotation", "boxSecret")); val ana = s("people", "ana", "id")
        assertEquals(s("rotation", "sig"), Seal.sign(Seal.rotateText(ana, 1, sign.public, box.public), signing("ana")).b64)
        val (s2, b2) = Seal.openKeys(b("rotation", "forDevice"), ana, s("device", "id"), KeyPair.box(b("device", "boxSecret")))
        assertArrayEquals(sign.secret, s2.secret); assertArrayEquals(box.secret, b2.secret)
        val mine = KeyPair.box(); val (s3, _) = Seal.openKeys(Seal.keysFor(sign, box, ana, "d", KeyPair.box(), mine.public), ana, "d", mine)
        assertArrayEquals(sign.secret, s3.secret)
    }
}
