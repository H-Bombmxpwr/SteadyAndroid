package com.hunter.steady.platform

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.hunter.steady.friends.FriendsStore
import java.io.File

/**
 * Friends on this phone: opened messages and what friends share, apart from the journal and never in Android's own
 * backup. Keys go in [SecretStore].
 */
class FriendsFiles(context: Context) : FriendsStore {
    private val secrets = SecretStore(context)
    private val photos = File(context.noBackupFilesDir, "friends").apply { mkdirs() }
    private val db by lazy { object : SQLiteOpenHelper(context, "friends.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
        override fun onCreate(db: SQLiteDatabase) { db.execSQL("create table items (id text primary key, json text not null)"); db.execSQL("create table kept (name text primary key, value text not null)") }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
    }.writableDatabase }

    private inline fun together(block: () -> Unit) { db.beginTransaction(); try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() } }
    override fun items(): Collection<String> = buildList<String> { db.rawQuery("select json from items", null).use { while (it.moveToNext()) add(it.getString(0)) } }
    override fun put(items: Map<String, String>) = together { items.forEach { (id, json) -> db.insertWithOnConflict("items", null, ContentValues().apply { put("id", id); put("json", json) }, SQLiteDatabase.CONFLICT_REPLACE) } }
    override fun remove(ids: Collection<String>) = together { ids.forEach { db.delete("items", "id = ?", arrayOf(it)) } }
    /** In parts: Android won't hand back a row over 2 MB, and a long list of records can pass that. */
    override fun value(name: String): String? = buildString {
        val size = db.rawQuery("select length(value) from kept where name = ?", arrayOf(name)).use { if (it.moveToFirst()) it.getInt(0) else return null }
        for (at in 1..size step PART) db.rawQuery("select substr(value, $at, $PART) from kept where name = ?", arrayOf(name)).use { if (it.moveToFirst()) append(it.getString(0)) }
    }
    override fun set(name: String, value: String?) {
        if (value == null) db.delete("kept", "name = ?", arrayOf(name)) else db.insertWithOnConflict("kept", null, ContentValues().apply { put("name", name); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    override fun secret(name: String) = secrets.get(name)
    override fun setSecret(name: String, value: String?) = secrets.put(name, value)
    private fun file(id: String) = File(photos, id.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
    override fun photo(id: String): ByteArray? = file(id).takeIf { it.exists() }?.readBytes()
    override fun keepPhoto(id: String, bytes: ByteArray) { val f = file(id); val part = File(photos, f.name + ".part"); part.writeBytes(bytes); part.renameTo(f) }
    override fun clear() { together { db.delete("items", null, null); db.delete("kept", null, null) }; photos.listFiles()?.forEach { it.delete() } }

    /** Photos nothing has asked for in three months. The server has let go of theirs by then. */
    fun tidy() { val old = System.currentTimeMillis() - 100 * 86_400_000L; photos.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() } }
    private companion object { const val PART = 400_000 }
}
