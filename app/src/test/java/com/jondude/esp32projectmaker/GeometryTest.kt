package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.data.SHIPPED_LAYOUT_VERSION
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.migrateShippedLayout
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.model.PinSide
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.ui.BenchGeometry
import com.jondude.esp32projectmaker.ui.benchRects
import com.jondude.esp32projectmaker.ui.fitView
import com.jondude.esp32projectmaker.ui.nextInStack
import com.jondude.esp32projectmaker.ui.partDrawOrder
import com.jondude.esp32projectmaker.ui.partsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.1: one mm-based scale for boards, parts and pin spacing; layouts measured at rendered sizes. */
class GeometryTest {
    private val k = BenchGeometry.DP_PER_MM

    @Test fun `pin spacing is 2_54 mm and stays a comfortable tap target`() {
        assertEquals(2.54f * k, BenchGeometry.PIN_SPACING, 0.001f)
        assertTrue("pin spacing ${BenchGeometry.PIN_SPACING}", BenchGeometry.PIN_SPACING >= 26f)
    }

    @Test fun `every board is drawn at real length with pins spanning at least 85 percent of it`() {
        for (b in ALL_BOARDS) {
            val (w, h) = BenchGeometry.boardSize(b)
            assertEquals("${b.id} width", b.widthMm * k, w, 0.01f)
            assertEquals("${b.id} height vs lengthMm", b.lengthMm * k, h, b.lengthMm * k * 0.10f)
            val ys = b.pins.filter { it.side == PinSide.LEFT || it.side == PinSide.RIGHT }
                .map { BenchGeometry.boardPinPos(b, it, 0f, 0f).y }
            val span = ys.max() - ys.min() + BenchGeometry.PIN_SPACING   // first to last row, whole cells
            assertTrue("${b.id} pins span ${span / h}", span / h >= 0.85f)
            assertTrue("${b.id} pins inside the body", ys.min() >= 0f && ys.max() <= h)
        }
    }

    @Test fun `board is wide enough for two label columns`() {
        for (b in ALL_BOARDS) {
            val w = BenchGeometry.boardSize(b).first
            assertTrue("${b.id} width $w", w >= 2 * (14f + 40f) + 20f)
        }
    }

    @Test fun `parts are in believable millimetres`() {
        for (d in ALL_PARTS) {
            assertTrue("${d.id} ${d.widthMm}x${d.heightMm}", d.widthMm in 5f..170f && d.heightMm in 5f..170f)
            val (w, h) = BenchGeometry.partSize(d)
            assertEquals(d.widthMm * k, w, 0.001f); assertEquals(d.heightMm * k, h, 0.001f)
        }
    }

    @Test fun `PIR is about half a DevKit length and the strip is visibly long`() {
        val s3 = boardById("esp32s3-devkitc-1")
        val boardLen = BenchGeometry.boardSize(s3).second
        val pirW = BenchGeometry.partSize(partById("pir-hcsr501")!!).first
        val ratio = pirW / boardLen
        assertTrue("PIR/board ratio $ratio", ratio in 0.35f..0.65f)
        val strip = BenchGeometry.partSize(partById("neopixel-strip")!!)
        assertTrue("strip ${strip.first} vs board ${BenchGeometry.boardSize(s3).first}", strip.first > BenchGeometry.boardSize(s3).first)
        assertTrue("strip is long, not a dot", strip.first > 5 * strip.second)
        // real-world sanity: breadboard 830 is 165x55 mm, a battery tile is small next to it
        val bb = BenchGeometry.partSize(partById("breadboard-830")!!)
        assertEquals(3f, bb.first / bb.second, 0.01f)
    }

    private fun assertMinGap(p: com.jondude.esp32projectmaker.model.Project, minGap: Float) {
        val r = benchRects(p)
        for (i in r.indices) for (j in i + 1 until r.size) {
            val d = r[i].distanceTo(r[j])
            assertTrue("${p.name}: rects $i and $j only ${d}dp apart", d >= minGap)
        }
    }

    @Test fun `shipped layouts keep at least 40 dp between every pair at rendered sizes`() {
        assertMinGap(DemoProject.create(), 40f)
        assertMinGap(MosaicoProject.create(), 40f)
    }

    @Test fun `mosaico arrangement - core centre, display right, interaction top, camera bottom right, battery left`() {
        val p = MosaicoProject.create()
        val bw = BenchGeometry.boardSize(boardById(p.boardId))
        fun part(id: String) = p.parts.first { it.instanceId == id }
        val boardRight = p.boardX + bw.first
        assertTrue(part("screen").x >= boardRight)
        assertTrue(part("cam").x >= boardRight && part("cam").y > part("screen").y)
        assertTrue(part("bat").x + BenchGeometry.partSize(partById("battery-tile")!!).first <= p.boardX)
        for (id in listOf("pir", "ldr", "rdiv", "strip")) {
            val d = partById(part(id).let { x -> p.parts.first { it.instanceId == id }.partId })!!
            assertTrue("$id above the board", part(id).y + BenchGeometry.partSize(d).second <= p.boardY)
        }
    }

