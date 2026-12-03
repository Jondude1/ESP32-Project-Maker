package com.jondude.esp32projectmaker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jondude.esp32projectmaker.data.ShapeKind
import com.jondude.esp32projectmaker.data.appearanceFor
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PinSide
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val WORLD_W = 1700f
private const val WORLD_H = 1150f

fun hexColor(hex: String): Color =
    Color(0xFF000000L or hex.removePrefix("#").toLong(16))

fun roleColor(role: PinRole): Color = when (role) {
    PinRole.POWER_OUT -> Color(0xFFD32F2F)
    PinRole.POWER_IN -> Color(0xFFEF6C00)
    PinRole.GROUND -> Color(0xFF212121)
    PinRole.INPUT -> Color(0xFF1E88E5)
    PinRole.OUTPUT -> Color(0xFF43A047)
    PinRole.IO -> Color(0xFF757575)
    PinRole.PASSIVE -> Color(0xFF8D6E63)
}

@Composable
fun Workbench(vm: AppViewModel, modifier: Modifier = Modifier) {
    val project by vm.project.collectAsState()
    val selectedPin by vm.selectedPin.collectAsState()
    val selectedWireId by vm.selectedWireId.collectAsState()
    val board = boardById(project.boardId)
    val highlighted = remember(project, selectedPin, selectedWireId) { vm.highlightedNet() }

    var scale by remember { mutableFloatStateOf(0.85f) }
    var offset by remember { mutableStateOf(Offset(10f, 10f)) }
    var selectedPartId by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier) {
        // Context toolbar: explains the current selection and offers its actions.
        Row(
            modifier = Modifier.background(Color(0xFF263238)).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val selectedWire = project.wires.firstOrNull { it.id == selectedWireId }
            val selectedPart = project.parts.firstOrNull { it.instanceId == selectedPartId }
            when {
                selectedPin != null -> Text(
                    "Wiring from ${pinDisplayName(project, board, selectedPin!!)} — tap another pin to connect, or tap it again to cancel.",
                    color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f)
                )
                selectedWire != null -> {
                    Text(
                        "Wire ${pinDisplayName(project, board, selectedWire.from)} ↔ ${pinDisplayName(project, board, selectedWire.to)} (net highlighted)",
                        color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { vm.deleteSelectedWire() }) { Text("Delete wire", fontSize = 12.sp) }
                }
                selectedPart != null -> {
                    Text(
                        partById(selectedPart.partId)?.name ?: "",
                        color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { vm.removePart(selectedPart.instanceId); selectedPartId = null }) {
                        Text("Remove part", fontSize = 12.sp)
                    }
                }
                else -> Text(
                    "Tap a pin, then another pin, to wire them. Drag parts to arrange. Pinch to zoom.",
                    color = Color(0xFFB0BEC5), fontSize = 12.sp, modifier = Modifier.weight(1f)
                )
            }
            if (selectedPin != null || selectedWire != null || selectedPart != null) {
                TextButton(onClick = { vm.clearSelection(); selectedPartId = null }) {
                    Text("Done", color = Color(0xFF80CBC4), fontSize = 12.sp)
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color(0xFF37474F))
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(0.3f, 2.5f)
                        val ratio = newScale / scale
                        offset = Offset(
                            centroid.x - (centroid.x - offset.x) * ratio + pan.x,
                            centroid.y - (centroid.y - offset.y) * ratio + pan.y
                        )
                        scale = newScale
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .size(WORLD_W.dp, WORLD_H.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
            ) {
                WireLayer(
                    project = project,
                    board = board,
                    highlighted = highlighted,
                    selectedWireId = selectedWireId,
                    onTapWorld = { pt ->
                        val hit = nearestWire(project, board, pt)
                        if (hit != null) vm.tapWire(hit.id) else { vm.clearSelection(); selectedPartId = null }
                    }
                )
                // Bench-category parts (breadboards) render underneath everything.
                val sorted = project.parts.sortedBy { if (partById(it.partId)?.category == "Bench") 0 else 1 }
                for (placed in sorted) {
                    val def = partById(placed.partId) ?: continue
                    PartView(
                        def = def,
                        placed = placed,
                        selectedPin = selectedPin,
                        highlighted = highlighted,
                        isSelected = selectedPartId == placed.instanceId,
                        onPinTap = { vm.tapPin(it); selectedPartId = null },
                        onBodyTap = { selectedPartId = placed.instanceId; vm.clearSelection() },
                        onDrag = { dx, dy -> vm.movePart(placed.instanceId, placed.x + dx, placed.y + dy) }
                    )
                }
                BoardView(
                    board = board,
                    x = project.boardX,
                    y = project.boardY,
                    selectedPin = selectedPin,
                    highlighted = highlighted,
                    onPinTap = { vm.tapPin(it) },
                    onDrag = { dx, dy -> vm.moveBoard(project.boardX + dx, project.boardY + dy) }
                )
            }
        }
    }
}

