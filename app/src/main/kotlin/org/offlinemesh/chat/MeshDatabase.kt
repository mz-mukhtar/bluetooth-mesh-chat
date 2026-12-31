package org.offlinemesh.chat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.offlinemesh.core.*

/** One database per profile. The service owns a single writer for its lifetime. */
internal class MeshDatabase(context: Context, name: String) : SQLiteOpenHelper(
    context, context.noBackupFilesDir.resolve(name).absolutePath, null, 1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE journal (id TEXT PRIMARY KEY, record BLOB NOT NULL)")
        db.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value BLOB NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Migration required")
    }

    fun get(name: String): ByteArray? =
        readableDatabase.rawQuery("SELECT value FROM settings WHERE name=?", arrayOf(name)).use {
            if (it.moveToFirst()) it.getBlob(0) else null
        }

    fun put(name: String, value: ByteArray) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO settings VALUES (?,?)", arrayOf(name, value))
    }

    fun transaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

internal interface Protection {
    fun protect(name: String, data: ByteArray): ByteArray
    fun recover(name: String, data: ByteArray): ByteArray
}

internal class SqlJournal(private val db: MeshDatabase, private val protection: Protection) : Journal {
    private fun key(id: Id) = java.util.Base64.getEncoder().encodeToString(id.bytes())

    override fun load(): Pair<Long, List<Entry>> {
        val records = mutableListOf<Entry>()
        db.readableDatabase.rawQuery("SELECT id, record FROM journal ORDER BY rowid", null).use {
            while (it.moveToNext()) {
                check(records.size < Limits.SEEN)
                val name = it.getString(0)
                val row = Entry.decode(protection.recover(name, it.getBlob(1)))
                check(key(row.id) == name)
                records.add(row)
            }
        }
        val clock = db.get("clock")?.let { protection.recover("clock", it).decodeToString().toLong() }
        check(clock != null || records.isEmpty())
        return (clock ?: 0L) to records
    }

    override fun apply(now: Long, changes: List<Entry>, deletes: List<Id>) = db.transaction { sql ->
        deletes.forEach { sql.delete("journal", "id=?", arrayOf(key(it))) }
        for (entry in changes) {
            val name = key(entry.id)
            val bytes = protection.protect(name, entry.encode())
            sql.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(name, bytes))
        }
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }
}
