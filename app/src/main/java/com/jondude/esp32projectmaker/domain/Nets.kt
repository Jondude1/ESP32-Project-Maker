package com.jondude.esp32projectmaker.domain

import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.BoardPinDef
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.data.partById

/** A uniform, resolved view of one concrete pin on the bench. */
data class PinInfo(
    val ref: PinRef,
    val ownerName: String,
    val label: String,
    val role: PinRole,
    val volts: Double,
    val maxVolts: Double,
    val minVolts: Double,
    val boardPin: BoardPinDef? = null,
    val partId: String? = null
) {
    val isBoard: Boolean get() = ref.instanceId == BOARD_INSTANCE
}

/** Resolve every pin of the board and of every placed part. */
fun resolvePins(project: Project, board: BoardDef): Map<PinRef, PinInfo> {
    val out = LinkedHashMap<PinRef, PinInfo>()
    for (p in board.pins) {
        val ref = PinRef(BOARD_INSTANCE, p.id)
        out[ref] = PinInfo(ref, board.name, p.label, p.role, p.volts, p.maxVolts, p.minVolts, boardPin = p)
    }
    for (placed in project.parts) {
        val def = partById(placed.partId) ?: continue
        for (p in def.pins) {
            val ref = PinRef(placed.instanceId, p.id)
            out[ref] = PinInfo(ref, def.name, p.label, p.role, p.volts, p.maxVolts, p.minVolts, partId = def.id)
        }
    }
    return out
}

/**
 * Electrical nets: sets of pins joined by wires (union-find over Wire ends).
 * Only pins that appear in at least one wire belong to a net.
 */
class Nets(project: Project) {
    private val parent = HashMap<PinRef, PinRef>()

    private fun find(x: PinRef): PinRef {
        var root = x
        while (parent[root] != root) root = parent[root]!!
        var cur = x
        while (parent[cur] != root) {
            val next = parent[cur]!!
            parent[cur] = root
            cur = next
        }
        return root
    }

    private fun union(a: PinRef, b: PinRef) {
        parent.putIfAbsent(a, a)
        parent.putIfAbsent(b, b)
        val ra = find(a)
        val rb = find(b)
        if (ra != rb) parent[ra] = rb
    }

    /** All nets, each a set of ≥2 pins. */
    val nets: List<Set<PinRef>>

    private val netByPin: Map<PinRef, Set<PinRef>>

    init {
        for (w in project.wires) union(w.from, w.to)
        val groups = parent.keys.groupBy { find(it) }.values.map { it.toSet() }
        nets = groups
        netByPin = groups.flatMap { net -> net.map { it to net } }.toMap()
    }

    fun netOf(ref: PinRef): Set<PinRef>? = netByPin[ref]
    fun connected(ref: PinRef): Boolean = netByPin.containsKey(ref)
}
