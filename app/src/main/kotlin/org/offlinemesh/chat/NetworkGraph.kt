package org.offlinemesh.chat

import org.offlinemesh.core.Id
import org.offlinemesh.core.Reporter

/** How this phone knows about a node or link. */
internal enum class Evidence { OBSERVED, REPORTED, STALE }

internal data class MeshLink(
    val node: Id, val relay: Boolean, val rssi: Int? = null, val central: Boolean = false,
    val seenAt: Long = 0,
)

internal data class GraphNode(
    val key: String, val title: String, val evidence: Evidence, val relay: Boolean,
    /** 1 is a direct neighbor, 2 is known only through one. */
    val distance: Int, val details: List<String>,
)

internal data class GraphEdge(val from: String, val to: String, val evidence: Evidence)

internal data class Graph(val nodes: List<GraphNode>, val edges: List<GraphEdge>)

internal const val SELF = "self"

/**
 * [links] are connected now and [lost] were connected recently. Reports add claimed links. A phone that
 * shares no report appears only as a number on the reporter that mentions it.
 */
internal fun buildGraph(
    links: List<MeshLink>, lost: List<MeshLink>, reporters: List<Reporter>, ownAlias: Id?, now: Long,
): Graph {
    fun hex(id: Id) = id.bytes().joinToString("") { "%02x".format(it) }
    fun age(at: Long) = "${(now - at).coerceAtLeast(0) / 1000} s ago"
    val nodes = linkedMapOf<String, GraphNode>()
    val edges = linkedMapOf<Pair<String, String>, GraphEdge>()
    fun edge(a: String, b: String, evidence: Evidence) {
        val key = if (a < b) a to b else b to a
        val old = edges[key]
        if (old == null || evidence < old.evidence) edges[key] = GraphEdge(key.first, key.second, evidence)
    }
    val byLink = reporters.filter { it.link != null }.associateBy { it.link }
    val keys = mutableMapOf<String, String>() // reporter alias to node key
    fun direct(link: MeshLink, current: Boolean) {
        val key = "link:${linkTag(link.node)}"
        if (key in nodes) return
        val reporter = byLink[link.node]
        if (reporter != null) keys[hex(reporter.alias)] = key
        val details = buildList {
            add(if (current) "Directly connected now" else "Connection lost · last seen ${age(link.seenAt)}")
            add("Identity unverified · link pseudonym ${linkTag(link.node)}")
            add("Says relaying is ${if (link.relay) "on" else "off"}")
            if (current) add(if (link.central) "This phone opened the connection" else "The other phone opened the connection")
            if (link.rssi != null) add("Signal when discovered: ${link.rssi} dBm (not a distance)")
        }
        val evidence = if (current) Evidence.OBSERVED else Evidence.STALE
        nodes[key] = GraphNode(key, "Phone ${linkTag(link.node)}", evidence, link.relay, 1, details)
        edge(SELF, key, evidence)
    }
    links.forEach { direct(it, true) }
    lost.forEach { direct(it, false) }
    val own = ownAlias?.let(::hex)
    for (reporter in reporters) {
        val alias = hex(reporter.alias)
        val evidence = if (reporter.stale) Evidence.STALE else Evidence.REPORTED
        val key = keys[alias] ?: "alias:$alias"
        val summary = "Its report ${age(reporter.heardAt)}: ${reporter.report.peers.size} sharing and " +
            "${reporter.report.anonymous} non-sharing link(s)"
        val node = nodes[key]
        nodes[key] = node?.copy(details = node.details + summary) ?: GraphNode(
            key, "Reported ${alias.take(6)}", evidence, reporter.report.relay, 2,
            listOf("Known only from its own report · not observed directly", "Temporary alias ${alias.take(8)}", summary),
        )
        keys[alias] = key
    }
    for (reporter in reporters) {
        val from = keys.getValue(hex(reporter.alias))
        val evidence = if (reporter.stale) Evidence.STALE else Evidence.REPORTED
        for (peer in reporter.report.peers) {
            val alias = hex(peer.alias)
            if (alias == own) {
                // Their claim about their link to this phone adds nothing to what this phone observes.
                if (SELF to from !in edges && from to SELF !in edges) edge(SELF, from, evidence)
                continue
            }
            val to = keys[alias] ?: "alias:$alias".also {
                nodes.getOrPut(it) {
                    GraphNode(it, "Reported ${alias.take(6)}", evidence, peer.relay, 2,
                        listOf("Mentioned by another phone's report · not observed directly"))
                }
            }
            edge(from, to, evidence)
        }
    }
    return Graph(nodes.values.sortedBy { it.key }, edges.values.toList())
}
