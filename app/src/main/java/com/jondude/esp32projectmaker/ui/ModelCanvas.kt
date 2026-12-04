package com.jondude.esp32projectmaker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * Shared Compose interpreter for [DrawPrim] model specs, used by both
 * [Workbench] (boards and parts) and [Thumbnails] (selector previews).
 */
@Composable
fun ModelBody(prims: List<DrawPrim>, modifier: Modifier = Modifier) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = modifier) {
        drawModelPrims(prims, textMeasurer)
    }
}

/**
 * Renders [prims] in fraction space mapped onto the target rectangle
 * ([left], [top], [width], [height]) in px, clipped to that rectangle.
 */
internal fun DrawScope.drawModelPrims(
    prims: List<DrawPrim>,
    textMeasurer: TextMeasurer,
    left: Float = 0f,
    top: Float = 0f,
    width: Float = size.width,
    height: Float = size.height
) {
    if (width <= 0f || height <= 0f) return
    val minDim = minOf(width, height)

    clipRect(left, top, left + width, top + height) {
        for (p in prims) {
            when (p) {
                is DrawPrim.RRect -> {
                    val rx = left + width * p.fx
                    val ry = top + height * p.fy
                    val rw = width * p.fw
                    val rh = height * p.fh
                    val cr = CornerRadius(p.corner * minOf(rw, rh))
                    if ((p.fill ushr 24) != 0L) {
                        drawRoundRect(Color(p.fill), Offset(rx, ry), Size(rw, rh), cr)
                    }
                    p.stroke?.let { s ->
                        if ((s ushr 24) != 0L) {
                            val sw = maxOf(0.8f, p.strokeWidthFrac * minDim)
                            drawRoundRect(Color(s), Offset(rx, ry), Size(rw, rh), cr, style = Stroke(sw))
                        }
                    }
                }

                is DrawPrim.Circ -> {
                    val cx = left + width * p.fcx
                    val cy = top + height * p.fcy
                    val r = p.fr * minDim
                    if ((p.fill ushr 24) != 0L) {
                        drawCircle(Color(p.fill), radius = r, center = Offset(cx, cy))
                    }
                    p.stroke?.let { s ->
                        if ((s ushr 24) != 0L) {
                            val sw = maxOf(0.8f, 0.015f * minDim)
                            drawCircle(Color(s), radius = r, center = Offset(cx, cy), style = Stroke(sw))
                        }
                    }
                }

                is DrawPrim.LineP -> {
                    drawLine(
                        color = Color(p.color),
                        start = Offset(left + width * p.fx1, top + height * p.fy1),
                        end = Offset(left + width * p.fx2, top + height * p.fy2),
                        strokeWidth = maxOf(0.8f, p.widthFrac * minDim),
                        cap = StrokeCap.Round
                    )
                }

                is DrawPrim.PolyP -> {
                    if (p.points.size >= 3) {
                        val path = Path().apply {
                            val first = p.points.first()
                            moveTo(left + width * first.first, top + height * first.second)
                            for (i in 1 until p.points.size) {
                                val pt = p.points[i]
                                lineTo(left + width * pt.first, top + height * pt.second)
                            }
                            close()
                        }
                        drawPath(path, Color(p.fill))
                    }
                }

                is DrawPrim.TextP -> {
                    val pxSize = p.sizeFrac * height
                    if (pxSize >= 2f && p.text.isNotEmpty()) {
                        val style = TextStyle(
                            color = Color(p.color),
                            fontSize = pxSize.toSp(),
                            fontWeight = if (p.bold) FontWeight.Bold else FontWeight.Normal
                        )
                        val measured = textMeasurer.measure(
                            text = p.text,
                            style = style,
                            maxLines = 1,
                            softWrap = false
                        )
                        val anchorX = left + width * p.fx
                        val anchorY = top + height * p.fy
                        val tx = when (p.align) {
                            Align.LEFT -> anchorX
                            Align.CENTER -> anchorX - measured.size.width / 2f
                            Align.RIGHT -> anchorX - measured.size.width
                        }
                        val ty = anchorY - measured.size.height / 2f
                        drawText(measured, topLeft = Offset(tx, ty))
                    }
                }
            }
        }
    }
}
