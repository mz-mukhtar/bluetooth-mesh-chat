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
