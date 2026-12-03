package com.jondude.esp32projectmaker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jondude.esp32projectmaker.data.ShapeKind
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef

/** Selector thumbnail of a part: bench colour/shape + a pin-dot strip, ~64 dp square. */
@Composable
fun PartThumbnail(def: PartDef, modifier: Modifier = Modifier, boxSize: Dp = 64.dp) {
    val spec = remember(def.id) { partThumbSpec(def) }
    ThumbCanvas(spec, modifier, boxSize)
}

/** Selector thumbnail of a board: board fill colour, rounded rect, pin dots matching its pin sides. */
@Composable
fun BoardThumbnail(def: BoardDef, modifier: Modifier = Modifier, boxSize: Dp = 64.dp) {
    val spec = remember(def.id) { boardThumbSpec(def) }
    ThumbCanvas(spec, modifier, boxSize)
}

@Composable
private fun ThumbCanvas(spec: ThumbSpec, modifier: Modifier, boxSize: Dp) {
    Box(modifier = modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(boxSize)) {
            val pad = 3.dp.toPx()
            val availW = size.width - 2 * pad
            val availH = size.height - 2 * pad
            // Body fitted into the square with the part's own aspect ratio.
            val bw: Float
            val bh: Float
            if (spec.aspect >= availW / availH) { bw = availW; bh = availW / spec.aspect } else { bh = availH; bw = availH * spec.aspect }
            val left = (size.width - bw) / 2f
            val top = (size.height - bh) / 2f
            val corner = CornerRadius(4.dp.toPx())
            drawRoundRect(Color(spec.fill), Offset(left, top), Size(bw, bh), corner)
            drawRoundRect(Color(0xFF78909C), Offset(left, top), Size(bw, bh), corner, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            val accent = Color(spec.accent)
            val cx = left + bw / 2f
            val cy = top + bh / 2f
            when (spec.shape) {
                ShapeKind.ROUND -> drawCircle(accent, radius = minOf(bw, bh) * 0.28f, center = Offset(cx, cy))
                ShapeKind.STRIP -> repeat(5) { i ->
                    drawCircle(accent, radius = minOf(bh * 0.18f, bw * 0.07f), center = Offset(left + bw * (0.18f + 0.16f * i), cy))
                }
                ShapeKind.BREADBOARD -> {
                    val rail = Color(0xFFB0BEC5)
                    for (r in 0 until 4) for (c in 0 until 10) {
                        drawCircle(rail, radius = 0.9.dp.toPx(), center = Offset(left + bw * (0.1f + 0.8f * c / 9f), top + bh * (0.25f + 0.5f * r / 3f)))
                    }
                }
                ShapeKind.BOARD -> {
                    // Chip block between the two pin columns.
                    drawRoundRect(accent.copy(alpha = 0.55f), Offset(left + bw * 0.3f, top + bh * 0.1f), Size(bw * 0.4f, bh * 0.22f), CornerRadius(2.dp.toPx()))
                }
                else -> drawRoundRect(accent, Offset(left + bw * 0.25f, top + bh * 0.325f), Size(bw * 0.5f, bh * 0.35f), CornerRadius(2.dp.toPx()))
            }
            val dotR = (if (spec.dots.size > 14) 1.1.dp else 1.8.dp).toPx()
            for (d in spec.dots) {
                drawCircle(roleColor(d.role), dotR, Offset(left + bw * d.fx, top + bh * d.fy))
            }
        }
    }
}
