package com.hunter.steady.friends

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.*
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// The message format, as SteadyServer/docs/format.md describes it. SealTest checks it against the server's own vectors.

internal val ByteArray.b64: String get() = Base64.getEncoder().encodeToString(this)
internal val ByteArray.b64url: String get() = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
internal fun String.fromB64(): ByteArray = Base64.getDecoder().decode(this)
internal fun String.fromB64url(): ByteArray = Base64.getUrlDecoder().decode(this)
internal fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }

private val random = SecureRandom()
internal fun randomBytes(n: Int) = ByteArray(n).also(random::nextBytes)

/** A new ID for a message, group or photo. */
fun newFriendsID(): String = randomBytes(16).b64url

/** A secret key and the public one it makes. */
class KeyPair private constructor(val secret: ByteArray, val public: ByteArray) {
    companion object {
        fun signing(secret: ByteArray = randomBytes(32)) = KeyPair(secret, Ed25519PrivateKeyParameters(secret, 0).generatePublicKey().encoded)
        fun box(secret: ByteArray = randomBytes(32)) = KeyPair(secret, X25519PrivateKeyParameters(secret, 0).generatePublicKey().encoded)
    }
}

/** Why something can't be opened. [NEWER] is a format from a later Steady; [KEY] may come right once keys arrive. */
class SealProblem(val why: Why) : Exception(why.name) { enum class Why { NEWER, KEY, BROKEN } }

object Seal {
    fun idOf(signKey: ByteArray) = sha256(signKey).copyOf(16).b64url

    fun sign(text: String, key: KeyPair): ByteArray = Ed25519Signer().run {
        init(true, Ed25519PrivateKeyParameters(key.secret, 0)); val b = text.toByteArray(); update(b, 0, b.size); generateSignature()
    }
    fun verified(text: String, signature: ByteArray, signKey: ByteArray): Boolean = runCatching {
        Ed25519Signer().run { init(false, Ed25519PublicKeyParameters(signKey, 0)); val b = text.toByteArray(); update(b, 0, b.size); verifySignature(signature) }
    }.getOrDefault(false)

    /** ChaCha20-Poly1305 as nonce, ciphertext, tag. */
    private fun chacha(encrypt: Boolean, data: ByteArray, from: Int, key: ByteArray, nonce: ByteArray, about: ByteArray): ByteArray = ChaCha20Poly1305().run {
        init(encrypt, AEADParameters(KeyParameter(key), 128, nonce, about))
        val out = ByteArray(getOutputSize(data.size - from)); val n = processBytes(data, from, data.size - from, out, 0)
        doFinal(out, n); out
    }
    internal fun lock(data: ByteArray, key: ByteArray, about: ByteArray, nonce: ByteArray = randomBytes(12)) = nonce + chacha(true, data, 0, key, nonce, about)
    internal fun unlock(box: ByteArray, key: ByteArray, about: ByteArray): ByteArray {
        if (box.size < 28) throw SealProblem(SealProblem.Why.BROKEN)
        return try { chacha(false, box, 12, key, box.copyOf(12), about) } catch (e: Exception) { throw SealProblem(SealProblem.Why.BROKEN) }
    }

    private fun hkdf(secret: ByteArray, info: String) = ByteArray(32).also { out ->
        HKDFBytesGenerator(SHA256Digest()).run { init(HKDFParameters(secret, "steady.friends.v1".toByteArray(), info.toByteArray())); generateBytes(out, 0, 32) }
    }
    private fun between(mine: KeyPair, theirs: ByteArray, about: String): ByteArray {
        val shared = ByteArray(32)
        X25519Agreement().run { init(X25519PrivateKeyParameters(mine.secret, 0)); calculateAgreement(X25519PublicKeyParameters(theirs, 0), shared, 0) }
        return hkdf(shared, about)
    }

    // MARK: Messages, records and groups

    class Sealed(val box: String, val keys: Map<String, String>)

    private fun wrapAbout(owner: String, to: String, item: String) = "key|$owner|$to|$item"

    /** [people] is everyone who may open it, by their box key. Include yourself. */
    fun item(content: ByteArray, owner: String, item: String, mine: KeyPair, people: Map<String, ByteArray>,
             key: ByteArray = randomBytes(32), nonce: ByteArray = randomBytes(12), wrapNonce: () -> ByteArray = { randomBytes(12) }): Sealed {
        val box = lock(content, key, "item|$owner|$item".toByteArray(), nonce)
        return Sealed(box.b64, people.mapValues { (to, theirs) ->
            val about = wrapAbout(owner, to, item)
            (byteArrayOf(1) + mine.public + theirs + lock(key, between(mine, theirs, about), about.toByteArray() + sha256(box), wrapNonce())).b64
        })
    }