    @Test fun `rendered size table at zoom 1 and at fit scale for a 1280x800 dp viewport`() {
        val s3 = boardById("esp32s3-devkitc-1")
        val m = MosaicoProject.create()
        val f = fitView(benchRects(m), 1280f, 800f, 1f)
        fun row(name: String, w: Float, h: Float, mmW: Float, mmH: Float) =
            println("SIZE $name zoom1=${w.toInt()}x${h.toInt()}dp fit(${"%.2f".format(f.scale)})=${(w * f.scale).toInt()}x${(h * f.scale).toInt()}dp real=${mmW}x${mmH}mm")
        val (bw, bh) = BenchGeometry.boardSize(s3)
        row("S3 board", bw, bh, s3.widthMm, s3.lengthMm)
        for (id in listOf("pir-hcsr501", "neopixel-strip", "battery-tile", "touch-display")) {
            val d = partById(id)!!; val (w, h) = BenchGeometry.partSize(d)
            row(id, w, h, d.widthMm, d.heightMm)
        }
        assertTrue(f.scale in 0.15f..1.5f)
    }

    // ---------------------------------------------------------------- stacked-part dragging
    private fun pp(id: String, part: String, x: Float, y: Float) = PlacedPart(id, part, x, y)

    @Test fun `selected part is drawn last within its layer and breadboards stay underneath`() {
        val parts = listOf(pp("bb", "breadboard-830", 0f, 0f), pp("a", "pir-hcsr501", 10f, 10f), pp("b", "ldr", 20f, 20f), pp("c", "led-red", 30f, 30f))
        assertEquals(listOf("bb", "a", "b", "c"), partDrawOrder(parts, null).map { it.instanceId })
        assertEquals(listOf("bb", "b", "c", "a"), partDrawOrder(parts, "a").map { it.instanceId })
        assertEquals("selected breadboard must not climb over parts", listOf("bb", "a", "b", "c"), partDrawOrder(parts, "bb").map { it.instanceId })
    }

    @Test fun `long press cycles through every part stacked at the point`() {
        // pir (336x252) with an LDR and an LED sitting on top of it, all covering (60,60).
        val parts = listOf(pp("pir", "pir-hcsr501", 0f, 0f), pp("ldr", "ldr", 40f, 40f), pp("led", "led-red", 50f, 50f), pp("far", "ldr", 900f, 900f))
        val stack = partsAt(parts, null, 60f, 60f)
        assertEquals(listOf("led", "ldr", "pir"), stack.map { it.instanceId })           // topmost first, "far" excluded
        var sel: String? = null
        val seen = mutableListOf<String>()
        repeat(4) {
            val s = partsAt(parts, null, 60f, 60f)   // base order: raising the selection must not reshuffle the cycle
            sel = nextInStack(s, sel)!!.instanceId
            seen += sel!!
        }
        // each press moves to the next part down the stack, reaching the buried PIR, then wrapping to the top
        assertEquals(listOf("led", "ldr", "pir", "led"), seen)
        assertTrue(partsAt(parts, null, 5000f, 5000f).isEmpty())
        assertEquals(null, nextInStack(emptyList(), "x"))
    }

    // ---------------------------------------------------------------- upgrade of old saves
    @Test fun `old saved shipped benches are re-laid but keep their wires, code and user parts`() {
        val old = MosaicoProject.create().let { m ->
            m.copy(layoutVersion = 0, boardX = 200f, boardY = 40f,
                parts = m.parts.map { it.copy(x = 1f, y = 1f) } + pp("mine", "ldr", 7f, 7f))
        }
        val up = migrateShippedLayout(old)
        assertEquals(SHIPPED_LAYOUT_VERSION, up.layoutVersion)
        assertEquals(MosaicoProject.create().boardX, up.boardX, 0f)
        assertEquals(old.wires, up.wires); assertEquals(old.microPythonCode, up.microPythonCode)
        assertEquals(7f, up.parts.first { it.instanceId == "mine" }.x, 0f)
        assertEquals(MosaicoProject.create().parts.first { it.instanceId == "pir" }.x, up.parts.first { it.instanceId == "pir" }.x, 0f)
        // idempotent and leaves current / custom projects alone
        assertEquals(up, migrateShippedLayout(up))
        val custom = old.copy(id = "custom-1")
        assertEquals(custom, migrateShippedLayout(custom))
        assertNotNull(DemoProject.create().layoutVersion)
    }

    // ---------------------------------------------------------------- unit discipline (the v0.2.0 on-device root cause)
    @Test fun `workbench places everything in dp - no pixel offsets next to dp sizes`() {
        val src = java.io.File("src/main/java/com/jondude/esp32projectmaker/ui/Workbench.kt").readText()
        // Modifier.offset { IntOffset } is PIXELS while .size(x.dp) is dp: on a ~2x tablet that halves every position/pin.
        assertTrue("Workbench must not use pixel IntOffset placement", !src.contains("IntOffset("))
        assertTrue("wire canvas must scale bench dp to px", src.contains("scale(density, density"))
    }
}
