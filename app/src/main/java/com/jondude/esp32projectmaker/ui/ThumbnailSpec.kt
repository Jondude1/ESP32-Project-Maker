package com.jondude.esp32projectmaker.ui

import com.jondude.esp32projectmaker.data.ShapeKind
import com.jondude.esp32projectmaker.data.appearanceFor
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef
import com.jondude.esp32projectmaker.model.PinRole

/** One pin dot, as fractions (0..1) of the thumbnail body. */
data class ThumbDot(val fx: Float, val fy: Float, val role: PinRole)

/**
 * Everything a selector thumbnail draws, derived from the SAME appearance data and pin geometry the bench uses,
 * so the selector image matches the bench. Pure data: JVM-testable, drawn by [PartThumbnail] / [BoardThumbnail].
 */
data class ThumbSpec(
    val fill: Long,
    val accent: Long,
    val shape: ShapeKind,
    /** Body width / height. */
    val aspect: Float,
    val dots: List<ThumbDot>,
    val prims: List<DrawPrim>
)

private const val INSET = 0.08f

fun partThumbSpec(def: PartDef): ThumbSpec {
    val a = appearanceFor(def)
    val (w, h) = BenchGeometry.partSize(def)
    val dots = def.pins.map { pin ->
        val p = BenchGeometry.partPinPos(def, pin, 0f, 0f)
        ThumbDot(INSET + (1 - 2 * INSET) * (p.x / w), INSET + (1 - 2 * INSET) * (p.y / h), pin.role)
    }
    return ThumbSpec(a.fill, a.accent, a.shape, w / h, dots, partModelSpec(def))
}

/** Stylised board body (not the true, very tall bench aspect) with the board's real left/right/top/bottom pin counts. */
fun boardThumbSpec(board: BoardDef): ThumbSpec {
    val a = boardAppearance(board)
    val (w, h) = BenchGeometry.boardSize(board)
    val dots = board.pins.map { pin ->
        val p = BenchGeometry.boardPinPos(board, pin, 0f, 0f)
        ThumbDot(INSET + (1 - 2 * INSET) * (p.x / w), INSET + (1 - 2 * INSET) * (p.y / h), pin.role)
    }
    return ThumbSpec(a.fill, a.accent, a.shape, 0.62f, dots, boardModelSpec(board))
}