private fun pinDisplayName(project: Project, board: BoardDef, ref: PinRef): String {
    if (ref.instanceId == BOARD_INSTANCE) {
        return board.pin(ref.pinId)?.label ?: ref.pinId
    }
    val placed = project.parts.firstOrNull { it.instanceId == ref.instanceId } ?: return ref.pinId
    val def = partById(placed.partId) ?: return ref.pinId
    return "${def.name} ${def.pin(ref.pinId)?.label ?: ref.pinId}"
}

/** World-space position of any pin on the bench. */
fun pinWorldPos(project: Project, board: BoardDef, ref: PinRef): Pt? {
    if (ref.instanceId == BOARD_INSTANCE) {
        val pin = board.pin(ref.pinId) ?: return null
        return BenchGeometry.boardPinPos(board, pin, project.boardX, project.boardY)
    }
    val placed = project.parts.firstOrNull { it.instanceId == ref.instanceId } ?: return null
    val def = partById(placed.partId) ?: return null
    val pin = def.pin(ref.pinId) ?: return null
    return BenchGeometry.partPinPos(def, pin, placed.x, placed.y)
}

private fun bezierPoint(a: Pt, c: Pt, b: Pt, t: Float): Pt {
    val u = 1 - t
    return Pt(
        u * u * a.x + 2 * u * t * c.x + t * t * b.x,
        u * u * a.y + 2 * u * t * c.y + t * t * b.y
    )
}

private fun wireControl(a: Pt, b: Pt): Pt {
    val dist = sqrt((b.x - a.x) * (b.x - a.x) + (b.y - a.y) * (b.y - a.y))
    return Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f + dist * 0.12f + 8f)
}

private fun nearestWire(project: Project, board: BoardDef, pt: Pt): Wire? {
    var best: Wire? = null
    var bestDist = 18f
    for (w in project.wires) {
        val a = pinWorldPos(project, board, w.from) ?: continue
        val b = pinWorldPos(project, board, w.to) ?: continue
        val c = wireControl(a, b)
        var t = 0f
        while (t <= 1.001f) {
            val p = bezierPoint(a, c, b, t)
            val d = sqrt((p.x - pt.x) * (p.x - pt.x) + (p.y - pt.y) * (p.y - pt.y))
            if (d < bestDist) {
                bestDist = d
                best = w
            }
            t += 0.05f
        }
    }
    return best
}

@Composable
private fun WireLayer(
    project: Project,
    board: BoardDef,
    highlighted: Set<PinRef>,
    selectedWireId: String?,
    onTapWorld: (Pt) -> Unit
) {
    Canvas(
        modifier = Modifier
            .size(WORLD_W.dp, WORLD_H.dp)
            .pointerInput(project) {
                detectTapGestures { tap -> onTapWorld(Pt(tap.x, tap.y)) }
            }
    ) {
        for (w in project.wires) {
            val a = pinWorldPos(project, board, w.from) ?: continue
            val b = pinWorldPos(project, board, w.to) ?: continue
            val c = wireControl(a, b)
            val inNet = highlighted.isEmpty() || (w.from in highlighted && w.to in highlighted)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(a.x, a.y)
                quadraticBezierTo(c.x, c.y, b.x, b.y)
            }
            drawPath(
                path = path,
                color = hexColor(w.color).copy(alpha = if (inNet) 1f else 0.2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = when {
                        w.id == selectedWireId -> 8f
                        highlighted.isNotEmpty() && inNet -> 6f
                        else -> 3.5f
                    }
                )
            )
        }
    }
}

@Composable
private fun PinDot(
    color: Color,
    selected: Boolean,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) 17.dp else 13.dp)
                .background(color, CircleShape)
                .border(
                    width = if (selected || highlighted) 2.5.dp else 1.dp,
                    color = when {
                        selected -> Color(0xFFFFEB3B)
                        highlighted -> Color(0xFF80CBC4)
                        else -> Color(0xFFECEFF1)
                    },
                    shape = CircleShape
                )
        )
    }
}

