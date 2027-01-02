package org.offlinemesh.chat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.offlinemesh.core.*

/** One database per profile. The service owns a single writer for its lifetime. */
internal class MeshDatabase(context: Context, name: String) : SQLiteOpenHelper(
    context, context.noBackupFilesDir.resolve(name).absolutePath, null, VERSION,
), Store {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE journal (id TEXT PRIMARY KEY, record BLOB NOT NULL)")
        db.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value BLOB NOT NULL)")
        db.execSQL("CREATE TABLE history (id TEXT PRIMARY KEY, created INTEGER NOT NULL, record BLOB NOT NULL)")
        db.execSQL(RECORDS)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // SQLiteOpenHelper runs the whole upgrade in one transaction.
        require(oldVersion in 1 until VERSION && newVersion == VERSION)
        if (oldVersion == 1) {
            db.execSQL("CREATE TABLE history (id TEXT PRIMARY KEY, created INTEGER NOT NULL, record BLOB NOT NULL)")
        }
        db.execSQL(RECORDS)
    }

    override fun get(name: String): ByteArray? =
        readableDatabase.rawQuery("SELECT value FROM settings WHERE name=?", arrayOf(name)).use {
            if (it.moveToFirst()) it.getBlob(0) else null
        }

    override fun put(name: String, value: ByteArray) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO settings VALUES (?,?)", arrayOf(name, value))
    }

    override fun records(kind: String): List<Pair<String, ByteArray>> =
        readableDatabase.rawQuery("SELECT name, value FROM records WHERE kind=? ORDER BY rowid", arrayOf(kind)).use {
            buildList { while (it.moveToNext()) add(it.getString(0) to it.getBlob(1)) }
        }

    override fun putRecord(kind: String, key: String, value: ByteArray) {
        // An update keeps the row's insertion order, which callers use to evict the oldest.
        writableDatabase.execSQL(
            "INSERT INTO records VALUES (?,?,?) ON CONFLICT(kind, name) DO UPDATE SET value=excluded.value",
            arrayOf(kind, key, value),
        )
    }

    override fun deleteRecord(kind: String, key: String) {
        writableDatabase.delete("records", "kind=? AND name=?", arrayOf(kind, key))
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

    private companion object {
        const val VERSION = 3
        const val RECORDS =
            "CREATE TABLE records (kind TEXT NOT NULL, name TEXT NOT NULL, value BLOB NOT NULL, PRIMARY KEY (kind, name))"
    }
}

internal interface Protection {
    fun protect(name: String, data: ByteArray): ByteArray
    fun recover(name: String, data: ByteArray): ByteArray
}

internal class SqlJournal(private val db: MeshDatabase, private val protection: Protection) : HistoryJournal {
    // Decrypted archive, newest first. Dropped whenever the archive table changes.
    private var cache: List<Entry>? = null

    private fun archive(sql: android.database.sqlite.SQLiteDatabase, entry: Entry) {
        val name = key(entry.id)
        cache = null
        sql.execSQL("INSERT OR REPLACE INTO history VALUES (?,?,?)", arrayOf(
            name, entry.envelope!!.header.created, protection.protect("history:$name", entry.encode()),
        ))
    }

    private fun trim(sql: android.database.sqlite.SQLiteDatabase) = sql.execSQL(
        "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY created DESC LIMIT ${Limits.HISTORY})",
    )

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
            trim(sql)
        }
        cache = null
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
                archive(sql, entry)
            } else if (entry.box != Box.SEEN) {
                if (sql.delete("history", "id=?", arrayOf(name)) > 0) cache = null
            }
        }
        trim(sql)
        admission?.persist()
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }

    override fun history(limit: Int): List<Entry> {
        require(limit in 1..Limits.HISTORY)
        return (cache ?: loadHistory().also { cache = it }).take(limit)
    }

    private fun loadHistory(): List<Entry> {
        val records = mutableListOf<Entry>()
        db.readableDatabase.rawQuery("SELECT id, record FROM history ORDER BY created DESC LIMIT ${Limits.HISTORY}", null).use {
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
        cache = null
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }

    override fun clearHistoryFor(now: Long, changes: List<Entry>, archived: List<Id>) = db.transaction { sql ->
        for (entry in changes) {
            val name = key(entry.id)
            sql.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(name, protection.protect(name, entry.encode())))
        }
        archived.forEach { sql.delete("history", "id=?", arrayOf(key(it))) }
        cache = null
        db.put("clock", protection.protect("clock", now.toString().encodeToByteArray()))
    }
}
