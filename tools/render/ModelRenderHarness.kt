package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.DetailKind
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.MosaicoProject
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
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.ui.Align
import com.jondude.esp32projectmaker.ui.BenchGeometry
import com.jondude.esp32projectmaker.ui.DrawPrim
import com.jondude.esp32projectmaker.ui.Pt
import com.jondude.esp32projectmaker.ui.benchRects
import com.jondude.esp32projectmaker.ui.boardModelSpec
import com.jondude.esp32projectmaker.ui.partDrawOrder
import com.jondude.esp32projectmaker.ui.partModelSpec
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.geom.QuadCurve2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Host-side AWT evidence renderer (NOT a JUnit @Test — zero test-count impact).
 * Renders visual evidence PNGs directly from the pure-Kotlin model specs,
 * appearance metadata, bench geometry, and shipped projects with no Compose or
 * Android dependencies.
 */
object ModelRenderHarness {

    private val BG_SHEET = argbColor(0xFFFAF6EF)
    private val CARD_BG = argbColor(0xFFFDFBF7)
    private val CARD_BORDER = argbColor(0xFFE2DACE)
    private val INK_DARK = argbColor(0xFF2B2620)
    private val INK_MUTED = argbColor(0xFF6B6257)
    private val BENCH_MAT = argbColor(0xFFC9C2B2)
    private val PIN_RIM = argbColor(0xFFECEFF1)
    private val DUPONT_TIP = argbColor(0xFFC0C6CC)

    @JvmStatic
    fun main(args: Array<String>) {
        val outDir = File(args.firstOrNull() ?: "evidence")
        outDir.mkdirs()

        val contactFile = File(outDir, "contact-sheet.png")
        val demoFile = File(outDir, "bench-demo.png")
        val mosaicoFile = File(outDir, "bench-mosaico.png")

        renderContactSheet(contactFile)
        renderBench(DemoProject.create(), demoFile)
        renderBench(MosaicoProject.create(), mosaicoFile)

        println("Rendered Phase 5 visual evidence:")
        for (f in listOf(contactFile, demoFile, mosaicoFile)) {
            println("  ${f.path} (${f.length()} bytes)")
        }
    }

    // ---------------------------------------------------------------- Contact Sheet

