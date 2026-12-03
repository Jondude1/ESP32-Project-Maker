package com.jondude.esp32projectmaker.ui

import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.BoardPinDef
import com.jondude.esp32projectmaker.model.PartDef
import com.jondude.esp32projectmaker.model.PartPinDef
import com.jondude.esp32projectmaker.model.PinSide

data class Pt(val x: Float, val y: Float)

/**
 * Bench layout math, shared by the renderer and hit-testing so a pin is
 * always exactly where it is drawn. Bench units are dp at zoom = 1.
 *
 * ONE scale drives everything: [DP_PER_MM]. Boards, parts and pin spacing are all real millimetres times it,
 * so a PIR module really is about half the length of a DevKit on screen.
 */
object BenchGeometry {
    /** dp per real millimetre. 2.54 mm pin pitch -> 26.67 dp, comfortably above the 24 dp pin tap target. */
    const val DP_PER_MM = 10.5f
    const val PITCH_MM = 2.54f
    const val PIN_SPACING = PITCH_MM * DP_PER_MM
    const val LABEL_WIDTH = 64f
    /** Narrowest end margin (mm) above the first / below the last pin row. */
    const val MIN_END_MARGIN_MM = 1.0f
    const val MAX_END_MARGIN_MM = 6.0f

    fun mm(v: Float) = v * DP_PER_MM

    fun boardRows(board: BoardDef) = maxOf(board.pinsOn(PinSide.LEFT).size, board.pinsOn(PinSide.RIGHT).size,
        (board.pins.filter { it.side == PinSide.LEFT || it.side == PinSide.RIGHT }.maxOfOrNull { it.index } ?: -1) + 1)

    /** End margin (mm) so that pins + margins fill the board's real length. */
    fun endMarginMm(board: BoardDef): Float =
        ((board.lengthMm - boardRows(board) * PITCH_MM) / 2f).coerceIn(MIN_END_MARGIN_MM, MAX_END_MARGIN_MM)

    fun boardWidth(board: BoardDef) = mm(board.widthMm)

    /** Width x height in dp; height is derived from the pins (rows x pitch + end margins). */
    fun boardSize(board: BoardDef): Pair<Float, Float> =
        boardWidth(board) to mm(boardRows(board) * PITCH_MM + 2 * endMarginMm(board))

    fun boardPinPos(board: BoardDef, pin: BoardPinDef, bx: Float, by: Float): Pt {
        val top = mm(endMarginMm(board))
        val y = by + top + pin.index * PIN_SPACING + PIN_SPACING / 2f
        val w = boardWidth(board)
        return when (pin.side) {
            PinSide.LEFT -> Pt(bx, y)
            PinSide.RIGHT -> Pt(bx + w, y)
            PinSide.TOP -> Pt(bx + top + pin.index * PIN_SPACING, by)
            PinSide.BOTTOM -> Pt(bx + top + pin.index * PIN_SPACING, by + boardSize(board).second)
        }
    }

    fun partSize(part: PartDef): Pair<Float, Float> = mm(part.widthMm) to mm(part.heightMm)

    fun partPinPos(part: PartDef, pin: PartPinDef, px: Float, py: Float): Pt {
        val (w, h) = partSize(part)
        val onSide = part.pins.count { it.side == pin.side }.coerceAtLeast(1)
        val frac = (pin.index + 1).toFloat() / (onSide + 1)
        return when (pin.side) {
            PinSide.BOTTOM -> Pt(px + w * frac, py + h)
            PinSide.TOP -> Pt(px + w * frac, py)
            PinSide.LEFT -> Pt(px, py + h * frac)
            PinSide.RIGHT -> Pt(px + w, py + h * frac)
        }
    }
}

/** Axis-aligned bench rectangle, in bench units (dp at zoom 1). */
data class BenchRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun overlaps(o: BenchRect) = x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    /** Shortest gap between the two rectangles' edges (0 when they touch or overlap). */
    fun distanceTo(o: BenchRect): Float {
        val dx = maxOf(0f, maxOf(x - (o.x + o.w), o.x - (x + w)))
        val dy = maxOf(0f, maxOf(y - (o.y + o.h), o.y - (y + h)))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}

