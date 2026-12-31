package com.hunter.steady.data

import android.content.Context
import com.hunter.steady.data.db.GraphMapper
import com.hunter.steady.data.db.Rows
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.platform.PhotoStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Steady Android backup, format "steady-android" v1 (spec §10.3).
 * - Every Room table as rows (stable ids, ISO days, epoch-millis instants, raw enum strings).
 * - Manifest counts + SHA-256 over the canonical rows JSON; verified before anything is written.
 * - The Friends key goes only into a file with a password.
 * - Excluded always: API keys, PIN, Keystore material, auth tokens, processed-op ledger.
 * - Cycle log excluded unless the user explicitly opts in at export. Photos only when chosen.
 * - Optional password: AES-256-GCM with a PBKDF2-HMAC-SHA256 key (lost password = unreadable, by design).
 */
object AndroidBackup {
    const val FORMAT = "steady-android"; const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable data class Manifest(val counts: Map<String, Int>, val sha256: String, val includesCycle: Boolean, val includesPhotos: Boolean)
    @Serializable data class Archive(val format: String, val version: Int, val exportedAt: Long, val zone: String, val manifest: Manifest, val rows: Rows, val photos: Map<String, String> = emptyMap(),
                                     /** Who this person is to their friends. Only ever in a file with a password. */ val friends: String? = null)
    @Serializable data class Sealed(val format: String, val version: Int, val encrypted: Boolean, val salt: String, val iv: String, val data: String)

    fun export(ctx: Context, g: SteadyGraph, includeCycle: Boolean, includePhotos: Boolean, password: String?, friends: String? = null): ByteArray {
        var rows = GraphMapper.toRows(g) { 0L }
        rows = Rows(rows.profiles, rows.plans, rows.days, rows.workouts, rows.foods, if (includePhotos) rows.photos else emptyList(), rows.presets,
            rows.presetExercises, rows.sets, rows.schedule, rows.supplements, rows.measurements, rows.labs, rows.savedMeals, rows.savedMealItems,
            rows.planned, rows.sweat, if (includeCycle) rows.cycles else emptyList(), rows.slots, rows.customExercises, rows.assignments,
            rows.sessions, rows.batches, rows.purchases, rows.extras, rows.windows, emptyList())
        val rowsJson = json.encodeToString(Rows.serializer(), rows)
        val store = PhotoStore(ctx)
        val photos = if (includePhotos) rows.photos.associate { it.filename to Base64.getEncoder().encodeToString(store.file(it.filename).takeIf { f -> f.exists() }?.readBytes() ?: ByteArray(0)) } else emptyMap()
        val manifest = Manifest(counts(rows), sha(rowsJson), includeCycle, includePhotos)
        val archive = json.encodeToString(Archive.serializer(), Archive(FORMAT, VERSION, System.currentTimeMillis(), java.time.ZoneId.systemDefault().id, manifest, rows, photos, friends.takeUnless { password.isNullOrEmpty() })).toByteArray()
        if (password.isNullOrEmpty()) return archive
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }; val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }
        val b = Base64.getEncoder()
        return json.encodeToString(Sealed.serializer(), Sealed(FORMAT, VERSION, true, b.encodeToString(salt), b.encodeToString(iv), b.encodeToString(c.doFinal(archive)))).toByteArray()
    }

    sealed class Read { data class Ok(val archive: Archive) : Read(); object NeedsPassword : Read(); data class Bad(val why: String) : Read() }

    fun read(bytes: ByteArray, password: String?): Read = runCatching {
        val text = bytes.decodeToString()
        val sealed = runCatching { json.decodeFromString(Sealed.serializer(), text) }.getOrNull()?.takeIf { it.encrypted }
        val plain = if (sealed != null) {
            if (password.isNullOrEmpty()) return Read.NeedsPassword
            val d = Base64.getDecoder()
            runCatching { Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password, d.decode(sealed.salt)), GCMParameterSpec(128, d.decode(sealed.iv))) }
                .doFinal(d.decode(sealed.data)).decodeToString() }.getOrElse { return Read.Bad("Wrong password, or the file is damaged.") }
        } else text
        val a = json.decodeFromString(Archive.serializer(), plain)
        if (a.format != FORMAT) return Read.Bad("Not a Steady for Android backup.")
        if (a.version > VERSION) return Read.Bad("This backup is from a newer Steady (v${a.version}). Update the app first; nothing was changed.")
        // Hashed as written, not as re-encoded: a backup from before a column was added would otherwise never match again.
        val written = json.parseToJsonElement(plain).jsonObject["rows"].toString()
        if (sha(written) != a.manifest.sha256 && sha(json.encodeToString(Rows.serializer(), a.rows)) != a.manifest.sha256) return Read.Bad("The backup's checksum doesn't match — it may be damaged. Nothing was changed.")
        // Reference integrity: children must point at rows in the file.
        val dayIds = a.rows.days.map { it.id }.toSet()
        if (a.rows.foods.any { it.dayId !in dayIds } || a.rows.workouts.any { it.dayId !in dayIds }) return Read.Bad("The backup has entries that point at missing days. Nothing was changed.")
        Read.Ok(a)
    }.getOrElse { Read.Bad("This file couldn't be read as a Steady backup.") }

    fun counts(r: Rows) = mapOf("days" to r.days.size, "foods" to r.foods.size, "workouts" to r.workouts.size, "sets" to r.sets.size, "photos" to r.photos.size,
        "presets" to r.presets.size, "schedule" to r.schedule.size, "supplements" to r.supplements.size, "measurements" to r.measurements.size,
        "labs" to r.labs.size, "savedMeals" to r.savedMeals.size, "plannedWorkouts" to r.planned.size, "sweatTests" to r.sweat.size, "cycles" to r.cycles.size,
        "mealSlots" to r.slots.size, "customExercises" to r.customExercises.size, "assignments" to r.assignments.size, "prepSessions" to r.sessions.size,
        "batches" to r.batches.size, "purchases" to r.purchases.size, "extras" to r.extras.size, "windows" to r.windows.size)

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun key(password: String, salt: ByteArray) = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 210_000, 256)).encoded, "AES")
}