    private fun renderContactSheet(outFile: File) {
        val margin = 48
        val gap = 16

        // Parts: 6 columns x 300x190 px cells
        val partCols = 6
        val partCellW = 300
        val partCellH = 190
        val partRows = ceil(ALL_PARTS.size.toDouble() / partCols).toInt()

        // Boards: 5 columns x 300x380 px cells (centered within sheet width)
        val boardCols = 5
        val boardCellW = 300
        val boardCellH = 380
        val boardRows = ceil(ALL_BOARDS.size.toDouble() / boardCols).toInt()

        val partsGridW = partCols * partCellW + (partCols - 1) * gap
        val boardsGridW = boardCols * boardCellW + (boardCols - 1) * gap
        val contentW = maxOf(partsGridW, boardsGridW)
        val imgW = contentW + margin * 2

        val headerH = 84
        val sectionTitleH = 36
        val sectionGap = 36

        val boardsGridH = boardRows * boardCellH + (boardRows - 1) * gap
        val partsGridH = partRows * partCellH + (partRows - 1) * gap
        val imgH = margin + headerH + sectionTitleH + boardsGridH + sectionGap + sectionTitleH + partsGridH + margin

        val img = BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        configureHints(g)

        // Warm off-white background
        g.color = BG_SHEET
        g.fillRect(0, 0, imgW, imgH)

        // Title header
        var y = margin
        g.font = Font("SansSerif", Font.BOLD, 30)
        g.color = INK_DARK
        g.drawString("ESP32 Project Maker — Phase 5 models", margin, y + 30)

        g.font = Font("SansSerif", Font.PLAIN, 14)
        g.color = INK_MUTED
        g.drawString(
            "${ALL_BOARDS.size} boards · ${ALL_PARTS.size} parts · aspect-preserving gallery (bench dp sizes noted below each model)",
            margin,
            y + 56
        )
        g.color = CARD_BORDER
        g.stroke = BasicStroke(1.2f)
        g.draw(Line2D.Float(margin.toFloat(), (y + 70).toFloat(), (imgW - margin).toFloat(), (y + 70).toFloat()))
        y += headerH

        // BOARDS section
        g.font = Font("SansSerif", Font.BOLD, 16)
        g.color = INK_DARK
        g.drawString("BOARDS (${ALL_BOARDS.size})", margin, y + 22)
        y += sectionTitleH

        val boardsStartX = margin + (contentW - boardsGridW) / 2
        ALL_BOARDS.forEachIndexed { idx, board ->
            val col = idx % boardCols
            val row = idx / boardCols
            val cx = boardsStartX + col * (boardCellW + gap)
            val cy = y + row * (boardCellH + gap)
            drawBoardGalleryCell(g, board, cx.toFloat(), cy.toFloat(), boardCellW.toFloat(), boardCellH.toFloat())
        }
        y += boardsGridH + sectionGap

        // PARTS section
        g.font = Font("SansSerif", Font.BOLD, 16)
        g.color = INK_DARK
        g.drawString("PARTS (${ALL_PARTS.size})", margin, y + 22)
        y += sectionTitleH

        val partsStartX = margin + (contentW - partsGridW) / 2
        ALL_PARTS.forEachIndexed { idx, part ->
            val col = idx % partCols
            val row = idx / partCols
            val cx = partsStartX + col * (partCellW + gap)
            val cy = y + row * (partCellH + gap)
            drawPartGalleryCell(g, part, cx.toFloat(), cy.toFloat(), partCellW.toFloat(), partCellH.toFloat())
        }

        g.dispose()
        ImageIO.write(img, "PNG", outFile)
    }

    private fun drawBoardGalleryCell(
        g: Graphics2D,
        board: BoardDef,
        cx: Float,
        cy: Float,
        cellW: Float,
        cellH: Float
    ) {
        // Cell card
        val card = RoundRectangle2D.Float(cx, cy, cellW, cellH, 12f, 12f)
        g.color = CARD_BG
        g.fill(card)
        g.color = CARD_BORDER
        g.stroke = BasicStroke(1f)
        g.draw(card)

        val padX = 24f
        val padTop = 16f
        val labelBlockH = 48f
        val boxW = cellW - padX * 2f
        val boxH = cellH - padTop - labelBlockH

        val (bw, bh) = BenchGeometry.boardSize(board)
        val s = minOf(boxW / bw, boxH / bh)
        val drawW = bw * s
        val drawH = bh * s
        val drawX = cx + (cellW - drawW) / 2f
        val drawY = cy + padTop + (boxH - drawH) / 2f

        // Soft shadow + board model prims
        val cornerPx = maxOf(4f, 0.06f * minOf(drawW, drawH))
        drawSoftShadow(g, drawX, drawY, drawW, drawH, cornerPx, spread = 1f)
        drawPrims(g, boardModelSpec(board), drawX, drawY, drawW, drawH)

        // Pin dots along board edges
        for (pin in board.pins) {
            val pos = BenchGeometry.boardPinPos(board, pin, 0f, 0f)
            drawPinDot(g, drawX + pos.x * s, drawY + pos.y * s, 3f, roleColor(pin.role))
        }

        // Caption under model
        val centerX = cx + cellW / 2f
        val nameY = cy + cellH - 28f
        drawCenteredText(g, board.name, centerX, nameY, Font("SansSerif", Font.BOLD, 12), INK_DARK)
        drawCenteredText(
            g,
            "${board.chip} · ${bw.roundToInt()}×${bh.roundToInt()} dp",
            centerX,
            cy + cellH - 12f,
            Font("SansSerif", Font.PLAIN, 10),
            INK_MUTED
        )
    }