/** Board + every placed part, as rectangles. */
fun benchRects(project: com.jondude.esp32projectmaker.model.Project): List<BenchRect> {
    val board = com.jondude.esp32projectmaker.data.boardById(project.boardId)
    val (bw, bh) = BenchGeometry.boardSize(board)
    val parts = project.parts.mapNotNull { p ->
        com.jondude.esp32projectmaker.data.partById(p.partId)?.let { d ->
            val (w, h) = BenchGeometry.partSize(d)
            BenchRect(p.x, p.y, w, h)
        }
    }
    return listOf(BenchRect(project.boardX, project.boardY, bw, bh)) + parts
}

/** Bench-category parts (breadboards) always sit under everything else. */
private fun isBenchPart(p: com.jondude.esp32projectmaker.model.PlacedPart) =
    com.jondude.esp32projectmaker.data.partById(p.partId)?.category == "Bench"

/**
 * Draw order, back to front: breadboards, then every other part; within each layer the selected part is last (on top),
 * so selecting a buried part raises it and its own drag gesture is reachable.
 */
fun partDrawOrder(
    parts: List<com.jondude.esp32projectmaker.model.PlacedPart>, selectedId: String?
): List<com.jondude.esp32projectmaker.model.PlacedPart> {
    fun layer(l: List<com.jondude.esp32projectmaker.model.PlacedPart>) =
        l.filter { it.instanceId != selectedId } + l.filter { it.instanceId == selectedId }
    val (bench, rest) = parts.partition { isBenchPart(it) }
    return layer(bench) + layer(rest)
}

/** Every part whose rectangle contains bench point ([x], [y]), topmost first. */
fun partsAt(
    parts: List<com.jondude.esp32projectmaker.model.PlacedPart>, selectedId: String?, x: Float, y: Float
): List<com.jondude.esp32projectmaker.model.PlacedPart> =
    partDrawOrder(parts, selectedId).asReversed().filter { p ->
        val def = com.jondude.esp32projectmaker.data.partById(p.partId) ?: return@filter false
        val (w, h) = BenchGeometry.partSize(def)
        x >= p.x && x <= p.x + w && y >= p.y && y <= p.y + h
    }

/** Long-press cycling: the part after the selected one in [stack] (wrapping), or the top part when nothing in it is selected. */
fun nextInStack(
    stack: List<com.jondude.esp32projectmaker.model.PlacedPart>, selectedId: String?
): com.jondude.esp32projectmaker.model.PlacedPart? {
    if (stack.isEmpty()) return null
    val i = stack.indexOfFirst { it.instanceId == selectedId }
    return if (i < 0) stack[0] else stack[(i + 1) % stack.size]
}

/** Zoom-to-fit result: scale plus translation in px (the bench transforms with origin 0,0). */
data class FitView(val scale: Float, val offsetX: Float, val offsetY: Float)

/**
 * Scale/offset that centre all [rects] in a [viewW]×[viewH] px viewport with [marginDp] around them.
 * [density] converts bench dp to px. Scale is capped at [maxScale] so a tiny bench is not blown up.
 */
fun fitView(
    rects: List<BenchRect>, viewW: Float, viewH: Float, density: Float,
    marginDp: Float = 24f, minScale: Float = 0.15f, maxScale: Float = 1.5f
): FitView {
    if (rects.isEmpty() || viewW <= 0f || viewH <= 0f) return FitView(0.85f, 10f, 10f)
    val minX = rects.minOf { it.x }; val minY = rects.minOf { it.y }
    val maxX = rects.maxOf { it.x + it.w }; val maxY = rects.maxOf { it.y + it.h }
    val cw = (maxX - minX + 2 * marginDp) * density
    val ch = (maxY - minY + 2 * marginDp) * density
    val scale = minOf(viewW / cw, viewH / ch).coerceIn(minScale, maxScale)
    val offX = (viewW - (maxX - minX) * density * scale) / 2f - minX * density * scale
    val offY = (viewH - (maxY - minY) * density * scale) / 2f - minY * density * scale
    return FitView(scale, offX, offY)
}
