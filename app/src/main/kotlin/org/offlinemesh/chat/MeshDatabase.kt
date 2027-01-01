package org.offlinemesh.chat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.offlinemesh.core.*

/** One database per profile. The service owns a single writer for its lifetime. */
internal class MeshDatabase(context: Context, name: String) : SQLiteOpenHelper(
    context, context.noBackupFilesDir.resolve(name).absolutePath, null, 2,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE journal (id TEXT PRIMARY KEY, record BLOB NOT NULL)")
        db.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value BLOB NOT NULL)")
        db.execSQL("CREATE TABLE history (id TEXT PRIMARY KEY, created INTEGER NOT NULL, record BLOB NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion == 1 && newVersion == 2)
        db.execSQL("CREATE TABLE history (id TEXT PRIMARY KEY, created INTEGER NOT NULL, record BLOB NOT NULL)")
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

internal class SqlJournal(private val db: MeshDatabase, private val protection: Protection) : HistoryJournal {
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
        // Version 1 stored endpoint history only in live journal rows. Migrate it after
        // opening the wrapped keyset so the database never sees unprotected plaintext.
        val hasArchive = db.readableDatabase.rawQuery("SELECT count(*) FROM history", null).use {
            it.moveToFirst() && it.getInt(0) > 0
        }
        if (!hasArchive && records.any { it.history != null }) db.transaction { sql ->
            for (entry in records.filter { it.history != null && it.box != Box.RELAY }) {
                val name = key(entry.id)
                sql.execSQL("INSERT OR IGNORE INTO history VALUES (?,?,?)", arrayOf(
                    name, entry.envelope!!.header.created,
                    protection.protect("history:$name", entry.encode()),
                ))
            }
            sql.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY created DESC LIMIT 256)")
        }
        return (clock ?: 0L) to records
    }

    override fun apply(now: Long, changes: List<Entry>, deletes: List<Id>) =
        applyChanges(now, changes, deletes, null)

    override fun applyWithAdmission(now: Long, changes: List<Entry>, deletes: List<Id>, admission: Admission) =
        applyChanges(now, changes, deletes, admission)

    private fun applyChanges(now: Long, changes: List<Entry>, deletes: List<Id>, admission: Admission?) = db.transaction { sql ->
        deletes.forEach { sql.delete("journal", "id=?", arrayOf(key(it))) }
        for (entry in changes) {
            val name = key(entry.id)
            val bytes = protection.protect(name, entry.encode())
            sql.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(name, bytes))
            if (entry.history != null && entry.box != Box.RELAY) {
                sql.execSQL("INSERT OR REPLACE INTO history VALUES (?,?,?)", arrayOf(
                    name, entry.envelope!!.header.created, protection.protect("history:$name", entry.encode()),
                ))
            } else if (entry.box != Box.SEEN) {
                sql.delete("history", "id=?", arrayOf(name))
            }
        }
        sql.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY created DESC LIMIT 256)")
        admission?.persist()
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }

    override fun history(limit: Int): List<Entry> {
        require(limit in 1..256)
        val records = mutableListOf<Entry>()
        db.readableDatabase.rawQuery("SELECT id, record FROM history ORDER BY created DESC LIMIT $limit", null).use {
            while (it.moveToNext()) {
                val name = it.getString(0)
                val row = Entry.decode(protection.recover("history:$name", it.getBlob(1)))
                check(row.history != null && key(row.id) == name)
                records.add(row)
            }
        }
        return records
    }

    override fun clearHistory(now: Long, changes: List<Entry>) = db.transaction { sql ->
        for (entry in changes) {
            val name = key(entry.id)
            sql.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(name, protection.protect(name, entry.encode())))
        }
        sql.delete("history", null, null)
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }

    override fun clearHistoryFor(now: Long, changes: List<Entry>, archived: List<Id>) = db.transaction { sql ->
        for (entry in changes) {
            val name = key(entry.id)
            sql.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(name, protection.protect(name, entry.encode())))
        }
        archived.forEach { sql.delete("history", "id=?", arrayOf(key(it))) }
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }
}
