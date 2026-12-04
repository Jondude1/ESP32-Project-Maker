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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef

/** Selector thumbnail of a part: shared ModelSpec drawing + pin-dot strip, ~64 dp square. */
@Composable
fun PartThumbnail(def: PartDef, modifier: Modifier = Modifier, boxSize: Dp = 64.dp) {
    val spec = remember(def.id) { partThumbSpec(def) }
    ThumbCanvas(spec, modifier, boxSize)
}

/** Selector thumbnail of a board: shared ModelSpec PCB + pin dots matching its pin sides. */
@Composable
fun BoardThumbnail(def: BoardDef, modifier: Modifier = Modifier, boxSize: Dp = 64.dp) {
    val spec = remember(def.id) { boardThumbSpec(def) }
    ThumbCanvas(spec, modifier, boxSize)
}

@Composable
private fun ThumbCanvas(spec: ThumbSpec, modifier: Modifier, boxSize: Dp) {
    val textMeasurer = rememberTextMeasurer()
    Box(modifier = modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(boxSize)) {
            val pad = 3.dp.toPx()
            val availW = size.width - 2 * pad
            val availH = size.height - 2 * pad
            // Body fitted into the square with the part's own aspect ratio.
            val bw: Float
            val bh: Float
            if (spec.aspect >= availW / availH) {
                bw = availW
                bh = availW / spec.aspect
            } else {
                bh = availH
                bw = availH * spec.aspect
            }
            val left = (size.width - bw) / 2f
            val top = (size.height - bh) / 2f
            val minDim = minOf(bw, bh)

            drawModelPrims(spec.prims, textMeasurer, left, top, bw, bh)

            // Subtle outline stroke around the fitted body
            val corner = CornerRadius(minOf(4.dp.toPx(), minDim * 0.12f))
            drawRoundRect(
                color = Color(0x5578909C),
                topLeft = Offset(left, top),
                size = Size(bw, bh),
                cornerRadius = corner,
                style = Stroke(0.8.dp.toPx())
            )

            // Existing pin dots rendered on top
            val dotR = (if (spec.dots.size > 14) 1.1.dp else 1.8.dp).toPx()
            for (d in spec.dots) {
                drawCircle(roleColor(d.role), dotR, Offset(left + bw * d.fx, top + bh * d.fy))
            }
        }
    }
}
