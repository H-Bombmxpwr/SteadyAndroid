package com.hunter.steady.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.hunter.steady.data.AndroidBackup
import com.hunter.steady.domain.SteadyGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * A backup a day to a folder the person picked. Port of the automatic part of 75/Services/Backups.swift. These are always
 * locked with a password: they're made unasked, and the folder may belong to someone's cloud. The cycle log and progress
 * photos stay out, as they do from any backup made here unless asked for.
 */
class AutoBackup(private val context: Context) {
    private val prefs = context.getSharedPreferences("steady_backup", Context.MODE_PRIVATE); private val secrets = SecretStore(context)
    data class State(val folder: String?, val last: Long, val problem: String?)
    fun state() = State(prefs.getString("name", null), prefs.getLong("last", 0), prefs.getString("problem", null))
    private val folder get() = prefs.getString("folder", null)?.let(Uri::parse)

    /** False when this phone couldn't keep the password, in which case nothing is turned on. */
    fun choose(tree: Uri, password: String): Boolean {
        if (password.isBlank() || runCatching { secrets.put(PASSWORD, password) }.isFailure || secrets.get(PASSWORD) != password) return false
        context.contentResolver.takePersistableUriPermission(tree, FLAGS)
        folder?.takeIf { it != tree }?.let(::release)
        prefs.edit().putString("folder", tree.toString()).putString("name", name(tree)).remove("problem").remove("last").apply(); return true
    }
    fun stop() { folder?.let(::release); secrets.put(PASSWORD, null); prefs.edit().clear().apply() }
    private fun release(u: Uri) { runCatching { context.contentResolver.releasePersistableUriPermission(u, FLAGS) } }
    private fun name(tree: Uri) = runCatching { context.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "the folder you chose"

    /** Called as the app opens. Does nothing unless it's been a day. */
    suspend fun runIfDue(g: SteadyGraph, today: LocalDate) { if (folder != null && System.currentTimeMillis() - prefs.getLong("last", 0) > 20 * 3600_000L) run(g, today) }

    suspend fun run(g: SteadyGraph, today: LocalDate) {
        if (!running.tryLock()) return
        try { withContext(Dispatchers.IO) {
            val tree = folder ?: return@withContext
            val problem = try { val pw = secrets.get(PASSWORD)
                if (pw == null) "The backup password isn't on this phone. Choose the folder again to carry on." // never an unlocked one in its place
                else { deliver(tree, "Steady $today.json", AndroidBackup.export(context, g, false, false, pw, (context.applicationContext as com.hunter.steady.SteadyApp).container.social.forBackup())); null }
            } catch (e: CancellationException) { throw e } catch (e: SecurityException) { "Steady can't open the backup folder any more. Choose it again." } catch (e: Exception) { "The last backup didn't finish. ${e.message ?: ""}".trim() }
            prefs.edit().apply { if (problem == null) { putLong("last", System.currentTimeMillis()); remove("problem") } else putString("problem", problem) }.apply()
        } } finally { running.unlock() }
    }

    /** Written under another name first, so one cut off halfway never replaces a good one. Then the oldest of ours beyond a handful go. */
    private fun deliver(tree: Uri, name: String, bytes: ByteArray) {
        val r = context.contentResolver; val dir = DocumentsContract.getTreeDocumentId(tree)
        fun list(): List<Pair<String, String>> = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> buildList<Pair<String, String>> { while (c.moveToNext()) add(c.getString(0) to (c.getString(1) ?: "")) } } ?: error("The folder didn't open.")
        fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val before = list(); before.filter { it.second == PARTIAL }.forEach { runCatching { DocumentsContract.deleteDocument(r, uri(it.first)) } }
        val made = DocumentsContract.createDocument(r, uri(dir), "application/json", PARTIAL) ?: error("The folder wouldn't take a new file.")
        try { (r.openOutputStream(made, "wt") ?: error("The file wouldn't open.")).use { it.write(bytes) } } catch (e: Exception) { runCatching { DocumentsContract.deleteDocument(r, made) }; throw e }
        before.filter { it.second == name }.forEach { DocumentsContract.deleteDocument(r, uri(it.first)) }
        DocumentsContract.renameDocument(r, made, name)
        // Only files named exactly the way this names them.
        old(list().map { it.second }).toSet().let { gone -> list().filter { it.second in gone }.forEach { runCatching { DocumentsContract.deleteDocument(r, uri(it.first)) } } }
    }

    companion object {
        private const val PASSWORD = "backup.password"; private const val PARTIAL = "Steady backup in progress.json"; private const val KEEP = 5
        private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val running = Mutex()
        internal fun old(names: List<String>) = names.filter { Regex("Steady \\d{4}-\\d{2}-\\d{2}\\.json").matches(it) }.sortedDescending().drop(KEEP)
    }
}
