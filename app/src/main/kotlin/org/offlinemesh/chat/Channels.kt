package org.offlinemesh.chat

import org.offlinemesh.core.Admission
import org.offlinemesh.core.Id
import org.offlinemesh.core.Limits
import org.offlinemesh.core.MeshFrame
import org.offlinemesh.core.MeshFrame.PublicItem
import org.offlinemesh.core.MeshFrame.PublicOffer
import org.offlinemesh.core.MeshFrame.PublicRequest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.Base64

private const val SIGNATURE = 64
private const val CODE = "OMC1."
private val DOMAIN = "OfflineMesh/Public/v1".encodeToByteArray()

private fun short(bytes: ByteArray) = Id(Id.digest(bytes).bytes().copyOf(16))

/** The two signed public item formats of docs/PUBLIC_CHANNELS.md. */
internal sealed interface PublicContent {
    val channel: Id

    data class Descriptor(
        val owner: Contact, val nonce: Id, val announcement: Boolean, val revision: Int,
        val name: String, val description: String, val publishers: List<Id>,
    ) : PublicContent {
        override val channel get() = short(owner.descriptor + nonce.bytes())
        fun allows(author: Id) = !announcement || author == owner.id || author in publishers
    }

    data class Post(
        override val channel: Id, val author: Contact, val created: Long, val lifetime: Long,
        val name: String, val text: String,
    ) : PublicContent

    companion object {
        const val NAME = Capacity.NAME_BYTES
        const val DESCRIPTION = 256
        const val PUBLISHERS = 4
        const val POST_LIFE = 43_200_000L
        /** An offer the other phone did not ask for is repeated, in case it joins the channel later. */
        const val REOFFER = 60_000L
        /** A sent item is offered again later, in case the other phone's rate limit dropped it. */
        const val RESEND = 300_000L

        private fun DataOutputStream.short(text: String) {
            val bytes = text.encodeToByteArray()
            writeByte(bytes.size)
            write(bytes)
        }

        private fun DataOutputStream.long(text: String) {
            val bytes = text.encodeToByteArray()
            writeShort(bytes.size)
            write(bytes)
        }

        fun encode(content: PublicContent, sign: (ByteArray) -> ByteArray): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                when (content) {
                    is Descriptor -> {
                        require(content.publishers.size <= PUBLISHERS)
                        out.writeByte(1); out.write(content.owner.descriptor); out.write(content.nonce.bytes())
                        out.writeBoolean(content.announcement); out.writeInt(content.revision)
                        out.short(content.name); out.long(content.description)
                        out.writeByte(content.publishers.size)
                        content.publishers.forEach { out.write(it.bytes()) }
                    }
                    is Post -> {
                        out.writeByte(2); out.write(content.channel.bytes()); out.write(content.author.descriptor)
                        out.writeLong(content.created); out.writeInt(content.lifetime.toInt())
                        out.short(content.name); out.long(content.text)
                    }
                }
            }
            val body = bytes.toByteArray()
            return body + sign(DOMAIN + body)
        }

        /** Null unless well formed and signed by the identity it names. */
        fun parse(bytes: ByteArray): PublicContent? = runCatching {
            require(bytes.size in SIGNATURE + 1..MeshFrame.PUBLIC_BYTES)
            val body = bytes.copyOf(bytes.size - SIGNATURE)
            val input = DataInputStream(ByteArrayInputStream(body))
            fun read(size: Int) = ByteArray(size).also(input::readFully)
            fun text(size: Int, max: Int): String {
                require(size <= max)
                return read(size).decodeToString(throwOnInvalidSequence = true)
            }
            fun contact() = Contact.fromDescriptor(read(Contact.DESCRIPTOR))
            fun label(max: Int) = text(input.readUnsignedByte(), max)
                .also { require(it.isEmpty() || Names.clean(it) == it) }
            val content = when (input.readUnsignedByte()) {
                1 -> {
                    val owner = contact()
                    val nonce = Id(read(16))
                    val announcement = input.readUnsignedByte().also { require(it in 0..1) } == 1
                    val revision = input.readInt()
                    require(revision > 0)
                    val name = label(NAME)
                    require(name.isNotEmpty())
                    val description = text(input.readUnsignedShort(), DESCRIPTION)
                    val count = input.readUnsignedByte()
                    require(count <= PUBLISHERS)
                    Descriptor(owner, nonce, announcement, revision, name, description, List(count) { Id(read(32)) })
                }
                2 -> {
                    val channel = Id(read(16))
                    val author = contact()
                    val created = input.readLong()
                    val lifetime = input.readInt().toLong()
                    require(created > 0 && lifetime in 1..Limits.LIFE)
                    val name = label(NAME)
                    val words = text(input.readUnsignedShort(), Limits.TEXT)
                    require(words.isNotBlank())
                    Post(channel, author, created, lifetime, name, words)
                }
                else -> error("Unknown public item")
            }
            require(input.available() == 0)
            val signer = when (content) {
                is Descriptor -> content.owner
                is Post -> content.author
            }
            signer.verify.verify(bytes.copyOfRange(body.size, bytes.size), DOMAIN + body)
            content
        }.getOrNull()

        fun code(descriptor: ByteArray) = CODE + Base64.getUrlEncoder().withoutPadding().encodeToString(descriptor)

        fun fromCode(code: String): Pair<Descriptor, ByteArray>? = runCatching {
            val text = code.trim()
            require(text.startsWith(CODE) && text.length <= CODE.length + MeshFrame.PUBLIC_BYTES * 4 / 3 + 4)
            val bytes = Base64.getUrlDecoder().decode(text.substring(CODE.length))
            (parse(bytes) as Descriptor) to bytes
        }.getOrNull()
    }
}

