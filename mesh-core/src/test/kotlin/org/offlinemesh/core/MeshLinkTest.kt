package org.offlinemesh.core

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class MeshLinkTest {
    private var now = 0L

    private fun link(n: Long, profile: Profile, receive: (ByteArray) -> Unit = {}) =
        LabLink(UUID(0, n), 23, FixtureLedger(), { now }, {}, { _, _ -> }).apply {
            if (profile != Profile.FIXTURE) configureMesh(profile, receive)
        }

    private fun drain(sender: LabLink, receiver: LabLink): Boolean {
        while (true) {
            val packet = sender.nextPacket() ?: return true
            if (!receiver.receive(packet)) return false
            sender.packetSent()
        }
    }

    @Test fun meshProfileCarriesFragmentedFramesWithoutFixtureAcknowledgments() {
        var result: ByteArray? = null
        val a = link(1, Profile.SECURE)
        val b = link(2, Profile.SECURE) { result = it }
        assertTrue(drain(a, b) && drain(b, a))
        assertFalse(a.queue(LabFixture(1, FixtureKind.ASCII)))
        assertTrue(a.queueMesh(MeshWire.encode(MeshFrame.Hello(Id(ByteArray(32)), true))))
        assertTrue(drain(a, b))
        val bytes = ByteArray(2304) { it.toByte() }
        assertTrue(a.queueMesh(bytes))
        assertTrue(drain(a, b))
        assertArrayEquals(bytes, result)
        assertNull(b.nextPacket())
    }

    @Test fun incompleteMeshGreetingExpiresAndDataCannotBypassIt() {
        val a = link(1, Profile.SECURE)
        val b = link(2, Profile.SECURE)
        assertTrue(drain(a, b) && drain(b, a))
        assertTrue(a.queueMesh(MeshWire.encode(MeshFrame.Request(Id(ByteArray(16))))))
        assertFalse(drain(a, b))
        now += 12_000
        assertTrue(a.expired())
        assertTrue(b.expired())
    }

    @Test fun incompatibleProfilesRejectHello() {
        for (profile in listOf(Profile.FIXTURE, Profile.MESH_LAB)) {
            assertFalse(drain(link(1, profile), link(2, Profile.SECURE)))
            assertFalse(drain(link(1, Profile.SECURE), link(2, profile)))
        }
    }
}
