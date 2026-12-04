package com.jondude.esp32projectmaker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jondude.esp32projectmaker.data.DetailKind
import com.jondude.esp32projectmaker.data.appearanceFor
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.defaultWireColor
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
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val WORLD_W = 2000f
private const val WORLD_H = 1650f

private fun argbLuminance(argb: Long): Float {
    val r = ((argb ushr 16) and 0xFFL) / 255f
    val g = ((argb ushr 8) and 0xFFL) / 255f
    val b = (argb and 0xFFL) / 255f
    return 0.299f * r + 0.587f * g + 0.114f * b
}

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
    val full by vm.fullProject.collectAsState()
    // Per-session only: not persisted.
    var projectView by remember { mutableStateOf(false) }
    val hasAssembly = full.assembly != null
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        BoardSwitcher(vm)
        if (hasAssembly) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .background(colors.surfaceVariant, RoundedCornerShape(9.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(9.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val benchBg by animateColorAsState(
                        targetValue = if (!projectView) colors.primary else Color.Transparent,
                        animationSpec = tween(160),
                        label = "benchModeBg"
                    )
                    val projectBg by animateColorAsState(
                        targetValue = if (projectView) colors.primary else Color.Transparent,
                        animationSpec = tween(160),
                        label = "projectModeBg"
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(benchBg)
                            .clickable { projectView = false }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "Bench",
                            fontSize = 12.sp,
                            fontWeight = if (!projectView) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (!projectView) colors.onPrimary else colors.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(projectBg)
                            .clickable { projectView = true }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "Project view",
                            fontSize = 12.sp,
                            fontWeight = if (projectView) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (projectView) colors.onPrimary else colors.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (hasAssembly && projectView) ProjectView(vm, Modifier.weight(1f).fillMaxWidth())
        else WorkbenchCanvas(vm, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun WorkbenchCanvas(vm: AppViewModel, modifier: Modifier = Modifier) {
    val project by vm.project.collectAsState()
    val selectedPin by vm.selectedPin.collectAsState()
    val selectedWireId by vm.selectedWireId.collectAsState()
    val selectedWireColor by vm.wireColor.collectAsState()
    val ledLit by vm.ledLit.collectAsState()
    val oledPixels by vm.oledPixels.collectAsState()
    val tftPixels by vm.tftPixels.collectAsState()
    val runState by vm.runState.collectAsState()
    val neoColors by vm.neoPixelColors.collectAsState()
    val agentHighlight by vm.highlight.collectAsState()
    val agentPins = agentHighlight?.pins ?: emptySet()
    val board = boardById(project.boardId)
    val highlighted = remember(project, selectedPin, selectedWireId) { vm.highlightedNet() }

    var scale by remember { mutableFloatStateOf(0.85f) }
    var offset by remember { mutableStateOf(Offset(10f, 10f)) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    // Zoom-to-fit once per project open (keyed by project id + part count); manual pan/zoom is left alone afterwards.
    LaunchedEffect(project.id, project.parts.size, viewport != IntSize.Zero) {
        if (viewport != IntSize.Zero) {
            val f = fitView(benchRects(project), viewport.width.toFloat(), viewport.height.toFloat(), density)
            scale = f.scale
            offset = Offset(f.offsetX, f.offsetY)
        }
    }
    var selectedPartId by remember { mutableStateOf<String?>(null) }
    var pointerViewportPx by remember { mutableStateOf<Offset?>(null) }
    val currentSelectedPin by rememberUpdatedState(selectedPin)
    LaunchedEffect(selectedPin) {
        if (selectedPin == null) pointerViewportPx = null
    }
    val toolbarBg by animateColorAsState(
        targetValue = if (!RunLock.canEdit(runState)) Color(0xFFF7E3B8) else Color(0xFFF5F0E6),
        animationSpec = tween(durationMillis = 200),
        label = "toolbarBg"
    )

    Column(modifier = modifier) {
        // Context toolbar: explains the current selection and offers its actions.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(toolbarBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val selectedWire = project.wires.firstOrNull { it.id == selectedWireId }
            val selectedPart = project.parts.firstOrNull { it.instanceId == selectedPartId }
            when {
                !RunLock.canEdit(runState) -> Text(
                    RunLock.MESSAGE,
                    color = Color(0xFF9C5700), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                )
                selectedPin != null -> Text(
                    "Wiring from ${pinDisplayName(project, board, selectedPin!!)} — tap another pin to connect, or tap it again to cancel.",
                    color = Color(0xFF2B2620), fontSize = 12.sp, modifier = Modifier.weight(1f)
                )
                selectedWire != null -> {
                    Text(
                        "Wire ${pinDisplayName(project, board, selectedWire.from)} ↔ ${pinDisplayName(project, board, selectedWire.to)} (net highlighted)",
                        color = Color(0xFF2B2620), fontSize = 12.sp, modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { vm.deleteSelectedWire() }) { Text("Delete wire", fontSize = 12.sp) }
                }
                selectedPart != null -> {
                    Text(
                        partById(selectedPart.partId)?.name ?: "",
                        color = Color(0xFF2B2620), fontSize = 12.sp, modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { vm.removePart(selectedPart.instanceId); selectedPartId = null }) {
                        Text("Remove part", fontSize = 12.sp)
                    }
                }
                else -> Text(
                    "Tap a pin, then another pin, to wire them. Drag parts to arrange. Pinch to zoom.",
                    color = Color(0xFF6B6257), fontSize = 12.sp, modifier = Modifier.weight(1f)
                )
            }
            if (selectedPin != null || selectedWire != null || selectedPart != null) {
                TextButton(onClick = { vm.clearSelection(); selectedPartId = null }) {
                    Text("Done", color = Color(0xFF00696D), fontSize = 12.sp)
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color(0xFFC9C2B2))
                .onSizeChanged { viewport = it }
                .pointerInput(Unit) {
                    // Passive observer: records latest pointer viewport px without consuming or interfering with gestures.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (currentSelectedPin != null) {
                                when (event.type) {
                                    PointerEventType.Exit -> pointerViewportPx = null
                                    PointerEventType.Press, PointerEventType.Move -> {
                                        if (event.changes.size == 1) {
                                            pointerViewportPx = event.changes[0].position
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(0.15f, 2.5f)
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
                BenchMat()
                val pendingFrom = selectedPin?.let { pinWorldPos(project, board, it) }
                val pendingTo = if (selectedPin != null) {
                    pointerViewportPx?.let { viewportPxToWorldDp(it, offset, scale, density) }
                } else null
                val pendingColor = selectedPin?.let {
                    pendingWireColor(project, board, it, selectedWireColor)
                } ?: Color.Unspecified
                WireLayer(
                    project = project,
                    board = board,
                    highlighted = highlighted,
                    selectedWireId = selectedWireId,
                    agentWireId = agentHighlight?.wireId,
                    pendingFrom = pendingFrom,
                    pendingTo = pendingTo,
                    pendingColor = pendingColor,
                    onTapWorld = { pt ->
                        val hit = nearestWire(project, board, pt)
                        if (hit != null) vm.tapWire(hit.id) else { vm.clearSelection(); selectedPartId = null }
                    }
                )
                // Back to front: breadboards, the board, then every other part with the selected one last, so a
                // selected (even buried) part is raised and its own drag gesture is reachable.
                val ordered = partDrawOrder(project.parts, selectedPartId)
                val partViews: @Composable (List<PlacedPart>) -> Unit = { list ->
                    for (placed in list) {
                        val def = partById(placed.partId) ?: continue
                        PartView(
                            def = def,
                            placed = placed,
                            selectedPin = selectedPin,
                            highlighted = highlighted,
                            agentHighlightedPins = agentPins,
                            isSelected = selectedPartId == placed.instanceId,
                            isAgentHighlighted = agentHighlight?.partInstanceId == placed.instanceId,
                            lit = ledLit[placed.instanceId] == true,
                            oledPixels = oledPixels[placed.instanceId],
                            tftPixels = tftPixels[placed.instanceId],
                            neoColors = neoColors[placed.instanceId],
                            onTouch = { x, y -> vm.touchDisplay(x, y) },
                            touchActive = def.id == "touch-display" && runState == RunState.RUNNING,
                            onPinTap = { vm.tapPin(it); selectedPartId = null },
                            onBodyTap = {
                                // Pushbuttons: tap = press (instead of select); everything else selects.
                                if (def.id == "pushbutton") vm.pressButton(placed.instanceId)
                                else { selectedPartId = placed.instanceId; vm.clearSelection() }
                            },
                            onLongPress = { local ->
                                // Long-press cycles selection through every part stacked under the finger (top first).
                                // The stack uses the base order (selection ignored) so raising the selected part can't reshuffle the cycle.
                                val stack = partsAt(project.parts, null, placed.x + local.x, placed.y + local.y)
                                nextInStack(stack, selectedPartId)?.let { selectedPartId = it.instanceId; vm.clearSelection() }
                            },
                            onDrag = { dx, dy -> vm.movePartBy(placed.instanceId, dx, dy) }
                        )
                    }
                }
                partViews(ordered.filter { partById(it.partId)?.category == "Bench" })
                BoardView(
                    board = board,
                    x = project.boardX,
                    y = project.boardY,
                    selectedPin = selectedPin,
                    highlighted = highlighted,
                    agentHighlightedPins = agentPins,
                    onPinTap = { vm.tapPin(it) },
                    onDrag = { dx, dy -> vm.moveBoardBy(dx, dy) }
                )
                partViews(ordered.filter { partById(it.partId)?.category != "Bench" })
            }
        }
    }
}

private fun viewportPxToWorldDp(px: Offset, offsetPx: Offset, scale: Float, density: Float): Pt {
    val safeScale = if (scale > 0f) scale else 1f
    val safeDensity = if (density > 0f) density else 1f
    return Pt(
        x = ((px.x / safeDensity) - (offsetPx.x / safeDensity)) / safeScale,
        y = ((px.y / safeDensity) - (offsetPx.y / safeDensity)) / safeScale
    )
}

private fun pendingWireColor(
    project: Project,
    board: BoardDef,
    ref: PinRef,
    overrideHex: String?
): Color {
    if (overrideHex != null) return hexColor(overrideHex)
    val roleVolts: Pair<String, Double>? = if (ref.instanceId == BOARD_INSTANCE) {
        board.pin(ref.pinId)?.let { it.role.name to it.volts }
    } else {
        val placed = project.parts.firstOrNull { it.instanceId == ref.instanceId }
        val def = placed?.let { partById(it.partId) }
        def?.pin(ref.pinId)?.let { it.role.name to it.volts }
    }
    val hex = if (roleVolts != null) defaultWireColor(roleVolts) else "#FDD835"
    return hexColor(hex)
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
private fun BenchMat() {
    Canvas(modifier = Modifier.size(WORLD_W.dp, WORLD_H.dp)) {
        // Warm stone mat base with a subtle large-scale radial lightening at centre.
        drawRect(Color(0xFFC9C2B2))
        val glowRadius = maxOf(size.width, size.height) * 0.55f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x14FFFFFF), Color.Transparent),
                center = center,
                radius = glowRadius
            ),
            radius = glowRadius,
            center = center
        )
        // Faint 10 mm (105 dp) grid, slightly stronger every 50 mm (525 dp).
        scale(density, density, Offset.Zero) {
            val step = 105f
            var ix = 0
            while (ix * step <= WORLD_W) {
                val x = ix * step
                val color = if (ix % 5 == 0) Color(0x1E000000) else Color(0x12000000)
                drawLine(color = color, start = Offset(x, 0f), end = Offset(x, WORLD_H), strokeWidth = 1f)
                ix++
            }
            var iy = 0
            while (iy * step <= WORLD_H) {
                val y = iy * step
                val color = if (iy % 5 == 0) Color(0x1E000000) else Color(0x12000000)
                drawLine(color = color, start = Offset(0f, y), end = Offset(WORLD_W, y), strokeWidth = 1f)
                iy++
            }
        }
    }
}

private fun DrawScope.drawDupontEnd(
    end: Pt,
    towards: Pt,
    housingColor: Color,
    tipColor: Color
) {
    val dx = towards.x - end.x
    val dy = towards.y - end.y
    val len = sqrt(dx * dx + dy * dy)
    if (len > 0.001f) {
        val ux = dx / len
        val uy = dy / len
        val cx = end.x + ux * 3f
        val cy = end.y + uy * 3f
        val deg = (atan2(uy.toDouble(), ux.toDouble()) * 180.0 / PI).toFloat()
        withTransform({
            rotate(degrees = deg, pivot = Offset(cx, cy))
        }) {
            drawRoundRect(
                color = housingColor,
                topLeft = Offset(cx - 5f, cy - 3f),
                size = Size(10f, 6f),
                cornerRadius = CornerRadius(1.5f, 1.5f)
            )
        }
    }
    drawRect(
        color = tipColor,
        topLeft = Offset(end.x - 1.3f, end.y - 1.3f),
        size = Size(2.6f, 2.6f)
    )
}

@Composable
private fun WireLayer(
    project: Project,
    board: BoardDef,
    highlighted: Set<PinRef>,
    selectedWireId: String?,
    agentWireId: String?,
    pendingFrom: Pt? = null,
    pendingTo: Pt? = null,
    pendingColor: Color = Color.Unspecified,
    onTapWorld: (Pt) -> Unit
) {
    Canvas(
        modifier = Modifier
            .size(WORLD_W.dp, WORLD_H.dp)
            .pointerInput(project) {
                detectTapGestures { tap -> onTapWorld(Pt(tap.x / density, tap.y / density)) }  // px -> bench dp
            }
    ) {
        // Bench positions are dp; this canvas draws in px, so scale once (every other bench element is placed in dp).
        scale(density, density, Offset.Zero) {
            for (w in project.wires) {
                val a = pinWorldPos(project, board, w.from) ?: continue
                val b = pinWorldPos(project, board, w.to) ?: continue
                val c = wireControl(a, b)
                val isAgentHighlighted = w.id == agentWireId
                val inNet = isAgentHighlighted || highlighted.isEmpty() || (w.from in highlighted && w.to in highlighted)
                val wireAlpha = if (inNet) 1f else 0.2f
                val baseColor = if (isAgentHighlighted) Color(0xFF00E5FF) else hexColor(w.color)
                val coreWidth = when {
                    isAgentHighlighted -> 8.5f
                    w.id == selectedWireId -> 8f
                    highlighted.isNotEmpty() && inNet -> 6f
                    else -> 4.5f
                }
                val path = Path().apply {
                    moveTo(a.x, a.y)
                    quadraticBezierTo(c.x, c.y, b.x, b.y)
                }
                // 1. Soft drop shadow underneath the jumper wire.
                val shadowColor = if (inNet) Color(0x4D000000) else Color(0x4D000000).copy(alpha = 0.30f * wireAlpha)
                translate(2.5f, 3.5f) {
                    drawPath(
                        path = path,
                        color = shadowColor,
                        style = Stroke(width = coreWidth + 1.5f, cap = StrokeCap.Round)
                    )
                }
                // Agent highlight outer glow pass (ends drawn once with the core).
                if (isAgentHighlighted) {
                    drawPath(
                        path = path,
                        color = Color(0xFF00E5FF).copy(alpha = 0.55f),
                        style = Stroke(width = 14f, cap = StrokeCap.Round)
                    )
                }
                // 2. Wire core.
                drawPath(
                    path = path,
                    color = baseColor.copy(alpha = wireAlpha),
                    style = Stroke(width = coreWidth, cap = StrokeCap.Round)
                )
                // 3. Dupont connector housings + metallic pin tips at both ends.
                val housingColor = Color(
                    red = baseColor.red * 0.75f,
                    green = baseColor.green * 0.75f,
                    blue = baseColor.blue * 0.75f,
                    alpha = wireAlpha
                )
                val tipColor = Color(0xFFC0C6CC).copy(alpha = wireAlpha)
                drawDupontEnd(a, c, housingColor, tipColor)
                drawDupontEnd(b, c, housingColor, tipColor)
            }
            if (pendingFrom != null && pendingTo != null) {
                val c = wireControl(pendingFrom, pendingTo)
                val pendingPath = Path().apply {
                    moveTo(pendingFrom.x, pendingFrom.y)
                    quadraticBezierTo(c.x, c.y, pendingTo.x, pendingTo.y)
                }
                drawPath(
                    path = pendingPath,
                    color = pendingColor,
                    style = Stroke(
                        width = 3.5f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )
                )
                drawCircle(
                    color = pendingColor,
                    radius = 6f,
                    center = Offset(pendingTo.x, pendingTo.y),
                    style = Stroke(width = 2f)
                )
            }
        }
    }
}

@Composable
private fun PinDot(
    color: Color,
    selected: Boolean,
    highlighted: Boolean,
    agentHighlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (agentHighlighted) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(Color(0xFF00E5FF).copy(alpha = 0.4f), CircleShape)
            )
        }
        Box(
            modifier = Modifier
                .size(
                    when {
                        agentHighlighted -> 18.dp
                        selected -> 17.dp
                        else -> 13.dp
                    }
                )
                .background(if (agentHighlighted) Color(0xFF00E5FF) else color, CircleShape)
                .border(
                    width = when {
                        agentHighlighted -> 3.dp
                        selected || highlighted -> 2.5.dp
                        else -> 1.dp
                    },
                    color = when {
                        agentHighlighted -> Color(0xFFFFFFFF)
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
    agentHighlightedPins: Set<PinRef>,
    onPinTap: (PinRef) -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val (w, h) = BenchGeometry.boardSize(board)
    val dragCallback by rememberUpdatedState(onDrag)
    val appearance = boardAppearance(board)
    val boardShape = RoundedCornerShape(10.dp)
    // Filter out spec TextP prims on the bench so the interactive narrow-aware Text composables win without duplication.
    val modelPrims = remember(board.id) { boardModelSpec(board).filterNot { it is DrawPrim.TextP } }
    var isDragging by remember(board.id) { mutableStateOf(false) }
    val elevation by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 5.dp,
        animationSpec = tween(durationMillis = 160),
        label = "boardElevation"
    )
    val dragScale by animateFloatAsState(
        targetValue = if (isDragging) 1.015f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "boardScale"
    )
    val silkColor = Color(appearance.tertiary)
    val isDarkSilk = argbLuminance(appearance.tertiary) < 0.5f
    val warningColor = if (isDarkSilk) Color(0xFF9C5700) else Color(0xFFFFCC80)

    Box(
        modifier = Modifier
            .offset((x).dp, (y).dp)
            .size(w.dp, h.dp)
            .pointerInput(board.id) {
                detectDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false }
                ) { change, amount ->
                    change.consume()
                    dragCallback(amount.x, amount.y)
                }
            }
            .graphicsLayer {
                scaleX = dragScale
                scaleY = dragScale
            }
            .border(1.dp, Color(0x33000000), boardShape)
    ) {
        ModelBody(
            prims = modelPrims,
            modifier = Modifier
                .fillMaxSize()
                .shadow(elevation, boardShape)
                .clip(boardShape)
        )
        // Narrow boards (XIAO) have little room between the two label columns: smaller title, no chip line.
        val narrow = w < 220f
        Text(
            board.name,
            color = silkColor, fontSize = if (narrow) 8.sp else 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (narrow) 1.dp else 6.dp)
        )
        if (!narrow) Text(
            board.chip,
            color = silkColor.copy(alpha = 0.85f), fontSize = 10.5.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 22.dp)
        )
        for (pin in board.pins) {
            val pos = BenchGeometry.boardPinPos(board, pin, 0f, 0f)
            val ref = PinRef(BOARD_INSTANCE, pin.id)
            PinDot(
                color = roleColor(pin.role),
                selected = selectedPin == ref,
                highlighted = ref in highlighted,
                agentHighlighted = ref in agentHighlightedPins,
                modifier = Modifier.offset(((pos.x - 12)).dp, ((pos.y - 12)).dp),
                onClick = { onPinTap(ref) }
            )
            // Fixed-width label boxes inside the board edge: left labels start after the pin, right labels end before it.
            val left = pin.side == PinSide.LEFT
            val labelX = if (left) pos.x + 14 else pos.x - 14 - BenchGeometry.LABEL_WIDTH
            Box(
                modifier = Modifier
                    .offset((labelX).dp, ((pos.y - 8)).dp)
                    .size(BenchGeometry.LABEL_WIDTH.dp, 16.dp),
                contentAlignment = if (left) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Text(
                    pin.label + if (pin.strapping) " ⚠" else "",
                    color = if (pin.strapping) warningColor else silkColor,
                    fontSize = 10.5.sp, maxLines = 1,
                    textAlign = if (left) TextAlign.Start else TextAlign.End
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
    agentHighlightedPins: Set<PinRef>,
    isSelected: Boolean,
    isAgentHighlighted: Boolean,
    lit: Boolean,
    oledPixels: BooleanArray?,
    tftPixels: IntArray?,
    neoColors: List<Int>?,
    onTouch: (Int, Int) -> Unit,
    touchActive: Boolean,
    onPinTap: (PinRef) -> Unit,
    onBodyTap: () -> Unit,
    onLongPress: (Offset) -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val (w, h) = BenchGeometry.partSize(def)
    val dragCallback by rememberUpdatedState(onDrag)
    val longPressCallback by rememberUpdatedState(onLongPress)
    val appearance = appearanceFor(def)
    val partShape = RoundedCornerShape(6.dp)
    val modelPrims = remember(def.id) { partModelSpec(def) }
    val isBreadboard = appearance.detail == DetailKind.BREADBOARD
    var isDragging by remember(placed.instanceId) { mutableStateOf(false) }
    val elevation by animateDpAsState(
        targetValue = when {
            isBreadboard -> 2.dp
            isDragging -> 13.dp
            else -> 4.dp
        },
        animationSpec = tween(durationMillis = 160),
        label = "partElevation"
    )
    val dragScale by animateFloatAsState(
        targetValue = if (isDragging && !isBreadboard) 1.03f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "partScale"
    )
    val isLightFill = argbLuminance(appearance.fill) > 0.6f
    val nameColor = if (isLightFill) Color(0xFF2B2620) else Color.White
    val pinLabelColor = if (isLightFill) Color(0xFF2B2620) else Color(0xFFECEFF1)

    Box(
        modifier = Modifier
            .offset((placed.x).dp, (placed.y).dp)
            .size(w.dp, h.dp)
            .pointerInput(placed.instanceId) {
                detectDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false }
                ) { change, amount ->
                    change.consume()
                    dragCallback(amount.x, amount.y)
                }
            }
            .pointerInput(placed.instanceId) {
                detectTapGestures(onLongPress = { longPressCallback(it) })
            }
            .clickable { onBodyTap() }
            .then(
                if (!touchActive) Modifier else Modifier.pointerInput(placed.instanceId) {
                    // Simulated touch controller: a tap on the screen area is a touch at 160x128 pixel
                    // coordinates (and does not select the part). Taps outside the screen select as usual.
                    detectTapGestures { tap ->
                        val sw = size.width * 0.8f
                        val sh = sw * 128f / 160f
                        val left = (size.width - sw) / 2f
                        val top = (size.height - sh) / 2f
                        if (tap.x in left..(left + sw) && tap.y in top..(top + sh)) {
                            onTouch(((tap.x - left) / sw * 160f).toInt(), ((tap.y - top) / sh * 128f).toInt())
                        } else onBodyTap()
                    }
                }
            )
            .graphicsLayer {
                scaleX = dragScale
                scaleY = dragScale
            }
            .border(
                when {
                    isAgentHighlighted -> 3.5.dp
                    isSelected -> 2.5.dp
                    else -> 1.dp
                },
                when {
                    isAgentHighlighted -> Color(0xFF00E5FF)
                    isSelected -> Color(0xFFFFEB3B)
                    else -> Color(0x40000000)
                },
                partShape
            )
    ) {
        // Model canvas is the first (bottom) layer, casting the soft shadow and clipped to the part box.
        ModelBody(
            prims = modelPrims,
            modifier = Modifier
                .fillMaxSize()
                .shadow(elevation, partShape)
                .clip(partShape)
        )
        // 1. Agent-highlight wash overlay.
        if (isAgentHighlighted) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF00E5FF).copy(alpha = 0.22f), partShape)
            )
        }
        // 2. Lit-LED halo + bright dome overlay for LED_DOME parts.
        if (lit && appearance.detail == DetailKind.LED_DOME) {
            val accent = Color(appearance.accent)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(accent.copy(alpha = 0.35f), CircleShape)
                    .align(Alignment.Center)
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(accent, CircleShape)
                    .align(Alignment.Center)
            )
        }
        // 3. NeoPixel live row.
        if (neoColors != null) {
            Row(modifier = Modifier.align(Alignment.Center)) {
                // Live WS2812 colours written by the code (bus.neoPixelColors); dark LED = off.
                for (c in neoColors) {
                    val pixelLit = c != 0
                    Box(
                        modifier = Modifier
                            .size((w / (neoColors.size + 1)).coerceAtMost(26f).dp)
                            .padding(2.dp)
                            .background(if (pixelLit) Color(0xFF000000L or c.toLong()) else Color(0xFF1B1B1B), CircleShape)
                    )
                }
            }
        }
        // 4. OLED framebuffer Canvas.
        if (oledPixels != null) {
            // Live SSD1306 framebuffer, scaled to the part's width.
            Canvas(modifier = Modifier.align(Alignment.Center).size((w * 0.8f).dp, (w * 0.8f / 2f).dp)) {
                drawRect(Color(0xFF05080A))
                val cell = size.width / 128f
                val on = Color(0xFFBFE9FF)
                for (y in 0 until 64) for (x in 0 until 128) {
                    if (oledPixels[y * 128 + x]) drawRect(on, Offset(x * cell, y * cell), Size(cell, cell))
                }
            }
        }
        // 5. TFT Canvas.
        if (tftPixels != null) {
            // Live ST7735 framebuffer (160x128 ARGB from the bus), nearest-neighbour scaled.
            val img = remember(tftPixels) {
                android.graphics.Bitmap.createBitmap(tftPixels, 160, 128, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            Canvas(modifier = Modifier.align(Alignment.Center).size((w * 0.8f).dp, (w * 0.8f * 0.8f).dp)) {
                drawImage(
                    img,
                    dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None
                )
            }
        }
        // 6. Part name Text.
        Text(
            def.name,
            color = nameColor, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 2.dp)
        )
        // 7. PinDots + pin labels.
        for (pin in def.pins) {
            val pos = BenchGeometry.partPinPos(def, pin, 0f, 0f)
            val ref = PinRef(placed.instanceId, pin.id)
            PinDot(
                color = roleColor(pin.role),
                selected = selectedPin == ref,
                highlighted = ref in highlighted,
                agentHighlighted = ref in agentHighlightedPins,
                modifier = Modifier.offset(((pos.x - 12)).dp, ((pos.y - 12)).dp),
                onClick = { onPinTap(ref) }
            )
            // Pin labels hug the inside edge near their pin.
            val labelOffset = when (pin.side) {
                PinSide.BOTTOM -> Pt(pos.x - 14, pos.y - 26)
                PinSide.TOP -> Pt(pos.x - 14, pos.y + 14)
                PinSide.LEFT -> Pt(pos.x + 13, pos.y - 7)
                PinSide.RIGHT -> Pt(pos.x - 41, pos.y - 7)
            }
            Box(modifier = Modifier.offset(labelOffset.x.dp, labelOffset.y.dp)) {
                Text(pin.label, color = pinLabelColor, fontSize = 7.sp)
            }
        }
    }
}
