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
 */
object BenchGeometry {
    const val UNIT = 34f
    const val PIN_SPACING = 30f
    /** Wide enough for two label columns (10.5sp, up to ~8 chars) either side of the board name. */
    const val BOARD_WIDTH = 230f
    const val LABEL_WIDTH = 64f
    const val BOARD_HEADER = 34f

    fun boardSize(board: BoardDef): Pair<Float, Float> {
        val rows = maxOf(board.pinsOn(PinSide.LEFT).size, board.pinsOn(PinSide.RIGHT).size)
        return BOARD_WIDTH to (BOARD_HEADER * 2 + rows * PIN_SPACING)
    }

    fun boardPinPos(board: BoardDef, pin: BoardPinDef, bx: Float, by: Float): Pt {
        val y = by + BOARD_HEADER + pin.index * PIN_SPACING + PIN_SPACING / 2f
        return when (pin.side) {
            PinSide.LEFT -> Pt(bx, y)
            PinSide.RIGHT -> Pt(bx + BOARD_WIDTH, y)
            PinSide.TOP -> Pt(bx + BOARD_HEADER + pin.index * PIN_SPACING, by)
            PinSide.BOTTOM -> Pt(bx + BOARD_HEADER + pin.index * PIN_SPACING, by + boardSize(board).second)
        }
    }

    fun partSize(part: PartDef): Pair<Float, Float> = (part.widthUnits * UNIT) to (part.heightUnits * UNIT)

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
