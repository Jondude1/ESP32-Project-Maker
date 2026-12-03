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
    const val BOARD_WIDTH = 180f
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
