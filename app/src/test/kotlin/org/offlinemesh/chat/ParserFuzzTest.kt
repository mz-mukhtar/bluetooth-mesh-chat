package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import kotlin.random.Random

/** 10,000 seeded cases per parser. Nothing altered may be accepted as signed, and nothing may throw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class ParserFuzzTest {
    private val cases = 10_000

    private fun mutate(base: ByteArray, random: Random): ByteArray = when (random.nextInt(5)) {
        0 -> random.nextBytes(random.nextInt(base.size + 40))
        1 -> base.copyOf(random.nextInt(base.size))
        2 -> base + random.nextBytes(1 + random.nextInt(8))
        3 -> base.clone().also {
            val at = random.nextInt(it.size)
            it[at] = (it[at] + 1 + random.nextInt(255)).toByte()
        }
        else -> base.clone().also {
            val at = random.nextInt(it.size)
            for (i in at until minOf(it.size, at + 2 + random.nextInt(6))) it[i] = -1
        }.let { if (it.contentEquals(base)) it + 0 else it }
    }

    @Test fun identityCards() {
        val vault = phone("ሰላም مريم")
        val card = vault.card()
        val body = Base64.getUrlDecoder().decode(card.substring(4))
        val random = Random(1)
        repeat(cases) {
            val changed = if (it % 2 == 0) {
                "OM2." + Base64.getUrlEncoder().withoutPadding().encodeToString(mutate(body, random))
            } else {
                // Edits to the text itself, including characters outside the alphabet.
                val at = random.nextInt(card.length)
                card.substring(0, at) + random.nextInt(32, 0x3000).toChar() + card.substring(at + 1)
            }
            if (changed != card) assertTrue(changed, runCatching { IdentityCard.parse(changed) }.isFailure)
        }
    }

    @Test fun oldIdentityCodes() {
        val code = phone().endpoint.self.qr
        val random = Random(2)
        repeat(cases) {
            val at = random.nextInt(code.length)
            val changed = code.substring(0, at) + random.nextInt(32, 127).toChar() + code.substring(at + 1)
            if (changed != code) assertTrue(changed, runCatching { Contact.parse(changed) }.isFailure)
        }
    }

    @Test fun groupContent() {
        val a = phone("A").endpoint.self
        val group = Id(ByteArray(16) { 1 })
        val seeds = listOf(
            GroupContent.Message(group, 1, Id(ByteArray(16) { 2 }), 5, "hello ሰላም"),
            GroupContent.Roster(group, 2, false, "Dorm", listOf(Member(a, "A", true))),
            GroupContent.Answer(group, 3, true),
        ).map { it.encode() }
        val random = Random(3)
        repeat(cases) {
            // No exception may escape, whatever the bytes are.
            GroupContent.parse(mutate(seeds[it % seeds.size], random))
        }
    }

    @Test fun publicItemsAndCodes() {
        val vault = phone("Owner")
        val sign = vault.endpoint::signPublic
        val descriptor = PublicContent.Descriptor(
            vault.endpoint.self, Id(ByteArray(16) { 4 }), true, 1, "Campus", "About", emptyList(),
        )
        val seeds = listOf(
            PublicContent.encode(descriptor, sign),
            PublicContent.encode(PublicContent.Post(descriptor.channel, vault.endpoint.self, 1_000, 5_000, "Owner",
                "post"), sign),
        )
        val random = Random(4)
        repeat(cases) {
            val seed = seeds[it % seeds.size]
            val changed = mutate(seed, random)
            if (!changed.contentEquals(seed)) assertNull(PublicContent.parse(changed))
        }
        val code = PublicContent.code(seeds[0])
        repeat(cases) {
            val at = random.nextInt(code.length)
            PublicContent.fromCode(code.substring(0, at) + random.nextInt(32, 127).toChar() + code.substring(at + 1))
        }
    }

    @Test fun alteredEnvelopesNeverOpenOrThrow() {
        val net = Phones("A", "B")
        net.scan(0, 1); net.scan(1, 0)
        net[0].workspace.send(net[1].id, "sealed")
        val sealed = net[0].workspace.router.entries.single().envelope!!.encode()
        val receiver = net[1].workspace.vault.endpoint
        assertNotNull(receiver.open(Envelope.decode(sealed)!!))
        val random = Random(5)
        var decodable = 0
        repeat(cases) {
            val changed = mutate(sealed, random)
            val envelope = Envelope.decode(changed) ?: return@repeat
            if (changed.contentEquals(sealed)) return@repeat
            decodable++
            assertNull(receiver.open(envelope))
        }
        assertTrue(decodable > 1_000)
    }
}