/** A channel this phone joined. */
internal data class Channel(
    val descriptor: PublicContent.Descriptor, val bytes: ByteArray, val notify: Boolean,
) {
    val id get() = descriptor.channel
    val route get() = "channel/${stableItemKey(id)}"
}

/** A stored signed item. [links] is how many links it has crossed; 0 for my own. */
internal class Stored(
    val id: Id, val channel: Id, val links: Int, val expires: Long, val received: Long, val bytes: ByteArray,
)

private class Rate(private val burst: Int, private val interval: Long) {
    private var balance = burst * interval
    private var updated = 0L
    fun take(now: Long): Boolean {
        balance = minOf(burst * interval, balance + (now - updated).coerceAtLeast(0))
        updated = now
        if (balance < interval) return false
        balance -= interval
        return true
    }
}

/**
 * Joined channels, their posts and the bounded copies carried for others. Only signed, unexpired
 * items within limits are kept. Nothing here touches the private routing journal.
 */
internal class Bulletin(
    private val records: Sealed,
    private val endpoint: SecureEndpoint,
    private val inbox: Inbox,
    /** Whether this relay also carries channels its user did not join. */
    var carry: () -> Boolean = { false },
) {
    private val joined = linkedMapOf<Id, Pair<String, Channel>>()
    private val items = linkedMapOf<Id, Pair<String, Stored>>()
    private val seen = linkedMapOf<Id, Long>()
    private val authors = linkedMapOf<Id, Rate>()
    private val global = Rate(10, 2_000)
    private val offers = linkedMapOf<Id, Rate>()
    /** When each item may next be offered to a link, and whether a request for it is still open. */
    private class Offered(val due: Long, val open: Boolean)
    private val offered = mutableMapOf<Id, LinkedHashMap<Id, Offered>>()
    private val asked = mutableMapOf<Id, MutableSet<Id>>()
    private val random = SecureRandom()

    init {
        for ((key, bytes) in records.all(CHANNEL)) {
            val channel = decodeChannel(bytes)
            joined[channel.id] = key to channel
        }
        for ((key, bytes) in records.all(ITEM)) {
            val item = decodeItem(bytes)
            items[item.id] = key to item
        }
    }

    val channels: List<Channel> get() = joined.values.map { it.second }
    operator fun get(id: Id): Channel? = joined[id]?.second

    fun posts(channel: Id): List<Pair<Stored, PublicContent.Post>> {
        val descriptor = get(channel)?.descriptor ?: return emptyList()
        return items.values.map { it.second }.filter { it.channel == channel }.mapNotNull { item ->
            val post = cache(item) as? PublicContent.Post ?: return@mapNotNull null
            if (!descriptor.allows(post.author.id) || post.author.id in endpoint.blocked) null else item to post
        }.sortedBy { it.second.created }
    }

    // Signatures were checked when an item was stored; parsing again for every screen refresh is wasteful.
    private val parsed = HashMap<Id, PublicContent?>()
    private fun cache(item: Stored) = parsed.getOrPut(item.id) { PublicContent.parse(item.bytes) }

    private fun saveChannel(channel: Channel) {
        val key = joined[channel.id]?.first ?: records.freshKey()
        records.put(CHANNEL, key, encodeChannel(channel))
        joined[channel.id] = key to channel
    }

    private fun saveItem(item: Stored) {
        val key = records.freshKey()
        records.put(ITEM, key, encodeItem(item))
        items[item.id] = key to item
        trim(item.channel)
    }

    private fun drop(id: Id) {
        val key = items[id]?.first ?: return
        records.delete(ITEM, key)
        items.remove(id)
        parsed.remove(id)
    }

    /**
     * Keep the newest posts per joined channel, and a separate bounded pool for everyone else. Posts
     * from strangers go first, so that new identities cannot push out the owner, contacts or this phone.
     */
    private fun trim(channel: Id) {
        val same = items.values.map { it.second }.filter {
            !current(it) && if (channel in joined) it.channel == channel else it.channel !in joined
        }
        same.sortedWith(compareBy<Stored> { trusted(it) }.thenBy { it.received })
            .take((same.size - Capacity.POSTS).coerceAtLeast(0)).forEach { drop(it.id) }
    }

    private fun trusted(item: Stored): Boolean {
        val post = cache(item) as? PublicContent.Post ?: return true
        val author = post.author.id
        return author == endpoint.identity || author == get(item.channel)?.descriptor?.owner?.id ||
            endpoint.pinned(author)
    }

    /** The publisher list in force for a joined channel. It stays on offer after its item expires. */
    private fun current(item: Stored) = get(item.channel)?.bytes?.contentEquals(item.bytes) == true

    fun create(name: String, description: String, announcement: Boolean): Channel {
        val label = Names.clean(name) ?: throw Refused("Choose a channel name")
        val about = description.trim()
        if (label.encodeToByteArray().size > PublicContent.NAME ||
            about.encodeToByteArray().size > PublicContent.DESCRIPTION) throw Refused("Name or description is too long")
        val nonce = Id(ByteArray(16).also(random::nextBytes))
        return publishDescriptor(PublicContent.Descriptor(
            endpoint.self, nonce, announcement, 1, label, about, emptyList(),
        ), false)
    }

    private fun publishDescriptor(descriptor: PublicContent.Descriptor, notify: Boolean): Channel {
        if (descriptor.channel !in joined && joined.size >= Capacity.CHANNELS) {
            throw Refused("Channel limit reached · leave one first")
        }
        val bytes = PublicContent.encode(descriptor, endpoint::signPublic)
        val channel = Channel(descriptor, bytes, notify)
        saveChannel(channel)
        return channel
    }

    fun join(code: String): Channel {
        val scanned = PublicContent.fromCode(code) ?: throw Refused("That is not a valid channel code")
        // This phone may already carry a newer publisher list than the code holds.
        val carried = items.values.mapNotNull { (_, item) ->
            (cache(item) as? PublicContent.Descriptor)?.takeIf { it.channel == scanned.first.channel }
                ?.let { it to item.bytes }
        }
        val (descriptor, bytes) = (carried + scanned).maxBy { it.first.revision }
        if (descriptor.owner.id in endpoint.blocked) throw Refused("You blocked this channel's owner")
        val old = get(descriptor.channel)
        if (old != null && old.descriptor.revision >= descriptor.revision) return old
        if (old == null && joined.size >= Capacity.CHANNELS) throw Refused("Channel limit reached · leave one first")
        val channel = Channel(descriptor, bytes, old?.notify == true)
        saveChannel(channel)
        return channel
    }

    fun leave(id: Id) {
        val key = joined[id]?.first ?: return
        items.values.map { it.second }.filter { it.channel == id }.forEach { drop(it.id) }
        records.delete(CHANNEL, key)
        joined.remove(id)
    }

    fun notify(id: Id, enabled: Boolean) {
        val channel = get(id) ?: throw Refused("You left that channel")
        saveChannel(channel.copy(notify = enabled))
    }

    fun setPublisher(id: Id, publisher: Id, allowed: Boolean, now: Long) {
        val channel = get(id) ?: throw Refused("You left that channel")
        val current = channel.descriptor
        if (current.owner.id != endpoint.identity) throw Refused("Only the channel owner can do that")
        val next = if (allowed) (current.publishers - publisher) + publisher else current.publishers - publisher
        if (next.size > PublicContent.PUBLISHERS) throw Refused("At most ${PublicContent.PUBLISHERS} publishers")
        val updated = publishDescriptor(current.copy(revision = current.revision + 1, publishers = next), channel.notify)
        // The new list travels like a post.
        saveItem(Stored(short(updated.bytes), id, 0, now + Limits.LIFE, now, updated.bytes))
    }

    fun post(id: Id, text: String, name: String, now: Long) {
        val channel = get(id) ?: throw Refused("You left that channel")
        if (!channel.descriptor.allows(endpoint.identity)) throw Refused("Only publishers can post announcements")
        val checked = DevelopmentMessagePolicy.validate(text)
        if (!checked.valid) throw Refused(checkNotNull(checked.error))
        val label = if (name.encodeToByteArray().size <= PublicContent.NAME) name else ""
        val post = PublicContent.Post(id, endpoint.self, now, PublicContent.POST_LIFE, label, text)
        val bytes = PublicContent.encode(post, endpoint::signPublic)
        saveItem(Stored(short(bytes), id, 0, now + post.lifetime, now, bytes))
    }

    /** Remove stored posts by an identity that was just blocked. */
    fun purge(author: Id): List<Channel> {
        val theirs = items.values.map { it.second }.filter {
            (cache(it) as? PublicContent.Post)?.author?.id == author
        }
        theirs.forEach { drop(it.id) }
        val from = theirs.mapTo(HashSet()) { it.channel }
        return channels.filter { it.id in from }
    }

    fun clearPosts() {
        items.keys.toList().forEach(::drop)
    }

    private fun wants(channel: Id, relay: Boolean) = channel in joined || relay && carry()

    private fun known(item: Id) = item in items || item in seen

    private fun remember(item: Id, until: Long) {
        seen[item] = until
        if (seen.size > 1024) seen.remove(seen.keys.first())
    }

    fun expire(now: Long) {
        seen.values.removeAll { it <= now }
        // Posts in joined channels stay as history, and so does the publisher list in force.
        items.values.map { it.second }.filter {
            it.expires <= now && !current(it) &&
                (it.channel !in joined || cache(it) is PublicContent.Descriptor)
        }.forEach { drop(it.id) }
    }

    fun disconnected(link: Id) {
        offered.remove(link)
        asked.remove(link)
        offers.remove(link)
    }

    /**
     * The next item this link has not been offered, or null. Call only when the link is otherwise idle.
     * With relaying off ([forward] false) only this phone's own items are offered.
     */
    fun offer(link: Id, now: Long, forward: Boolean): PublicOffer? {
        val sent = offered.getOrPut(link) { linkedMapOf() }
        // Never-offered items come first, newest first; then the one offered longest ago.
        val item = items.values.map { it.second }.filter {
            (it.expires > now || current(it)) && it.links < MeshFrame.PUBLIC_LINKS && (forward || mine(it)) &&
                now >= (sent[it.id]?.due ?: now)
        }.minWithOrNull(compareBy<Stored> { sent[it.id]?.due ?: Long.MIN_VALUE }.thenByDescending { it.received })
            ?: return null
        sent[item.id] = Offered(now + PublicContent.REOFFER, true)
        if (sent.size > 512) sent.remove(sent.keys.first())
        return PublicOffer(item.id, item.channel)
    }

    private fun mine(item: Stored) = when (val content = cache(item)) {
        is PublicContent.Post -> content.author.id == endpoint.identity
        is PublicContent.Descriptor -> content.owner.id == endpoint.identity
        null -> false
    }

    /** Handle a public frame from a direct link and return the reply, if any. */
    fun receive(
        link: Id, frame: MeshFrame, relay: Boolean, now: Long, unread: (Admission) -> Unit,
    ): MeshFrame? = when (frame) {
        is PublicOffer -> {
            val budget = offers.getOrPut(link) { Rate(12, 1_000) }
            if (offers.size > 32) offers.remove(offers.keys.first())
            val waiting = asked.getOrPut(link) { mutableSetOf() }
            if (!wants(frame.channel, relay) || known(frame.item) || !budget.take(now)) null
            else {
                // Requests that never got an answer make way for new ones.
                if (waiting.size >= 16) waiting.remove(waiting.first())
                waiting.add(frame.item)
                PublicRequest(frame.item)
            }
        }
        is PublicRequest -> {
            val sent = offered[link]
            val item = items[frame.item]?.second
            // Each offer is answered at most once.
            if (sent?.get(frame.item)?.open != true || item == null || item.expires <= now && !current(item)) null
            else {
                sent[frame.item] = Offered(now + PublicContent.RESEND, false)
                PublicItem(item.links + 1, item.bytes)
            }
        }
        is PublicItem -> {
            accept(link, frame, relay, now, unread)
            null
        }
        else -> null
    }

    private fun accept(link: Id, frame: PublicItem, relay: Boolean, now: Long, unread: (Admission) -> Unit) {
        val id = short(frame.bytes)
        // Unrequested items are ignored before any signature work.
        if (asked[link]?.remove(id) != true || known(id)) return
        // Only valid items use the shared allowance. Checking the signature first is bounded by the
        // per-link offer budget.
        val content = PublicContent.parse(frame.bytes) ?: return
        if (!wants(content.channel, relay) || !global.take(now)) return
        // The same channel must be offered and delivered; a post names its channel inside the signature.
        when (content) {
            is PublicContent.Descriptor -> acceptDescriptor(content, id, frame, now)
            is PublicContent.Post -> acceptPost(content, id, frame, now, unread)
        }
    }

    private fun acceptDescriptor(content: PublicContent.Descriptor, id: Id, frame: PublicItem, now: Long) {
        if (content.owner.id in endpoint.blocked) return
        val mine = get(content.channel)
        if (mine != null) {
            if (content.revision <= mine.descriptor.revision) return remember(id, now + Limits.LIFE)
            saveChannel(Channel(content, frame.bytes, mine.notify))
        }
        saveItem(Stored(id, content.channel, frame.hops, now + Limits.LIFE, now, frame.bytes))
    }

    private fun acceptPost(
        post: PublicContent.Post, id: Id, frame: PublicItem, now: Long, unread: (Admission) -> Unit,
    ) {
        val expires = post.created + post.lifetime
        if (post.created > now + Limits.SKEW || expires <= now || post.author.id in endpoint.blocked ||
            post.author.id == endpoint.identity) return
        val mine = get(post.channel)
        if (mine != null && !mine.descriptor.allows(post.author.id)) return
        val rate = authors.getOrPut(post.author.id) { Rate(6, 10_000) }
        if (authors.size > 64) authors.remove(authors.keys.first())
        if (!rate.take(now)) return
        saveItem(Stored(id, post.channel, frame.hops, minOf(expires, now + post.lifetime), now, frame.bytes))
        remember(id, expires + Limits.SKEW)
        if (mine != null) {
            val claimed = post.name.ifEmpty { Names.short(post.author.id) }
            val author = if (endpoint.saved(post.author.id)) claimed else "$claimed (unverified)"
            val arrival = inbox.arrival(id, Arrival(mine.route, Category.PUBLIC, mine.descriptor.name,
                "$author: ${post.text}", !mine.notify))
            arrival.persist()
            unread(arrival)
        }
    }

    private fun encodeChannel(channel: Channel): ByteArray =
        byteArrayOf(1, if (channel.notify) 1 else 0) + channel.bytes

    private fun decodeChannel(bytes: ByteArray): Channel {
        require(bytes[0].toInt() == 1)
        val descriptor = bytes.copyOfRange(2, bytes.size)
        return Channel(PublicContent.parse(descriptor) as PublicContent.Descriptor, descriptor, bytes[1].toInt() == 1)
    }

    private fun encodeItem(item: Stored): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeByte(1)
            it.write(item.id.bytes()); it.write(item.channel.bytes())
            it.writeByte(item.links); it.writeLong(item.expires); it.writeLong(item.received)
            it.write(item.bytes)
        }
        return out.toByteArray()
    }

    private fun decodeItem(bytes: ByteArray): Stored {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readUnsignedByte() == 1)
        val id = Id(ByteArray(16).also(input::readFully))
        val channel = Id(ByteArray(16).also(input::readFully))
        val links = input.readUnsignedByte()
        val expires = input.readLong()
        val received = input.readLong()
        return Stored(id, channel, links, expires, received, ByteArray(input.available()).also(input::readFully))
    }

    private companion object {
        const val CHANNEL = "channel"
        const val ITEM = "public"
    }
}