    private fun drawPartGalleryCell(
        g: Graphics2D,
        part: PartDef,
        cx: Float,
        cy: Float,
        cellW: Float,
        cellH: Float
    ) {
        val card = RoundRectangle2D.Float(cx, cy, cellW, cellH, 10f, 10f)
        g.color = CARD_BG
        g.fill(card)
        g.color = CARD_BORDER
        g.stroke = BasicStroke(1f)
        g.draw(card)

        val padX = 20f
        val padTop = 14f
        val labelBlockH = 44f
        val boxW = cellW - padX * 2f
        val boxH = cellH - padTop - labelBlockH

        val (pw, ph) = BenchGeometry.partSize(part)
        val s = minOf(boxW / pw, boxH / ph)
        val drawW = pw * s
        val drawH = ph * s
        val drawX = cx + (cellW - drawW) / 2f
        val drawY = cy + padTop + (boxH - drawH) / 2f

        val appearance = appearanceFor(part)
        val cornerPx = maxOf(3f, 0.06f * minOf(drawW, drawH))
        if (appearance.detail != DetailKind.LED_DOME &&
            appearance.detail != DetailKind.BUZZER &&
            appearance.detail != DetailKind.RESISTOR &&
            appearance.detail != DetailKind.DIODE &&
            appearance.detail != DetailKind.REED_SWITCH &&
            appearance.detail != DetailKind.TRANSISTOR &&
            appearance.detail != DetailKind.CABLE
        ) {
            drawSoftShadow(g, drawX, drawY, drawW, drawH, cornerPx, spread = 0.8f)
        }

        drawPrims(g, partModelSpec(part), drawX, drawY, drawW, drawH)

        // Pin dots at BenchGeometry.partPinPos fractions in role colours
        for (pin in part.pins) {
            val pos = BenchGeometry.partPinPos(part, pin, 0f, 0f)
            drawPinDot(g, drawX + pos.x * s, drawY + pos.y * s, 3f, roleColor(pin.role))
        }

        val centerX = cx + cellW / 2f
        drawCenteredText(g, part.name, centerX, cy + cellH - 24f, Font("SansSerif", Font.BOLD, 11), INK_DARK)
        drawCenteredText(
            g,
            "${pw.roundToInt()}×${ph.roundToInt()} dp · ${part.category}",
            centerX,
            cy + cellH - 10f,
            Font("SansSerif", Font.PLAIN, 10),
            INK_MUTED
        )
    }

    // ---------------------------------------------------------------- Full Bench Render