@Composable
private fun BoardView(
    board: BoardDef,
    x: Float,
    y: Float,
    selectedPin: PinRef?,
    highlighted: Set<PinRef>,
    onPinTap: (PinRef) -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val (w, h) = BenchGeometry.boardSize(board)
    val appearance = boardAppearance(board)
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(w.dp, h.dp)
            .background(Color(appearance.fill), RoundedCornerShape(10.dp))
            .border(2.dp, Color(0xFF90A4AE), RoundedCornerShape(10.dp))
            .pointerInput(board.id) {
                detectDragGestures { change, amount ->
                    change.consume()
                    onDrag(amount.x, amount.y)
                }
            }
    ) {
        Text(
            board.name,
            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
        )
        Text(
            board.chip,
            color = Color(0xFFB0BEC5), fontSize = 9.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp)
        )
        for (pin in board.pins) {
            val pos = BenchGeometry.boardPinPos(board, pin, 0f, 0f)
            val ref = PinRef(BOARD_INSTANCE, pin.id)
            PinDot(
                color = roleColor(pin.role),
                selected = selectedPin == ref,
                highlighted = ref in highlighted,
                modifier = Modifier.offset { IntOffset((pos.x - 12).roundToInt(), (pos.y - 12).roundToInt()) },
                onClick = { onPinTap(ref) }
            )
            val labelX = if (pin.side == PinSide.LEFT) pos.x + 14 else pos.x - 14
            Box(
                modifier = Modifier.offset { IntOffset(labelX.roundToInt(), (pos.y - 8).roundToInt()) }
            ) {
                Text(
                    pin.label + if (pin.strapping) " ⚠" else "",
                    color = if (pin.strapping) Color(0xFFFFCC80) else Color(0xFFECEFF1),
                    fontSize = 9.sp,
                    modifier = if (pin.side == PinSide.LEFT) Modifier else Modifier.offset(x = (-52).dp)
                )
            }
        }
    }
}

@Composable
private fun PartView(
    def: PartDef,
    placed: PlacedPart,
    selectedPin: PinRef?,
    highlighted: Set<PinRef>,
    isSelected: Boolean,
    onPinTap: (PinRef) -> Unit,
    onBodyTap: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val (w, h) = BenchGeometry.partSize(def)
    val appearance = appearanceFor(def)
    Box(
        modifier = Modifier
            .offset { IntOffset(placed.x.roundToInt(), placed.y.roundToInt()) }
            .size(w.dp, h.dp)
            .background(Color(appearance.fill), RoundedCornerShape(6.dp))
            .border(
                if (isSelected) 2.5.dp else 1.dp,
                if (isSelected) Color(0xFFFFEB3B) else Color(0xFF78909C),
                RoundedCornerShape(6.dp)
            )
            .pointerInput(placed.instanceId) {
                detectDragGestures { change, amount ->
                    change.consume()
                    onDrag(amount.x, amount.y)
                }
            }
            .clickable { onBodyTap() }
    ) {
        // Crude accent shape — Phase 1 functional art only.
        when (appearance.shape) {
            ShapeKind.ROUND -> Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(Color(appearance.accent), CircleShape)
                    .align(Alignment.Center)
            )
            ShapeKind.STRIP -> Row(modifier = Modifier.align(Alignment.Center)) {
                repeat(5) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .padding(1.dp)
                            .background(Color(appearance.accent), CircleShape)
                    )
                }
            }
            else -> Box(
                modifier = Modifier
                    .size(w.dp * 0.5f, h.dp * 0.35f)
                    .background(Color(appearance.accent), RoundedCornerShape(3.dp))
                    .align(Alignment.Center)
            )
        }
        Text(
            def.name,
            color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 2.dp)
        )
        for (pin in def.pins) {
            val pos = BenchGeometry.partPinPos(def, pin, 0f, 0f)
            val ref = PinRef(placed.instanceId, pin.id)
            PinDot(
                color = roleColor(pin.role),
                selected = selectedPin == ref,
                highlighted = ref in highlighted,
                modifier = Modifier.offset { IntOffset((pos.x - 12).roundToInt(), (pos.y - 12).roundToInt()) },
                onClick = { onPinTap(ref) }
            )
            // Pin labels hug the inside edge near their pin.
            val labelOffset = when (pin.side) {
                PinSide.BOTTOM -> IntOffset((pos.x - 14).roundToInt(), (pos.y - 26).roundToInt())
                PinSide.TOP -> IntOffset((pos.x - 14).roundToInt(), (pos.y + 14).roundToInt())
                PinSide.LEFT -> IntOffset((pos.x + 13).roundToInt(), (pos.y - 7).roundToInt())
                PinSide.RIGHT -> IntOffset((pos.x - 41).roundToInt(), (pos.y - 7).roundToInt())
            }
            Box(modifier = Modifier.offset { labelOffset }) {
                Text(pin.label, color = Color(0xFFECEFF1), fontSize = 7.sp)
            }
        }
    }
}
