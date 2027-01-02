package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LinkModeTest {
    @Test fun secureGreetingNoLongerMatchesVersion05() {
        val hello = LabWire.encode(LabFrame.Hello(UUID(1, 2), 180, Profile.SECURE))
        assertEquals(3, hello[4].toInt())
        assertEquals(Profile.SECURE, (LabWire.decode(hello) as LabFrame.Hello).profile)
        // A 0.5.0 secure greeting carried mode 2.
        assertNull(LabWire.decode(hello.copyOf().also { it[4] = 2 }))
    }

    @Test fun envelopeEncodingIsUnchanged() {
        val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16)), Id(ByteArray(32) { 1 }),
            Id(ByteArray(32) { 2 }), 1000)
        assertEquals(2, header.encode()[1].toInt())
    }
}
