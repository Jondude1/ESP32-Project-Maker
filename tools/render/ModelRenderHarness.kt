package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.DetailKind
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.FletcherProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.data.appearanceFor
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.model.AssemblySpec
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardDef
import com.jondude.esp32projectmaker.model.PartDef
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PinRole
import com.jondude.esp32projectmaker.model.PinSide
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.activeBenchProject
import com.jondude.esp32projectmaker.ui.Align
import com.jondude.esp32projectmaker.ui.BenchGeometry
import com.jondude.esp32projectmaker.ui.DrawPrim
import com.jondude.esp32projectmaker.ui.Pt
import com.jondude.esp32projectmaker.ui.benchRects
import com.jondude.esp32projectmaker.ui.boardModelSpec
import com.jondude.esp32projectmaker.ui.computeArmPoses
import com.jondude.esp32projectmaker.ui.partDrawOrder
import com.jondude.esp32projectmaker.ui.partModelSpec
import com.jondude.esp32projectmaker.ui.yawDialDeg
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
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
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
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
        val fletcherBenchFile = File(outDir, "bench-fletcher.png")
        val fletcherProjectFile = File(outDir, "project-fletcher.png")

        val fletcher = FletcherProject.create()
        val fletcherBody = fletcher.activeBenchProject(FletcherProject.BODY_BENCH)

        renderContactSheet(contactFile)
        renderBench(fletcherBody, fletcherBenchFile, label = "${fletcher.name} (Body bench)")
        renderProjectViewFletcher(FletcherProject.ASSEMBLY, fletcherProjectFile)

        println("Rendered Phase 6 visual evidence:")
        for (f in listOf(contactFile, fletcherBenchFile, fletcherProjectFile)) {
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
        g.drawString("ESP32 Project Maker — Phase 6 models", margin, y + 30)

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
            appearance.detail != DetailKind.MIC_MODULE &&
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

    private fun renderBench(project: Project, outFile: File, label: String = project.name) {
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
        val caption = "$label — Phase 6 bench render (host)"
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

    // ---------------------------------------------------------------- Project View Render (Fletcher ALERT + overlays)

    private fun renderProjectViewFletcher(spec: AssemblySpec, outFile: File) {
        // ALERT pose from FletcherScript.BODY: [base=90, shoulder=100, elbow=80, wrist=110, roll=90], eye=AWAKE (0,40,0)
        val alertAngles = mapOf(
            "servo-base" to 90.0,
            "servo-shoulder" to 100.0,
            "servo-elbow" to 80.0,
            "servo-wrist" to 110.0,
            "servo-roll" to 90.0
        )
        val eyeRgb = 0x002800 // AWAKE = (0, 40, 0)
        val poses = computeArmPoses(spec, alertAngles)
        val byId = poses.associateBy { it.jointId }
        val yawDeg = yawDialDeg(spec, alertAngles) ?: 0.0

        val imgW = 1440
        val imgH = 980
        val pad = 32f
        val headerH = 74f
        val footerH = 44f
        val primary = argbColor(0xFF00696D)
        val primaryDark = argbColor(0xFF00494C)
        val primaryHi = argbColor(0xFF3A969A)
        val surface = argbColor(0xFFFFFBF2)
        val surfaceVariant = argbColor(0xFFEFE8D8)
        val outline = argbColor(0xFFD8CFBB)
        val metalRim = argbColor(0xFFCFD6DC)
        val metalDark = argbColor(0xFF3A4149)

        val img = BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        configureHints(g)

        // Warm paper background
        g.color = BG_SHEET
        g.fillRect(0, 0, imgW, imgH)

        // Header strip
        g.color = surface
        g.fillRect(0, 0, imgW, headerH.toInt())
        g.color = outline
        g.stroke = BasicStroke(1.2f)
        g.draw(Line2D.Float(0f, headerH, imgW.toFloat(), headerH))

        g.font = Font("SansSerif", Font.BOLD, 22)
        g.color = INK_DARK
        g.drawString("Fletcher — robot arm (Advanced Build)", pad.toInt(), 32)
        g.font = Font("SansSerif", Font.PLAIN, 13)
        g.color = INK_MUTED
        g.drawString("Project view · Body — ESP32-S3 · ALERT pose with live sensor & joint overlays", pad.toInt(), 54)

        // Segmented Bench / Project view pill in top right
        val segW = 224f; val segH = 34f
        val segX = imgW - pad - segW; val segY = 20f
        g.color = surfaceVariant
        g.fill(RoundRectangle2D.Float(segX, segY, segW, segH, 14f, 14f))
        g.color = outline
        g.draw(RoundRectangle2D.Float(segX, segY, segW, segH, 14f, 14f))
        g.color = primary
        g.fill(RoundRectangle2D.Float(segX + segW * 0.44f, segY + 3f, segW * 0.54f, segH - 6f, 11f, 11f))
        drawCenteredText(g, "Bench", segX + segW * 0.22f, segY + 22f, Font("SansSerif", Font.BOLD, 12), INK_MUTED)
        drawCenteredText(g, "Project view", segX + segW * 0.71f, segY + 22f, Font("SansSerif", Font.BOLD, 12), Color.WHITE)

        // Main row: Arm side view canvas + Yaw dial card
        val topY = headerH + 22f
        val dialCardW = 248f
        val cardGap = 20f
        val armX = pad
        val armY = topY
        val armW = imgW - pad * 2f - dialCardW - cardGap
        val armH = 560f

        val armShape = RoundRectangle2D.Float(armX, armY, armW, armH, 20f, 20f)
        val savedClip = g.clip
        g.clip(armShape)

        // Warm drafting mat backdrop gradient
        val savedPaint = g.paint
        g.paint = GradientPaint(armX, armY, argbColor(0xFFEBE4D4), armX, armY + armH, argbColor(0xFFDCD3BF))
        g.fill(armShape)
        g.paint = savedPaint

        val scale = armH / spec.viewScaleMm
        val ox = armX + armW * 0.34f
        val oy = armY + armH * 0.78f
        val groundY = oy + 14f * scale
        fun ptx(x: Float) = ox + x * scale
        fun pty(y: Float) = oy + y * scale

        // 25 mm / 50 mm drafting grid
        val stepPx = 25f * scale
        g.stroke = BasicStroke(1f)
        var gx = ox; var idx = 0
        while (gx <= armX + armW) {
            g.color = if (idx % 2 == 0) argbColor(0x20000000) else argbColor(0x12000000)
            g.draw(Line2D.Float(gx, armY, gx, groundY))
            gx += stepPx; idx++
        }
        gx = ox - stepPx; idx = 1
        while (gx >= armX) {
            g.color = if (idx % 2 == 0) argbColor(0x20000000) else argbColor(0x12000000)
            g.draw(Line2D.Float(gx, armY, gx, groundY))
            gx -= stepPx; idx++
        }
        var gy = groundY; idx = 0
        while (gy >= armY) {
            g.color = if (idx % 2 == 0) argbColor(0x20000000) else argbColor(0x12000000)
            g.draw(Line2D.Float(armX, gy, armX + armW, gy))
            gy -= stepPx; idx++
        }

        // Ground bench plane
        g.color = argbColor(0xFFCBBFA9)
        g.fill(Rectangle2D.Float(armX, groundY, armW, armY + armH - groundY))
        g.color = argbColor(0xFF8C8170)
        g.stroke = BasicStroke(2.2f)
        g.draw(Line2D.Float(armX, groundY, armX + armW, groundY))

        // Ground contact shadows
        val segJoints = spec.joints.filter { !it.yawAxis && it.linkLengthMm > 0f }
        val lastPose = segJoints.lastOrNull()?.let { byId[it.jointId] }
        drawRadialOval(g, ox, groundY + 3f * scale, 54f * scale, 9f * scale, argbColor(0x3D2B2620), argbColor(0x002B2620))
        if (lastPose != null) {
            val hx = ptx(lastPose.tipXMm)
            val shadowCx = (ox + hx * 1.15f) / 2.15f + 10f * scale
            drawRadialOval(g, shadowCx, groundY + 4f * scale, 72f * scale, 8f * scale, argbColor(0x262B2620), argbColor(0x002B2620))
        }

        // Base pedestal + mounting bolts + yaw collar + clevis yoke
        val baseW = 78f * scale; val baseH = 11f * scale
        g.color = argbColor(0xFF3E3A34)
        g.fill(RoundRectangle2D.Float(ox - baseW / 2f, groundY - baseH, baseW, baseH, 8f * scale, 8f * scale))
        g.color = argbColor(0xFF59534A)
        g.fill(RoundRectangle2D.Float(ox - baseW / 2f + 2f * scale, groundY - baseH + 1.5f * scale, baseW - 4f * scale, 3f * scale, 4f, 4f))
        for (bx in listOf(-30f, 30f)) {
            val bcx = ox + bx * scale; val bcy = groundY - baseH * 0.55f
            g.color = metalRim; g.fill(Ellipse2D.Float(bcx - 2.6f * scale, bcy - 2.6f * scale, 5.2f * scale, 5.2f * scale))
            g.color = metalDark; g.fill(Ellipse2D.Float(bcx - 1.2f * scale, bcy - 1.2f * scale, 2.4f * scale, 2.4f * scale))
        }
        val collarW = 46f * scale; val collarH = 7f * scale
        g.color = argbColor(0xFF282521)
        g.fill(RoundRectangle2D.Float(ox - collarW / 2f, groundY - baseH - collarH + 1f, collarW, collarH, 5f, 5f))
        g.color = primaryHi
        g.stroke = BasicStroke(2.2f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Line2D.Float(ox - collarW * 0.38f, groundY - baseH - collarH * 0.45f, ox + collarW * 0.38f, groundY - baseH - collarH * 0.45f))
        val yokeW = 28f * scale
        g.color = argbColor(0xFF33302B)
        g.fill(RoundRectangle2D.Float(ox - yokeW / 2f, oy - 6f * scale, yokeW, (groundY - baseH - collarH) - (oy - 6f * scale) + 2f, 10f, 10f))

        // Tapered arm links
        segJoints.forEachIndexed { i, j ->
            val p = byId[j.jointId] ?: return@forEachIndexed
            val rStart = when (i) { 0 -> 10.5f * scale; 1 -> 8.5f * scale; else -> 6.8f * scale }
            val rEnd = when (i) { 0 -> 8.2f * scale; 1 -> 6.6f * scale; else -> 5.6f * scale }
            drawAwtTaperedLink(
                g, ptx(p.xMm), pty(p.yMm), ptx(p.tipXMm), pty(p.tipYMm),
                rStart, rEnd, primary, primaryDark, primaryHi, argbColor(0x4500282A)
            )
        }

        // Joint hardware (collar + silver horn + 4 bolts + axle)
        segJoints.forEachIndexed { i, j ->
            val p = byId[j.jointId] ?: return@forEachIndexed
            val outerR = when (i) { 0 -> 11.5f * scale; 1 -> 9.2f * scale; else -> 7.4f * scale }
            drawAwtJointHardware(g, ptx(p.xMm), pty(p.yMm), outerR, p.directionDeg, primary, metalRim, metalDark)
        }

        // Sculpted sensor head + live glowing 12-LED eye ring + roll indicator
        if (lastPose != null) {
            val hx = ptx(lastPose.tipXMm); val hy = pty(lastPose.tipYMm)
            val rollJoint = spec.joints.firstOrNull { it.linkLengthMm <= 0f && !it.yawAxis && it.parentJointId == lastPose.jointId }
            val rollDeg = rollJoint?.let { ((alertAngles[it.servoInstanceId] ?: it.neutralServoDeg) - it.neutralServoDeg) * it.sign } ?: 0.0
            drawAwtSensorHead(g, hx, hy, lastPose.directionDeg, rollDeg, scale, eyeRgb, primary)
        }

        // Top-left LIVE POSE pill
        val pillX = armX + 16f; val pillY = armY + 16f; val pillW = 112f; val pillH = 28f
        g.color = Color(255, 251, 242, 228)
        g.fill(RoundRectangle2D.Float(pillX, pillY, pillW, pillH, 12f, 12f))
        g.color = outline
        g.stroke = BasicStroke(1.2f)
        g.draw(RoundRectangle2D.Float(pillX, pillY, pillW, pillH, 12f, 12f))
        g.color = argbColor(0xFF2E7D32)
        g.fill(Ellipse2D.Float(pillX + 11f, pillY + 9.5f, 9f, 9f))
        g.font = Font("SansSerif", Font.BOLD, 11)
        g.color = primary
        g.drawString("LIVE POSE", pillX + 27f, pillY + 18f)

        g.clip = savedClip
        g.color = outline
        g.stroke = BasicStroke(1.5f)
        g.draw(armShape)

        // Yaw dial card to the right
        val dialX = armX + armW + cardGap
        val dialY = armY
        val dialH = 280f
        val dialCard = RoundRectangle2D.Float(dialX, dialY, dialCardW, dialH, 20f, 20f)
        g.color = surface; g.fill(dialCard)
        g.color = outline; g.stroke = BasicStroke(1.5f); g.draw(dialCard)
        drawCenteredText(g, "BASE YAW", dialX + dialCardW / 2f, dialY + 28f, Font("SansSerif", Font.BOLD, 12), INK_MUTED)

        val dcx = dialX + dialCardW / 2f
        val dcy = dialY + 132f
        val dr = 84f
        g.color = argbColor(0xFFF3EDE0)
        g.fill(Ellipse2D.Float(dcx - dr, dcy - dr, dr * 2f, dr * 2f))
        g.color = outline
        g.stroke = BasicStroke(2f)
        g.draw(Ellipse2D.Float(dcx - dr, dcy - dr, dr * 2f, dr * 2f))
        g.color = Color(0, 105, 109, 36)
        g.fill(Arc2D.Float(dcx - dr * 0.82f, dcy - dr * 0.82f, dr * 1.64f, dr * 1.64f, 0f, 180f, Arc2D.PIE))

        for (t in 0 until 24) {
            val a = Math.toRadians(t * 15.0 - 90.0)
            val major = t % 3 == 0
            val inner = dr * if (major) 0.78f else 0.87f
            g.color = if (major) INK_MUTED else outline
            g.stroke = BasicStroke(if (major) 2f else 1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(Line2D.Float(dcx + (cos(a) * inner).toFloat(), dcy + (sin(a) * inner).toFloat(), dcx + (cos(a) * (dr - 2f)).toFloat(), dcy + (sin(a) * (dr - 2f)).toFloat()))
        }
        val ya = Math.toRadians(yawDeg - 90.0)
        val tipX = dcx + (cos(ya) * dr * 0.76f).toFloat()
        val tipY = dcy + (sin(ya) * dr * 0.76f).toFloat()
        val wedge = Path2D.Float().apply {
            moveTo(tipX, tipY)
            lineTo(dcx + (cos(ya - 2.35) * dr * 0.24f).toFloat(), dcy + (sin(ya - 2.35) * dr * 0.24f).toFloat())
            lineTo(dcx + (cos(ya + 2.35) * dr * 0.24f).toFloat(), dcy + (sin(ya + 2.35) * dr * 0.24f).toFloat())
            closePath()
        }
        g.color = primary; g.fill(wedge)
        g.color = surface; g.fill(Ellipse2D.Float(dcx - dr * 0.14f, dcy - dr * 0.14f, dr * 0.28f, dr * 0.28f))
        g.color = primary; g.stroke = BasicStroke(2.2f); g.draw(Ellipse2D.Float(dcx - dr * 0.14f, dcy - dr * 0.14f, dr * 0.28f, dr * 0.28f))

        // Yaw value badge
        val yBadge = RoundRectangle2D.Float(dcx - 42f, dialY + 232f, 84f, 30f, 10f, 10f)
        g.color = Color(0, 105, 109, 30); g.fill(yBadge)
        drawCenteredText(g, "${"%.0f".format(yawDeg)}°", dcx, dialY + 252f, Font("Monospaced", Font.BOLD, 16), primary)

        // Pose summary card beneath Yaw dial
        val infoY = dialY + dialH + 18f
        val infoH = armH - dialH - 18f
        val infoCard = RoundRectangle2D.Float(dialX, infoY, dialCardW, infoH, 20f, 20f)
        g.color = surface; g.fill(infoCard)
        g.color = outline; g.stroke = BasicStroke(1.5f); g.draw(infoCard)
        g.font = Font("SansSerif", Font.BOLD, 12); g.color = INK_MUTED
        g.drawString("POSE STATE", (dialX + 18f).toInt(), (infoY + 28f).toInt())
        g.font = Font("SansSerif", Font.BOLD, 18); g.color = primary
        g.drawString("ALERT", (dialX + 18f).toInt(), (infoY + 56f).toInt())
        g.font = Font("SansSerif", Font.PLAIN, 12); g.color = INK_MUTED
        g.drawString("Head raised, facing forward.", (dialX + 18f).toInt(), (infoY + 78f).toInt())
        g.drawString("Eye ring: AWAKE (green)", (dialX + 18f).toInt(), (infoY + 98f).toInt())
        g.drawString("5 servos live on PCA9685", (dialX + 18f).toInt(), (infoY + 118f).toInt())
        // Mini eye ring preview swatch inside card
        g.color = argbColor(0xFF15191E)
        g.fill(Ellipse2D.Float(dialX + 18f, infoY + 146f, 44f, 44f))
        val awakeLed = awtDisplayEyeColor(eyeRgb)
        for (k in 0 until 12) {
            val a = Math.toRadians(k * 30.0 - 90.0)
            val lx = dialX + 40f + (cos(a) * 14f).toFloat()
            val ly = infoY + 168f + (sin(a) * 14f).toFloat()
            g.color = awakeLed
            g.fill(Ellipse2D.Float(lx - 2.6f, ly - 2.6f, 5.2f, 5.2f))
        }
        g.font = Font("Monospaced", Font.BOLD, 12); g.color = INK_DARK
        g.drawString("#002800", (dialX + 74f).toInt(), (infoY + 166f).toInt())
        g.font = Font("SansSerif", Font.PLAIN, 11); g.color = INK_MUTED
        g.drawString("12-LED NeoPixel ring", (dialX + 74f).toInt(), (infoY + 183f).toInt())

        // Bottom overlays: SENSORS row + JOINTS instrument row
        var rowY = armY + armH + 22f
        g.font = Font("SansSerif", Font.BOLD, 11); g.color = INK_MUTED
        g.drawString("SENSORS", pad.toInt(), (rowY + 12f).toInt())
        rowY += 20f
        val sensorChips = listOf(
            Triple("Presence", "Detected", argbColor(0xFF2E7D32) to true),
            Triple("Distance", "72 cm", primary to false),
            Triple("Gesture", "none", outline to false),
            Triple("Sound", "24%", outline to false),
            Triple("Eye ring", "#002800", awakeLed to true)
        )
        var chipX = pad
        for ((lbl, valText, style) in sensorChips) {
            val (dotC, active) = style
            g.font = Font("SansSerif", Font.PLAIN, 12)
            val lw = g.fontMetrics.stringWidth(lbl)
            g.font = Font("Monospaced", Font.BOLD, 13)
            val vw = g.fontMetrics.stringWidth(valText)
            val cw = 28f + lw + 10f + vw + 16f
            val ch = 36f
            val r = RoundRectangle2D.Float(chipX, rowY, cw, ch, 14f, 14f)
            g.color = if (active) Color(0, 105, 109, 28) else surface; g.fill(r)
            g.color = if (active) Color(0, 105, 109, 115) else outline; g.stroke = BasicStroke(1.2f); g.draw(r)
            g.color = dotC; g.fill(Ellipse2D.Float(chipX + 12f, rowY + 13.5f, 9f, 9f))
            g.font = Font("SansSerif", Font.PLAIN, 12); g.color = INK_MUTED
            g.drawString(lbl, (chipX + 27f).toInt(), (rowY + 23f).toInt())
            g.font = Font("Monospaced", Font.BOLD, 13); g.color = INK_DARK
            g.drawString(valText, (chipX + 27f + lw + 10f).toInt(), (rowY + 23f).toInt())
            chipX += cw + 12f
        }

        rowY += 56f
        g.font = Font("SansSerif", Font.BOLD, 11); g.color = INK_MUTED
        g.drawString("JOINTS", pad.toInt(), (rowY + 12f).toInt())
        rowY += 20f
        var jx = pad
        for (j in spec.joints) {
            val ang = alertAngles[j.servoInstanceId]
            val jw = 185f; val jh = 56f
            val jr = RoundRectangle2D.Float(jx, rowY, jw, jh, 14f, 14f)
            g.color = surface; g.fill(jr)
            g.color = Color(0, 105, 109, 110); g.stroke = BasicStroke(1.2f); g.draw(jr)
            g.color = primary; g.fill(Ellipse2D.Float(jx + 12f, rowY + 13f, 7f, 7f))
            g.font = Font("SansSerif", Font.BOLD, 10); g.color = INK_MUTED
            g.drawString(j.name.uppercase(), (jx + 24f).toInt(), (rowY + 20f).toInt())
            g.font = Font("Monospaced", Font.BOLD, 18); g.color = primary
            g.drawString(ang?.let { "${"%.0f".format(it)}°" } ?: "—", (jx + 12f).toInt(), (rowY + 44f).toInt())
            jx += jw + 12f
        }

        // Footer bar
        val footerY = imgH - footerH
        g.color = argbColor(0xFFF5F0E6)
        g.fillRect(0, footerY.toInt(), imgW, footerH.toInt())
        g.color = argbColor(0xFFBDB4A2)
        g.stroke = BasicStroke(1f)
        g.draw(Line2D.Float(0f, footerY, imgW.toFloat(), footerY))
        g.font = Font("SansSerif", Font.BOLD, 13); g.color = INK_DARK
        g.drawString("Fletcher Project View — ALERT pose + overlays (Phase 6 host render)", pad.toInt(), (footerY + 27f).toInt())
        g.font = Font("SansSerif", Font.PLAIN, 12); g.color = INK_MUTED
        val meta = "5 joints · base 90° · shoulder 100° · elbow 80° · wrist 110° · roll 90°"
        g.drawString(meta, imgW - pad.toInt() - g.fontMetrics.stringWidth(meta), (footerY + 27f).toInt())

        g.dispose()
        ImageIO.write(img, "PNG", outFile)
    }

    private fun awtDisplayEyeColor(rgb: Int): Color {
        val r = ((rgb ushr 16) and 0xFF).toFloat()
        val g = ((rgb ushr 8) and 0xFF).toFloat()
        val b = (rgb and 0xFF).toFloat()
        val maxC = maxOf(r, g, b).coerceAtLeast(1f)
        val targetPeak = (200f + (maxC / 64f).coerceIn(0f, 1f) * 55f).coerceAtMost(255f)
        val gain = (targetPeak / maxC).coerceAtLeast(1f)
        return Color(
            (r * gain).roundToInt().coerceIn(0, 255),
            (g * gain).roundToInt().coerceIn(0, 255),
            (b * gain).roundToInt().coerceIn(0, 255),
            255
        )
    }

    private fun drawRadialOval(g: Graphics2D, cx: Float, cy: Float, rx: Float, ry: Float, inner: Color, outer: Color) {
        val savedTx = g.transform
        val savedPaint = g.paint
        g.translate(cx.toDouble(), cy.toDouble())
        g.scale(1.0, (ry / rx).toDouble())
        g.paint = RadialGradientPaint(Point2D.Float(0f, 0f), rx, floatArrayOf(0f, 1f), arrayOf(inner, outer))
        g.fill(Ellipse2D.Float(-rx, -rx, rx * 2f, rx * 2f))
        g.paint = savedPaint
        g.transform = savedTx
    }

    private fun drawAwtTaperedLink(
        g: Graphics2D,
        sx: Float, sy: Float, ex: Float, ey: Float,
        rStart: Float, rEnd: Float,
        fill: Color, stroke: Color, highlight: Color, slotColor: Color
    ) {
        val dx = ex - sx; val dy = ey - sy
        val len = sqrt(dx * dx + dy * dy)
        if (len < 1f) return
        val ux = dx / len; val uy = dy / len
        val nx = -uy; val ny = ux
        fun path(ox: Float, oy: Float) = Path2D.Float().apply {
            moveTo(sx + ox + nx * rStart, sy + oy + ny * rStart)
            lineTo(ex + ox + nx * rEnd, ey + oy + ny * rEnd)
            lineTo(ex + ox - nx * rEnd, ey + oy - ny * rEnd)
            lineTo(sx + ox - nx * rStart, sy + oy - ny * rStart)
            closePath()
        }
        g.color = argbColor(0x2A000000)
        g.fill(path(3f, 4f))
        g.fill(Ellipse2D.Float(sx + 3f - rStart, sy + 4f - rStart, rStart * 2f, rStart * 2f))
        g.fill(Ellipse2D.Float(ex + 3f - rEnd, ey + 4f - rEnd, rEnd * 2f, rEnd * 2f))

        val body = path(0f, 0f)
        g.color = fill
        g.fill(body)
        g.fill(Ellipse2D.Float(sx - rStart, sy - rStart, rStart * 2f, rStart * 2f))
        g.fill(Ellipse2D.Float(ex - rEnd, ey - rEnd, rEnd * 2f, rEnd * 2f))
        g.color = stroke
        g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(body)

        // Bevel highlight
        g.color = Color(highlight.red, highlight.green, highlight.blue, 168)
        g.stroke = BasicStroke(maxOf(2f, rEnd * 0.28f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(
            Line2D.Float(
                sx + ux * rStart * 0.9f - nx * rStart * 0.45f,
                sy + uy * rStart * 0.9f - ny * rStart * 0.45f,
                ex - ux * rEnd * 0.9f - nx * rEnd * 0.45f,
                ey - uy * rEnd * 0.9f - ny * rEnd * 0.45f
            )
        )
        // Center lightening slot
        if (len > (rStart + rEnd) * 1.8f) {
            g.color = slotColor
            g.stroke = BasicStroke(maxOf(2.5f, rEnd * 0.42f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(
                Line2D.Float(
                    sx + ux * rStart * 1.45f, sy + uy * rStart * 1.45f,
                    ex - ux * rEnd * 1.45f, ey - uy * rEnd * 1.45f
                )
            )
        }
    }

    private fun drawAwtJointHardware(
        g: Graphics2D,
        cx: Float, cy: Float, outerR: Float, angleDeg: Double,
        accent: Color, horn: Color, boltDark: Color
    ) {
        g.color = argbColor(0xFF2B2F34)
        g.fill(Ellipse2D.Float(cx - outerR, cy - outerR, outerR * 2f, outerR * 2f))
        g.color = accent
        g.stroke = BasicStroke(maxOf(2f, outerR * 0.20f))
        g.draw(Ellipse2D.Float(cx - outerR, cy - outerR, outerR * 2f, outerR * 2f))
        val hornR = outerR * 0.72f
        g.color = horn
        g.fill(Ellipse2D.Float(cx - hornR, cy - hornR, hornR * 2f, hornR * 2f))
        g.color = argbColor(0xFF8C97A3)
        g.stroke = BasicStroke(1.2f)
        g.draw(Ellipse2D.Float(cx - hornR, cy - hornR, hornR * 2f, hornR * 2f))
        val boltOrbit = hornR * 0.62f
        val boltR = maxOf(1.5f, outerR * 0.11f)
        val baseRad = Math.toRadians(angleDeg)
        g.color = boltDark
        for (k in 0 until 4) {
            val a = baseRad + k * (PI / 2.0)
            val bx = cx + (cos(a) * boltOrbit).toFloat()
            val by = cy + (sin(a) * boltOrbit).toFloat()
            g.fill(Ellipse2D.Float(bx - boltR, by - boltR, boltR * 2f, boltR * 2f))
        }
        val axleR = outerR * 0.28f
        g.color = boltDark; g.fill(Ellipse2D.Float(cx - axleR, cy - axleR, axleR * 2f, axleR * 2f))
        g.color = argbColor(0xFFEAEFF2); g.fill(Ellipse2D.Float(cx - axleR * 0.55f, cy - axleR * 0.55f, axleR * 1.1f, axleR * 1.1f))
        g.color = Color.WHITE; g.fill(Ellipse2D.Float(cx - axleR * 0.35f, cy - axleR * 0.35f, axleR * 0.4f, axleR * 0.4f))
    }

    private fun drawAwtSensorHead(
        g: Graphics2D,
        cx: Float, cy: Float, directionDeg: Double, rollDeg: Double,
        scale: Float, eyeRgb: Int, accent: Color
    ) {
        val podW = 30f * scale; val podH = 22f * scale; val eyeR = 8.4f * scale
        val savedTx = g.transform
        g.translate(cx.toDouble(), cy.toDouble())
        g.rotate(Math.toRadians(directionDeg))
        // Shadow
        g.color = argbColor(0x2C000000)
        g.fill(RoundRectangle2D.Float(-podW * 0.30f + 2.5f, -podH * 0.50f + 3.5f, podW, podH, 12f * scale, 12f * scale))
        // Body pod
        g.color = argbColor(0xFF283036)
        g.fill(RoundRectangle2D.Float(-podW * 0.30f, -podH * 0.50f, podW, podH, 12f * scale, 12f * scale))
        g.color = accent
        g.stroke = BasicStroke(2f)
        g.draw(RoundRectangle2D.Float(-podW * 0.30f, -podH * 0.50f, podW, podH, 12f * scale, 12f * scale))
        // Front optical visor
        g.color = argbColor(0xFF0E1318)
        g.fill(RoundRectangle2D.Float(podW * 0.52f, -podH * 0.36f, podW * 0.16f, podH * 0.72f, 5f * scale, 5f * scale))
        g.color = argbColor(0xFF4FC3F7)
        g.fill(Ellipse2D.Float(podW * 0.60f - 1.8f * scale, -podH * 0.14f - 1.8f * scale, 3.6f * scale, 3.6f * scale))
        g.color = argbColor(0xFF9575CD)
        g.fill(Ellipse2D.Float(podW * 0.60f - 1.6f * scale, podH * 0.14f - 1.6f * scale, 3.2f * scale, 3.2f * scale))
        g.transform = savedTx

        // 12-LED Eye Ring + ambient live glow
        val rx = cx + (cos(Math.toRadians(directionDeg)) * 4f * scale).toFloat()
        val ry = cy + (sin(Math.toRadians(directionDeg)) * 4f * scale).toFloat()
        val eyeC = awtDisplayEyeColor(eyeRgb)
        val savedPaint = g.paint
        g.paint = RadialGradientPaint(
            Point2D.Float(rx, ry),
            eyeR * 2.2f,
            floatArrayOf(0f, 0.5f, 1f),
            arrayOf(Color(eyeC.red, eyeC.green, eyeC.blue, 105), Color(eyeC.red, eyeC.green, eyeC.blue, 36), Color(eyeC.red, eyeC.green, eyeC.blue, 0))
        )
        g.fill(Ellipse2D.Float(rx - eyeR * 2.2f, ry - eyeR * 2.2f, eyeR * 4.4f, eyeR * 4.4f))
        g.paint = savedPaint

        g.color = argbColor(0xFF15191E)
        g.fill(Ellipse2D.Float(rx - eyeR, ry - eyeR, eyeR * 2f, eyeR * 2f))
        g.color = argbColor(0xFF546E7A)
        g.stroke = BasicStroke(1.5f)
        g.draw(Ellipse2D.Float(rx - eyeR, ry - eyeR, eyeR * 2f, eyeR * 2f))
        val ledOrbit = eyeR * 0.70f
        val ledR = maxOf(1.8f, eyeR * 0.17f)
        g.color = eyeC
        for (k in 0 until 12) {
            val a = Math.toRadians(k * 30.0 - 90.0)
            val lx = rx + (cos(a) * ledOrbit).toFloat()
            val ly = ry + (sin(a) * ledOrbit).toFloat()
            g.fill(Ellipse2D.Float(lx - ledR, ly - ledR, ledR * 2f, ledR * 2f))
        }
        g.color = argbColor(0xFF0A0D10)
        g.fill(Ellipse2D.Float(rx - eyeR * 0.44f, ry - eyeR * 0.44f, eyeR * 0.88f, eyeR * 0.88f))
        val rollRad = Math.toRadians(rollDeg - 90.0)
        g.color = argbColor(0xFFF5EFE4)
        g.stroke = BasicStroke(maxOf(2.2f, 2.2f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Line2D.Float(rx, ry, rx + (cos(rollRad) * eyeR * 0.42f).toFloat(), ry + (sin(rollRad) * eyeR * 0.42f).toFloat()))
        g.color = Color(144, 202, 249, 145)
        g.fill(Ellipse2D.Float(rx - eyeR * 0.24f, ry - eyeR * 0.24f, eyeR * 0.24f, eyeR * 0.24f))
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