    private fun renderBench(project: Project, outFile: File) {
        val board = boardById(project.boardId)
        val rects = benchRects(project)

        var minX = rects.minOf { it.x }
        var minY = rects.minOf { it.y }
        var maxX = rects.maxOf { it.x + it.w }
        var maxY = rects.maxOf { it.y + it.h }

        // Include wire curve apexes so drooping wires are never clipped at the edges.
        for (w in project.wires) {
            val a = pinWorldPos(project, board, w.from) ?: continue
            val b = pinWorldPos(project, board, w.to) ?: continue
            val c = wireControl(a, b)
            // Quadratic bezier midpoint at t=0.5 is 0.25*a + 0.5*c + 0.25*b
            val midY = 0.25f * a.y + 0.5f * c.y + 0.25f * b.y
            val midX = 0.25f * a.x + 0.5f * c.x + 0.25f * b.x
            minX = minOf(minX, a.x, b.x, midX)
            maxX = maxOf(maxX, a.x, b.x, midX)
            minY = minOf(minY, a.y, b.y, midY)
            maxY = maxOf(maxY, a.y, b.y, midY)
        }

        val canvasW = 1800
        val marginPx = 60f
        val captionH = 44
        val worldW = (maxX - minX).coerceAtLeast(1f)
        val worldH = (maxY - minY).coerceAtLeast(1f)
        val scale = (canvasW - marginPx * 2f) / worldW
        val benchAreaH = (worldH * scale + marginPx * 2f).roundToInt()
        val canvasH = benchAreaH + captionH

        val originX = marginPx - minX * scale
        val originY = marginPx - minY * scale

        fun wx(x: Float) = originX + x * scale
        fun wy(y: Float) = originY + y * scale

        val img = BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        configureHints(g)

        // 1. Bench mat background + subtle centre lightening + 105 dp grid
        g.color = BENCH_MAT
        g.fillRect(0, 0, canvasW, benchAreaH)

        val glowRadius = maxOf(canvasW, benchAreaH) * 0.55f
        val glow = RadialGradientPaint(
            Point2D.Float(canvasW / 2f, benchAreaH / 2f),
            glowRadius,
            floatArrayOf(0f, 1f),
            arrayOf(argbColor(0x14FFFFFF), argbColor(0x00FFFFFF))
        )
        val savedPaint = g.paint
        g.paint = glow
        g.fillRect(0, 0, canvasW, benchAreaH)
        g.paint = savedPaint

        val gridStep = 105f
        val startIx = floor((minX - marginPx / scale) / gridStep).toInt()
        val endIx = ceil((maxX + marginPx / scale) / gridStep).toInt()
        g.stroke = BasicStroke(1f)
        for (ix in startIx..endIx) {
            val px = wx(ix * gridStep)
            if (px in 0f..canvasW.toFloat()) {
                g.color = if (ix % 5 == 0) argbColor(0x1E000000) else argbColor(0x12000000)
                g.draw(Line2D.Float(px, 0f, px, benchAreaH.toFloat()))
            }
        }
        val startIy = floor((minY - marginPx / scale) / gridStep).toInt()
        val endIy = ceil((maxY + marginPx / scale) / gridStep).toInt()
        for (iy in startIy..endIy) {
            val py = wy(iy * gridStep)
            if (py in 0f..benchAreaH.toFloat()) {
                g.color = if (iy % 5 == 0) argbColor(0x1E000000) else argbColor(0x12000000)
                g.draw(Line2D.Float(0f, py, canvasW.toFloat(), py))
            }
        }

        // Partition parts in DemoProject/Workbench draw order: breadboards first, then board, then other parts.
        val ordered = partDrawOrder(project.parts, selectedId = null)
        val benchParts = ordered.filter { partById(it.partId)?.category == "Bench" }
        val foregroundParts = ordered.filter { partById(it.partId)?.category != "Bench" }

        // 2. Breadboards (back layer)
        for (placed in benchParts) {
            val def = partById(placed.partId) ?: continue
            drawBenchPart(g, def, wx(placed.x), wy(placed.y), scale)
        }

        // 3. Main board
        drawBenchBoard(g, board, wx(project.boardX), wy(project.boardY), scale)

        // 4. Foreground parts
        for (placed in foregroundParts) {
            val def = partById(placed.partId) ?: continue
            drawBenchPart(g, def, wx(placed.x), wy(placed.y), scale)
        }

        // 5. Wires (shadow pass, core bezier, Dupont ends + silver tips)
        for (w in project.wires) {
            val aWorld = pinWorldPos(project, board, w.from) ?: continue
            val bWorld = pinWorldPos(project, board, w.to) ?: continue
            val cWorld = wireControl(aWorld, bWorld)

            val ax = wx(aWorld.x)
            val ay = wy(aWorld.y)
            val cx = wx(cWorld.x)
            val cy = wy(cWorld.y)
            val bx = wx(bWorld.x)
            val by = wy(bWorld.y)

            val coreWidth = 4.5f * scale
            val curve = QuadCurve2D.Float(ax, ay, cx, cy, bx, by)

            // Shadow pass
            val shadowTx = g.transform
            g.translate((2.5f * scale).toDouble(), (3.5f * scale).toDouble())
            g.color = argbColor(0x4D000000)
            g.stroke = BasicStroke(coreWidth + 1.5f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(curve)
            g.transform = shadowTx

            // Core pass
            val wireColor = hexColor(w.color)
            g.color = wireColor
            g.stroke = BasicStroke(coreWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(curve)

            // Dupont ends at both pins
            val housingColor = Color(
                (wireColor.red * 0.75f).roundToInt().coerceIn(0, 255),
                (wireColor.green * 0.75f).roundToInt().coerceIn(0, 255),
                (wireColor.blue * 0.75f).roundToInt().coerceIn(0, 255),
                255
            )
            drawDupontEnd(g, ax, ay, cx, cy, scale, housingColor)
            drawDupontEnd(g, bx, by, cx, cy, scale, housingColor)
        }

        // 6. Caption footer bar
        g.color = argbColor(0xFFF5F0E6)
        g.fillRect(0, benchAreaH, canvasW, captionH)
        g.color = argbColor(0xFFBDB4A2)
        g.stroke = BasicStroke(1f)
        g.draw(Line2D.Float(0f, benchAreaH.toFloat(), canvasW.toFloat(), benchAreaH.toFloat()))

        g.font = Font("SansSerif", Font.BOLD, 14)
        g.color = INK_DARK
        val caption = "${project.name} — Phase 5 bench render (host)"
        val fm = g.fontMetrics
        val captionY = benchAreaH + (captionH + fm.ascent - fm.descent) / 2
        g.drawString(caption, marginPx.toInt(), captionY)

        g.font = Font("SansSerif", Font.PLAIN, 12)
        g.color = INK_MUTED
        val meta = "${board.name} · ${project.parts.size} parts · ${project.wires.size} wires"
        val metaW = g.fontMetrics.stringWidth(meta)
        g.drawString(meta, canvasW - marginPx.toInt() - metaW, captionY)

        g.dispose()
        ImageIO.write(img, "PNG", outFile)
    }

    private fun drawBenchBoard(g: Graphics2D, board: BoardDef, left: Float, top: Float, scale: Float) {
        val (bw, bh) = BenchGeometry.boardSize(board)
        val w = bw * scale
        val h = bh * scale
        val cornerPx = 10f * scale

        // Soft shadow
        drawSoftShadow(g, left, top, w, h, cornerPx, spread = 1.1f)

        // Board model prims
        drawPrims(g, boardModelSpec(board), left, top, w, h)

        // Subtle PCB outer border
        g.color = argbColor(0x33000000)
        g.stroke = BasicStroke(maxOf(1f, scale))
        g.draw(RoundRectangle2D.Float(left, top, w, h, cornerPx * 2f, cornerPx * 2f))

        // Board pin dots + silkscreen labels
        val appearance = boardAppearance(board)
        val silkColor = argbColor(appearance.tertiary)
        val isDarkSilk = argbLuminance(appearance.tertiary) < 0.5f
        val warningColor = if (isDarkSilk) argbColor(0xFF9C5700) else argbColor(0xFFFFCC80)
        val pinRadius = maxOf(4f, 4.5f * scale)
        val labelFont = Font("SansSerif", Font.PLAIN, maxOf(8, (9f * scale).roundToInt()))
        g.font = labelFont
        val fm = g.fontMetrics

        for (pin in board.pins) {
            val pos = BenchGeometry.boardPinPos(board, pin, 0f, 0f)
            val px = left + pos.x * scale
            val py = top + pos.y * scale
            drawPinDot(g, px, py, pinRadius, roleColor(pin.role))

            val text = pin.label
            val textW = fm.stringWidth(text)
            val ty = py + (fm.ascent - fm.descent) / 2f
            g.color = if (pin.strapping) warningColor else silkColor
            when (pin.side) {
                PinSide.LEFT -> g.drawString(text, px + pinRadius + 5f * scale, ty)
                PinSide.RIGHT -> g.drawString(text, px - pinRadius - 5f * scale - textW, ty)
                PinSide.TOP -> g.drawString(text, px - textW / 2f, py + pinRadius + fm.ascent + 2f)
                PinSide.BOTTOM -> g.drawString(text, px - textW / 2f, py - pinRadius - 3f)
            }
        }
    }

    private fun drawBenchPart(g: Graphics2D, def: PartDef, left: Float, top: Float, scale: Float) {
        val (pw, ph) = BenchGeometry.partSize(def)
        val w = pw * scale
        val h = ph * scale
        val appearance = appearanceFor(def)
        val isBreadboard = appearance.detail == DetailKind.BREADBOARD
        val cornerPx = 6f * scale

        // Soft shadow (flatter for breadboard)
        drawSoftShadow(g, left, top, w, h, cornerPx, spread = if (isBreadboard) 0.5f else 1.0f)

        // Part model prims
        drawPrims(g, partModelSpec(def), left, top, w, h)

        // Subtle outer border matching Workbench PartView
        g.color = argbColor(0x40000000)
        g.stroke = BasicStroke(maxOf(0.8f, scale))
        g.draw(RoundRectangle2D.Float(left, top, w, h, cornerPx * 2f, cornerPx * 2f))

        // Part name at top center (contrast-aware, mirroring Workbench)
        val isLightFill = argbLuminance(appearance.fill) > 0.6f
        val nameColor = if (isLightFill) INK_DARK else Color.WHITE
        val pinLabelColor = if (isLightFill) INK_DARK else PIN_RIM
        val nameFontSize = maxOf(8, (9f * scale).roundToInt())
        g.font = Font("SansSerif", Font.BOLD, nameFontSize)
        val nfm = g.fontMetrics
        val nameText = def.name
        if (nfm.stringWidth(nameText) <= w + 24f) {
            g.color = nameColor
            g.drawString(nameText, left + (w - nfm.stringWidth(nameText)) / 2f, top + nfm.ascent + 2f * scale)
        }

        // Part pins + subtle pin labels
        val pinRadius = maxOf(3.5f, 4.2f * scale)
        val pinFont = Font("SansSerif", Font.PLAIN, maxOf(7, (7.5f * scale).roundToInt()))
        g.font = pinFont
        val pfm = g.fontMetrics

        for (pin in def.pins) {
            val pos = BenchGeometry.partPinPos(def, pin, 0f, 0f)
            val px = left + pos.x * scale
            val py = top + pos.y * scale
            drawPinDot(g, px, py, pinRadius, roleColor(pin.role))

            val lw = pfm.stringWidth(pin.label)
            g.color = pinLabelColor
            when (pin.side) {
                PinSide.BOTTOM -> g.drawString(pin.label, px - lw / 2f, py - pinRadius - 3f * scale)
                PinSide.TOP -> g.drawString(pin.label, px - lw / 2f, py + pinRadius + pfm.ascent + 2f * scale)
                PinSide.LEFT -> g.drawString(pin.label, px + pinRadius + 4f * scale, py + (pfm.ascent - pfm.descent) / 2f)
                PinSide.RIGHT -> g.drawString(pin.label, px - pinRadius - 4f * scale - lw, py + (pfm.ascent - pfm.descent) / 2f)
            }
        }
    }

    // ---------------------------------------------------------------- DrawPrim AWT Interpreter

    private fun drawPrims(
        g: Graphics2D,
        prims: List<DrawPrim>,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        if (width <= 0f || height <= 0f) return
        val minDim = minOf(width, height)
        val savedClip = g.clip
        g.clip(Rectangle2D.Float(left, top, width, height))

        for (p in prims) {
            when (p) {
                is DrawPrim.RRect -> {
                    val rx = left + width * p.fx
                    val ry = top + height * p.fy
                    val rw = width * p.fw
                    val rh = height * p.fh
                    val cr = p.corner * minOf(rw, rh)
                    val arc = cr * 2f
                    val shape = RoundRectangle2D.Float(rx, ry, rw, rh, arc, arc)
                    if ((p.fill ushr 24) != 0L) {
                        g.color = argbColor(p.fill)
                        g.fill(shape)
                    }
                    p.stroke?.let { s ->
                        if ((s ushr 24) != 0L) {
                            val sw = maxOf(0.8f, p.strokeWidthFrac * minDim)
                            g.color = argbColor(s)
                            g.stroke = BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                            g.draw(shape)
                        }
                    }
                }

                is DrawPrim.Circ -> {
                    val cx = left + width * p.fcx
                    val cy = top + height * p.fcy
                    val r = p.fr * minDim
                    val shape = Ellipse2D.Float(cx - r, cy - r, r * 2f, r * 2f)
                    if ((p.fill ushr 24) != 0L) {
                        g.color = argbColor(p.fill)
                        g.fill(shape)
                    }
                    p.stroke?.let { s ->
                        if ((s ushr 24) != 0L) {
                            val sw = maxOf(0.8f, 0.015f * minDim)
                            g.color = argbColor(s)
                            g.stroke = BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                            g.draw(shape)
                        }
                    }
                }

                is DrawPrim.LineP -> {
                    val sw = maxOf(0.8f, p.widthFrac * minDim)
                    g.color = argbColor(p.color)
                    g.stroke = BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                    g.draw(
                        Line2D.Float(
                            left + width * p.fx1,
                            top + height * p.fy1,
                            left + width * p.fx2,
                            top + height * p.fy2
                        )
                    )
                }

                is DrawPrim.PolyP -> {
                    if (p.points.size >= 3) {
                        val path = Path2D.Float()
                        val first = p.points.first()
                        path.moveTo(left + width * first.first, top + height * first.second)
                        for (i in 1 until p.points.size) {
                            val pt = p.points[i]
                            path.lineTo(left + width * pt.first, top + height * pt.second)
                        }
                        path.closePath()
                        g.color = argbColor(p.fill)
                        g.fill(path)
                    }
                }

                is DrawPrim.TextP -> {
                    val pxSize = p.sizeFrac * height
                    if (pxSize >= 2f && p.text.isNotEmpty()) {
                        val style = if (p.bold) Font.BOLD else Font.PLAIN
                        g.font = Font("SansSerif", style, 12).deriveFont(pxSize)
                        val fm = g.fontMetrics
                        val anchorX = left + width * p.fx
                        val anchorY = top + height * p.fy
                        val tw = fm.stringWidth(p.text)
                        val tx = when (p.align) {
                            Align.LEFT -> anchorX
                            Align.CENTER -> anchorX - tw / 2f
                            Align.RIGHT -> anchorX - tw
                        }
                        val ty = anchorY + (fm.ascent - fm.descent) / 2f
                        g.color = argbColor(p.color)
                        g.drawString(p.text, tx, ty)
                    }
                }
            }
        }

        g.clip = savedClip
    }

    // ---------------------------------------------------------------- Helpers

    private fun drawSoftShadow(
        g: Graphics2D,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        cornerRadius: Float,
        spread: Float = 1f
    ) {
        val layers = arrayOf(
            Triple(2.5f * spread, 3.5f * spread, 0x26),
            Triple(4.0f * spread, 6.0f * spread, 0x1A),
            Triple(6.0f * spread, 8.5f * spread, 0x10)
        )
        for ((dx, dy, alpha) in layers) {
            val expand = dx * 0.25f
            val arc = (cornerRadius + expand) * 2f
            g.color = Color(0, 0, 0, alpha)
            g.fill(
                RoundRectangle2D.Float(
                    x + dx - expand,
                    y + dy - expand,
                    w + expand * 2f,
                    h + expand * 2f,
                    arc,
                    arc
                )
            )
        }
    }

    private fun drawPinDot(g: Graphics2D, cx: Float, cy: Float, r: Float, fill: Color) {
        val dot = Ellipse2D.Float(cx - r, cy - r, r * 2f, r * 2f)
        g.color = fill
        g.fill(dot)
        g.color = PIN_RIM
        g.stroke = BasicStroke(maxOf(0.9f, r * 0.25f))
        g.draw(dot)
    }

    private fun drawDupontEnd(
        g: Graphics2D,
        endX: Float,
        endY: Float,
        towardsX: Float,
        towardsY: Float,
        scale: Float,
        housingColor: Color
    ) {
        val dx = towardsX - endX
        val dy = towardsY - endY
        val len = sqrt(dx * dx + dy * dy)
        if (len > 0.001f) {
            val ux = dx / len
            val uy = dy / len
            val cx = endX + ux * 3f * scale
            val cy = endY + uy * 3f * scale
            val rad = atan2(uy.toDouble(), ux.toDouble())
            val saved: AffineTransform = g.transform
            g.translate(cx.toDouble(), cy.toDouble())
            g.rotate(rad)
            val w = 10f * scale
            val h = 6f * scale
            val arc = 3f * scale
            g.color = housingColor
            g.fill(RoundRectangle2D.Float(-w / 2f, -h / 2f, w, h, arc, arc))
            g.transform = saved
        }
        val tipSize = 2.6f * scale
        g.color = DUPONT_TIP
        g.fill(Rectangle2D.Float(endX - tipSize / 2f, endY - tipSize / 2f, tipSize, tipSize))
    }

    private fun pinWorldPos(project: Project, board: BoardDef, ref: PinRef): Pt? {
        if (ref.instanceId == BOARD_INSTANCE) {
            val pin = board.pin(ref.pinId) ?: return null
            return BenchGeometry.boardPinPos(board, pin, project.boardX, project.boardY)
        }
        val placed = project.parts.firstOrNull { it.instanceId == ref.instanceId } ?: return null
        val def = partById(placed.partId) ?: return null
        val pin = def.pin(ref.pinId) ?: return null
        return BenchGeometry.partPinPos(def, pin, placed.x, placed.y)
    }

    private fun wireControl(a: Pt, b: Pt): Pt {
        val dist = sqrt((b.x - a.x) * (b.x - a.x) + (b.y - a.y) * (b.y - a.y))
        return Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f + dist * 0.12f + 8f)
    }

    private fun drawCenteredText(
        g: Graphics2D,
        text: String,
        cx: Float,
        baselineY: Float,
        font: Font,
        color: Color
    ) {
        g.font = font
        g.color = color
        val w = g.fontMetrics.stringWidth(text)
        g.drawString(text, cx - w / 2f, baselineY)
    }

    private fun configureHints(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    private fun argbColor(argb: Long): Color = Color(argb.toInt(), true)

    private fun hexColor(hex: String): Color =
        argbColor(0xFF000000L or hex.removePrefix("#").toLong(16))

    private fun argbLuminance(argb: Long): Float {
        val r = ((argb ushr 16) and 0xFFL) / 255f
        val g = ((argb ushr 8) and 0xFFL) / 255f
        val b = (argb and 0xFFL) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /** Local mirror of the 7-colour pin role map (without importing Compose Workbench). */
    private fun roleColor(role: PinRole): Color = when (role) {
        PinRole.POWER_OUT -> argbColor(0xFFD32F2F)
        PinRole.POWER_IN -> argbColor(0xFFEF6C00)
        PinRole.GROUND -> argbColor(0xFF212121)
        PinRole.INPUT -> argbColor(0xFF1E88E5)
        PinRole.OUTPUT -> argbColor(0xFF43A047)
        PinRole.IO -> argbColor(0xFF757575)
        PinRole.PASSIVE -> argbColor(0xFF8D6E63)
    }
}
