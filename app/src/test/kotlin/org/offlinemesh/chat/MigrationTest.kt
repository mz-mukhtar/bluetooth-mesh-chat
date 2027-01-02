package org.offlinemesh.chat

import com.google.crypto.tink.Aead
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.TinkProtoKeysetFormat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * `v050.db` was written by the published v0.5.0-alpha classes with synthetic identities and a test
 * master key that protects nothing else.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class MigrationTest {
    private fun resource(name: String) = checkNotNull(javaClass.classLoader!!.getResourceAsStream(name)).readBytes()
    private val facts = resource("v050.txt").decodeToString().trim().lines()
        .associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun bytes(name: String) = facts.getValue(name).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun id(name: String) = Id(bytes(name))

    private fun master(): Aead {
        Suite // registers Tink
        return TinkProtoKeysetFormat.parseKeyset(resource("v050-master.keyset"), InsecureSecretKeyAccess.get())
            .primitive<Aead>()
    }

    private fun install(name: String): String {
        val file = RuntimeEnvironment.getApplication().noBackupFilesDir.resolve(name)
        file.parentFile!!.mkdirs()
        file.writeBytes(resource("v050.db"))
        return name
    }

    private fun open(name: String) = MeshDatabase(RuntimeEnvironment.getApplication(), name)

    @Test fun publishedDatabaseUpgradesWithoutLosingAnything() {
        val name = install("upgrade.db")
        val key = master()
        repeat(2) { pass ->
            open(name).use { db ->
                val vault = unlockVault(db, key, false)
                assertEquals(3, db.readableDatabase.version)
                assertEquals(id("self"), vault.endpoint.identity)
                assertEquals("Old Phone", vault.localName)
                assertEquals("Old Phone", IdentityCard.parse(vault.card()).name)
                assertEquals(2, vault.book.saved.size)
                assertEquals("Synthetic Friend ሰላም", vault.book[id("named")]!!.display)
                assertEquals("Contact 3", vault.book[id("unnamed")]!!.display)
                assertEquals(id("stranger"), vault.endpoint.unsaved.single().contact.id)
                assertEquals(1, vault.endpoint.unsaved.single().count)
                val workspace = Workspace(db, vault, true, { 1_000_100L }, { 100L })
                workspace.tick()
                val view = workspace.view(null)
                assertEquals(listOf("synthetic incoming", "synthetic queued", "synthetic request"),
                    view.messages.map { it.text }.sorted())
                assertEquals(1, view.pending)
                // The replay record still suppresses a second copy.
                val old = Envelope.decode(bytes("received"))!!
                val before = workspace.router.entries.size
                assertTrue(workspace.router.receive(id("named"), MeshFrame.Transfer(old, 1, 0)) is MeshFrame.Commit)
                assertEquals(before, workspace.router.entries.size)
                if (pass == 1) {
                    // The envelope sealed by 0.5.0 is still queued for the same recipient.
                    val send = workspace.router.next(listOf(Neighbor(id("named"), java.util.UUID(0, 1), false)))
                    assertEquals(id("named"), send!!.to)
                }
            }
        }
    }

    @Test fun interruptedContactMigrationKeepsTheOldSlotsForRetry() {
        val name = install("interrupted.db")
        val key = master()
        open(name).use { db ->
            db.writableDatabase.execSQL("CREATE TRIGGER stop BEFORE INSERT ON records " +
                "WHEN (SELECT count(*) FROM records) = 1 BEGIN SELECT RAISE(ABORT, 'test'); END")
            assertTrue(runCatching { unlockVault(db, key, false) }.isFailure)
            assertTrue(db.records("person").isEmpty())
            db.writableDatabase.execSQL("DROP TRIGGER stop")
        }
        open(name).use { db ->
            val vault = unlockVault(db, key, false)
            assertEquals(2, vault.book.saved.size)
            assertEquals("Synthetic Friend ሰላም", vault.book[id("named")]!!.alias)
        }
    }
}
