package org.offlinemesh.chat

import com.google.crypto.tink.Aead
import org.offlinemesh.core.*
import org.robolectric.RuntimeEnvironment
import java.util.UUID

/** Complete phones with real storage and cryptography, joined by simulated links. */
internal class Phones(vararg names: String, relayOff: Set<Int> = emptySet()) {
    var clock = 10_000_000L
    val trace = mutableListOf<Pair<Int, Int>>()
    val transfers = mutableListOf<Pair<Int, MeshFrame.Transfer>>()

    inner class Phone(val name: String, val relay: Boolean) {
        val file = "phone-$name-${UUID.randomUUID()}.db"
        private val master: Aead = masterKey()
        var db = MeshDatabase(RuntimeEnvironment.getApplication(), file)
        var workspace = Workspace(db, unlockVault(db, master, true), relay, { clock }, { clock })
        val id get() = workspace.vault.endpoint.identity

        fun restart() {
            db.close()
            db = MeshDatabase(RuntimeEnvironment.getApplication(), file)
            workspace = Workspace(db, unlockVault(db, master, false), relay, { clock }, { clock })
        }

        fun view() = workspace.view(emptySet())
        fun groups() = view().groups
    }

    val all = names.mapIndexed { index, name ->
        Phone(name, index !in relayOff).also { phone -> phone.workspace.renameSelf(phone.name) }
    }
    operator fun get(index: Int) = all[index]

    /** [saver] scans [other]'s identity card. */
    fun scan(saver: Int, other: Int) {
        val card = IdentityCard.parse(all[other].workspace.vault.card())
        all[saver].workspace.addContact(card, "")
    }

    /** Move traffic over these links, in both directions, until nothing more is due. */
    fun run(vararg edges: Pair<Int, Int>, rounds: Int = 80) {
        val links = edges.toList() + edges.map { it.second to it.first }
        repeat(rounds) {
            clock += 5_000
            all.forEach { it.workspace.tick(); it.workspace.flushGroups() }
            var busy = false
            for ((index, phone) in all.withIndex()) {
                val near = links.filter { it.first == index }.map {
                    Neighbor(all[it.second].id, UUID(index.toLong(), it.second.toLong()), all[it.second].relay)
                }
                val send = phone.workspace.router.next(near) ?: continue
                busy = true
                var from = index
                var to = all.indexOfFirst { it.id == send.to }
                var frame: MeshFrame? = send.frame
                while (frame != null) {
                    if (frame is MeshFrame.Transfer) { trace.add(from to to); transfers.add(to to frame) }
                    val decoded = checkNotNull(MeshWire.decode(MeshWire.encode(frame)))
                    frame = all[to].workspace.router.receive(all[from].id, decoded)
                    val old = from
                    from = to
                    to = old
                }
            }
            if (!busy) return
        }
    }

    fun later(ms: Long) { clock += ms }
}
