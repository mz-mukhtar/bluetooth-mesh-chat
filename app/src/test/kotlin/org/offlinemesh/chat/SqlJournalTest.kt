package org.offlinemesh.chat

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class SqlJournalTest {
    @Test fun ignoringUnknownSenderErasesVisibleHistoryButKeepsReplayLedger() {
        val context = RuntimeEnvironment.getApplication()
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val sender = SecureEndpoint(
            KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
        )
        MeshDatabase(context, "test-ignore-history.db").use { db ->
            val vault = Vault(master, true, db::get, db::put)
            sender.pin(1, vault.endpoint.self, null) {}
            val journal = SqlJournal(db, vault.protection)
            val router = Router(vault.endpoint, journal, false)
            router.tick(1000, 0)
            fun frame(number: Int) = MeshFrame.Transfer(sender.seal(Header(Profile.SECURE, Kind.TEXT,
                Id(ByteArray(16) { number.toByte() }), sender.identity, vault.endpoint.identity, 1000L + number),
                "message $number".encodeToByteArray()), 1, 0)
            val old = frame(1)
            assertTrue(router.receive(sender.identity, old) is MeshFrame.Commit)
            assertEquals(1, journal.history(256).size)
            router.clearLocalHistoryFor(sender.identity)
            vault.ignore(sender.identity)
            assertTrue(journal.history(256).isEmpty())
            assertTrue(router.receive(sender.identity, old) is MeshFrame.Commit)
            assertTrue(journal.history(256).isEmpty())
            assertTrue(router.receive(sender.identity, frame(2)) is MeshFrame.Commit)
            assertEquals(1, journal.history(256).size)
            assertEquals(1, vault.endpoint.unsaved.single().count)
        }
    }

    @Test fun unknownSenderCounterRollsBackWithInboxAndReceipt() {
        val context = RuntimeEnvironment.getApplication()
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val sender = SecureEndpoint(
            KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
        )
        MeshDatabase(context, "test-atomic-request.db").use { db ->
            val vault = Vault(master, true, db::get, db::put)
            sender.pin(1, vault.endpoint.self, null) {}
            val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { 91 }),
                sender.identity, vault.endpoint.identity, 1000)
            val frame = MeshFrame.Transfer(sender.seal(header, "hello".encodeToByteArray()), 1, 0)
            val router = Router(vault.endpoint, SqlJournal(db, vault.protection), false)
            router.tick(1000, 0)
            db.writableDatabase.execSQL("CREATE TRIGGER fail_clock BEFORE INSERT ON settings " +
                "WHEN NEW.name = 'clock' BEGIN SELECT RAISE(ABORT, 'test'); END")
            assertThrows(android.database.sqlite.SQLiteException::class.java) {
                router.receive(sender.identity, frame)
            }
            assertTrue(router.entries.isEmpty())
            assertTrue(vault.endpoint.unsaved.isEmpty())
            db.writableDatabase.execSQL("DROP TRIGGER fail_clock")
            val reopened = Vault(master, false, db::get, db::put)
            assertTrue(reopened.endpoint.unsaved.isEmpty())
            assertTrue(SqlJournal(db, reopened.protection).load().second.isEmpty())
            assertTrue(router.receive(sender.identity, frame) is MeshFrame.Commit)
            assertEquals(1, vault.endpoint.unsaved.single().count)
        }
    }

    @Test fun offlineContactEditsRetainIdentityAndPinsWithoutRadioSession() {
        val context = RuntimeEnvironment.getApplication()
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val contact = SecureEndpoint(
            KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
        ).self
        val filename = "test-offline-contacts.db"
        val self = MeshDatabase(context, filename).use { db ->
            val vault = Vault(master, true, db::get, db::put)
            db.transaction { vault.pin(1, contact, null) }
            vault.rename(1, "Nearby friend")
            vault.renameSelf("Local device")
            vault.endpoint.identity
        }
        MeshDatabase(context, filename).use { db ->
            val vault = Vault(master, false, db::get, db::put)
            assertEquals(self, vault.endpoint.identity)
            assertEquals(contact.id, vault.endpoint.contacts[1]?.id)
            assertEquals("Nearby friend", vault.names[1])
            assertEquals("Local device", vault.localName)
            db.transaction { vault.remove(1, contact.id) }
        }
        MeshDatabase(context, filename).use { db ->
            val vault = Vault(master, false, db::get, db::put)
            assertEquals(self, vault.endpoint.identity)
            assertTrue(vault.endpoint.contacts.isEmpty())
        }
    }

    @Test fun migratesVersionOneHistoryAndKeepsItAfterQueueExpiry() {
        val context = RuntimeEnvironment.getApplication()
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val data = mutableMapOf<String, ByteArray>()
        val vault = Vault(master, true, data::get) { name, value -> data[name] = value }
        val sender = SecureEndpoint(
            KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
        )
        sender.pin(1, vault.endpoint.self, null) {}
        val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { 7 }),
            sender.identity, vault.endpoint.identity, 1000)
        val envelope = sender.seal(header, "fixture-0001".encodeToByteArray())
        val entry = Entry(header.id, envelope.digest, Box.IN, 1000 + Limits.LIFE,
            1000 + Limits.LIFE + Limits.SKEW, envelope, sender.identity, 1,
            Id("fixture-0001".encodeToByteArray()))
        val filename = "test-legacy-history.db"
        val path = context.noBackupFilesDir.resolve(filename).absolutePath
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use { raw ->
            raw.execSQL("CREATE TABLE journal (id TEXT PRIMARY KEY, record BLOB NOT NULL)")
            raw.execSQL("CREATE TABLE settings (name TEXT PRIMARY KEY, value BLOB NOT NULL)")
            val id = java.util.Base64.getEncoder().encodeToString(entry.id.bytes())
            raw.execSQL("INSERT INTO journal VALUES (?,?)", arrayOf(id, vault.protection.protect(id, entry.encode())))
            raw.execSQL("INSERT INTO settings VALUES (?,?)", arrayOf("clock",
                vault.protection.protect("clock", "1000".encodeToByteArray())))
            raw.version = 1
        }
        MeshDatabase(context, filename).use { db ->
            val journal = SqlJournal(db, vault.protection)
            val router = Router(vault.endpoint, journal, true)
            assertEquals(1, journal.history(120).size)
            router.tick(1000 + Limits.LIFE, 0)
            assertEquals(Box.SEEN, router.entries.single().box)
            assertEquals("fixture-0001", journal.history(120).single().history!!.bytes().decodeToString())
            val visible = conversationItems(conversationRows(router.entries, journal.history(120)),
                vault.endpoint.identity, 1000 + Limits.LIFE)
            assertEquals(1, visible.size)
            assertEquals("Received", visible.single().state)
        }
        MeshDatabase(context, filename).use { db ->
            val journal = SqlJournal(db, vault.protection)
            val restored = conversationItems(conversationRows(journal.load().second, journal.history(120)),
                vault.endpoint.identity, 1000 + Limits.LIFE)
            assertEquals(1, restored.size)
            assertEquals("Received", restored.single().state)
            val router = Router(vault.endpoint, journal, true)
            router.clearLocalHistory()
            assertTrue(journal.history(120).isEmpty())
            assertNull(journal.load().second.single().history)
        }
    }

    @Test fun protectedRecordsSurviveReopenAndRollbackOnInterruptedReceiptCommit() {
        val context = RuntimeEnvironment.getApplication()
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val name = "test-journal.db"
        fun vault(db: MeshDatabase, create: Boolean) = Vault(master, create, db::get, db::put)
        val sender = SecureEndpoint(
            KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
        )
        val transfer = MeshDatabase(context, name).use { db ->
            val local = vault(db, true)
            local.pin(1, sender.self, null)
            sender.pin(1, local.endpoint.self, null) {}
            val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16)), sender.identity, local.endpoint.identity, 1000)
            val value = sender.seal(header, "fixture-0001".encodeToByteArray())
            val router = Router(local.endpoint, SqlJournal(db, local.protection), false)
            router.tick(1000, 0)
            val frame = MeshFrame.Transfer(value, 1, 0)
            // Fail the second insert inside the real SQLite transaction.
            db.writableDatabase.execSQL(
                "CREATE TRIGGER interrupt BEFORE INSERT ON journal WHEN (SELECT count(*) FROM journal) = 1 " +
                    "BEGIN SELECT RAISE(ABORT, 'test'); END",
            )
            assertThrows(android.database.sqlite.SQLiteException::class.java) { router.receive(sender.identity, frame) }
            assertTrue(router.entries.isEmpty())
            db.writableDatabase.execSQL("DROP TRIGGER interrupt")
            frame
        }
        MeshDatabase(context, name).use { db ->
            val local = vault(db, false)
            val router = Router(local.endpoint, SqlJournal(db, local.protection), false)
            assertTrue(router.entries.isEmpty())
            router.tick(1100, 0)
            assertTrue(router.receive(sender.identity, transfer) is MeshFrame.Commit)
            db.readableDatabase.rawQuery("SELECT record FROM journal", null).use {
                assertEquals(2, it.count)
                while (it.moveToNext()) assertFalse(it.getBlob(0).decodeToString().contains("fixture-0001"))
            }
        }
        MeshDatabase(context, name).use { db ->
            val local = vault(db, false)
            val router = Router(local.endpoint, SqlJournal(db, local.protection), false)
            router.tick(1200, 0)
            assertTrue(router.receive(sender.identity, transfer) is MeshFrame.Commit)
            assertEquals(2, router.entries.size)
            assertEquals("fixture-0001", router.entries.single { it.box == Box.IN }.history!!.bytes().decodeToString())
        }
    }
}