    /** [trusted] is every box key the owner has had; [mine] every one of my own. */
    fun open(box: String, wrap: String, owner: String, item: String, me: String, mine: List<KeyPair>, trusted: List<ByteArray>): ByteArray {
        val w = wrap.fromB64(); val b = box.fromB64()
        if (w.isEmpty() || w[0] != 1.toByte()) throw SealProblem(SealProblem.Why.NEWER)
        if (w.size != 125) throw SealProblem(SealProblem.Why.BROKEN)
        val from = w.copyOfRange(1, 33); val to = w.copyOfRange(33, 65)
        if (trusted.none { it.contentEquals(from) }) throw SealProblem(SealProblem.Why.KEY)
        val my = mine.firstOrNull { it.public.contentEquals(to) } ?: throw SealProblem(SealProblem.Why.KEY)
        val about = wrapAbout(owner, me, item)
        val key = unlock(w.copyOfRange(65, 125), between(my, from, about), about.toByteArray() + sha256(b))
        return unlock(b, key, "item|$owner|$item".toByteArray())
    }

    fun photo(data: ByteArray, id: String, key: ByteArray) = lock(data, key, "blob|$id".toByteArray())
    fun openPhoto(box: ByteArray, id: String, key: ByteArray) = unlock(box, key, "blob|$id".toByteArray())

    // MARK: Invites

    fun fingerprint(sign: ByteArray, box: ByteArray) = sha256("steady.keys.v1".toByteArray(), sign, box).copyOf(16)
    fun proof(secret: ByteArray, code: ByteArray, person: String, sign: ByteArray, box: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(secret, "HmacSHA256")); listOf("steady.accept.v1".toByteArray(), code, person.toByteArray(), sign, box).forEach(::update); doFinal()
    }
    fun hello(name: ByteArray, secret: ByteArray, code: ByteArray) = lock(name, hkdf(secret, "hello"), code)
    fun openHello(box: ByteArray, secret: ByteArray, code: ByteArray) = unlock(box, hkdf(secret, "hello"), code)

    // MARK: Keys and devices

    fun deviceText(deviceID: String, deviceBox: ByteArray) = listOf("steady.device.v1", deviceID, deviceBox.b64).joinToString("\n")
    fun rotateText(person: String, n: Int, sign: ByteArray, box: ByteArray) = listOf("steady.rotate.v1", person, n, sign.b64, box.b64).joinToString("\n")
    fun requestText(method: String, path: String, time: Long, nonce: String, body: ByteArray) =
        listOf("steady.request.v1", method, path, time, nonce, sha256(body).joinToString("") { "%02x".format(it) }).joinToString("\n")
    fun authorization(method: String, path: String, body: ByteArray, device: KeyPair, time: Long, nonce: String = newFriendsID()) =
        "Steady ${idOf(device.public)}.$time.$nonce.${sign(requestText(method, path, time, nonce, body), device).b64url}"

    /** Both of a person's secret keys, sealed for one of their own devices. */
    fun keysFor(sign: KeyPair, box: KeyPair, person: String, device: String, from: KeyPair, to: ByteArray): ByteArray {
        val about = "keys|$person|$device"
        return byteArrayOf(1) + from.public + lock(sign.secret + box.secret, between(from, to, about), about.toByteArray())
    }
    fun openKeys(sealed: ByteArray, person: String, device: String, mine: KeyPair): Pair<KeyPair, KeyPair> {
        if (sealed.size < 33 || sealed[0] != 1.toByte()) throw SealProblem(SealProblem.Why.NEWER)
        val about = "keys|$person|$device"
        val raw = unlock(sealed.copyOfRange(33, sealed.size), between(mine, sealed.copyOfRange(1, 33), about), about.toByteArray())
        return KeyPair.signing(raw.copyOf(32)) to KeyPair.box(raw.copyOfRange(32, 64))
    }
}

/** An invite link, as made here and as opened. */
data class InviteLink(val code: ByteArray, val secret: ByteArray, val fingerprint: ByteArray, val name: String) {
    fun url(origin: String) = "$origin/i/${code.b64url}#s=${secret.b64url}&k=${fingerprint.b64url}&n=${encode(name)}"
    val hash get() = sha256(code)
    override fun equals(other: Any?) = other is InviteLink && code.contentEquals(other.code) && secret.contentEquals(other.secret)
    override fun hashCode() = code.contentHashCode()

    companion object {
        /** As JavaScript's `encodeURIComponent`. */
        private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")

        /** Null when it isn't an invite. Takes a whole message that has one in it. */
        fun parse(text: String): InviteLink? = runCatching {
            val m = Regex("/i/([A-Za-z0-9_-]{22})#([^\\s]+)").find(text) ?: return null
            val parts = m.groupValues[2].split("&").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            InviteLink(m.groupValues[1].fromB64url(), parts.getValue("s").fromB64url(), parts.getValue("k").fromB64url(),
                runCatching { java.net.URLDecoder.decode(parts["n"].orEmpty().replace("+", "%2B"), "UTF-8") }.getOrDefault("")).takeIf { it.secret.size == 16 && it.fingerprint.size == 16 }
        }.getOrNull()
    }
}
