package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.runtime.ControlKind
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState
import com.jondude.esp32projectmaker.ui.BenchRect
import com.jondude.esp32projectmaker.ui.benchRects
import com.jondude.esp32projectmaker.ui.boardThumbSpec
import com.jondude.esp32projectmaker.ui.fitView
import com.jondude.esp32projectmaker.ui.partThumbSpec
import com.jondude.esp32projectmaker.update.isNewer
import com.jondude.esp32projectmaker.update.parseRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Pass2Test {

    // ---------------------------------------------------------------- updater
    @Test fun `isNewer compares numerically`() {
        assertTrue(isNewer("0.2.1", "0.2.0"))
        assertTrue(isNewer("0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.0", "0.99.99"))
        assertTrue(isNewer("v0.3.0", "0.2.0"))
        assertTrue(isNewer("1.2.1", "1.2"))
    }

    @Test fun `isNewer is false for equal or older`() {
        assertFalse(isNewer("0.2.0", "0.2.0"))
        assertFalse(isNewer("v0.2.0", "0.2.0"))
        assertFalse(isNewer("0.1.9", "0.2.0"))
        assertFalse(isNewer("1.2", "1.2.0"))
        assertFalse(isNewer("0.2.0-beta", "0.2.0"))
        assertFalse(isNewer("garbage", "0.2.0"))
    }

    @Test fun `parseRelease picks tag and the apk asset`() {
        val json = """{"tag_name":"v0.2.0","assets":[
            {"name":"notes.txt","browser_download_url":"https://x/notes.txt"},
            {"name":"ESP32ProjectMaker-v0.2.0.apk","browser_download_url":"https://x/a.apk"}],"extra":1}"""
        val r = parseRelease(json)
        assertNotNull(r)
        assertEquals("0.2.0", r!!.version)
        assertEquals("ESP32ProjectMaker-v0.2.0.apk", r.apkName)
        assertEquals("https://x/a.apk", r.apkUrl)
        assertNull(parseRelease("""{"tag_name":"v1","assets":[]}"""))
        assertNull(parseRelease("""{"message":"Not Found"}"""))
    }

    // ---------------------------------------------------------------- part controls
    @Test fun `demo bench exposes the named controls`() {
        val bus = HardwareBus(DemoProject.create())
        val names = bus.controls().map { "${it.instanceId}.${it.name}" }.toSet()
        assertEquals(setOf("dht1.temperature", "dht1.humidity"), names)
        assertTrue(bus.controls().all { it.kind == ControlKind.SLIDER && it.max > it.min })
    }

    @Test fun `every sensor part type exposes its controls`() {
        val parts = listOf("dht11", "bme280", "pushbutton", "pir-hcsr501", "hc-sr04", "ldr", "pot-10k")
            .mapIndexed { i, id -> PlacedPart("p$i", id, 0f, 0f) }
        val bus = HardwareBus(Project("t", "t", "esp32-devkitc-v4", parts = parts))
        val names = bus.controls().map { "${it.instanceId}.${it.name}" }.toSet()
        assertEquals(
            setOf("p0.temperature", "p0.humidity", "p1.temperature", "p1.humidity", "p2.pressed", "p3.motion",
                "p4.distance", "p5.light", "p6.value"),
            names
        )
    }

    @Test fun `setControl changes what the DHT read returns`() {
        val bus = HardwareBus(DemoProject.create())
        bus.setControl("dht1", "temperature", 31.5)
        bus.setControl("dht1", "humidity", 72.0)
        assertEquals(31.5, bus.getControl("dht1", "temperature"), 0.0)
        assertEquals(72.0, bus.getControl("dht1", "humidity"), 0.0)
        val (t, h) = bus.readDht(33)
        assertEquals(31.5, t, 0.0)
        assertEquals(72.0, h, 0.0)
        bus.setControl("dht1", "temperature", 500.0) // clamps to the slider range
        assertEquals(50.0, bus.getControl("dht1", "temperature"), 0.0)
    }

    @Test fun `setControl drives sonar, pressed, pot and light`() {
        val parts = listOf("hc-sr04", "pushbutton", "pot-10k", "ldr", "pir-hcsr501")
            .mapIndexed { i, id -> PlacedPart("p$i", id, 0f, 0f) }
        val bus = HardwareBus(Project("t", "t", "esp32-devkitc-v4", parts = parts))
        bus.setControl("p0", "distance", 123.0)
        assertEquals(123.0, bus.environment.value.distanceCm, 0.0)
        assertEquals(0.0, bus.getControl("p1", "pressed"), 0.0)
        bus.setControl("p1", "pressed", 1.0)
        assertEquals(1.0, bus.getControl("p1", "pressed"), 0.0)
        bus.setControl("p1", "pressed", 0.0)
        assertEquals(0.0, bus.getControl("p1", "pressed"), 0.0)
        bus.setControl("p2", "value", 80.0)
        assertEquals(80, bus.environment.value.potPct)
        bus.setControl("p3", "light", 10.0)
        assertEquals(10, bus.environment.value.lightPct)
        bus.setControl("p4", "motion", 1.0)
        assertTrue(bus.environment.value.motion)
    }

    @Test fun `unknown control is rejected`() {
        val bus = HardwareBus(DemoProject.create())
        try { bus.setControl("dht1", "pressure", 1.0); fail("no such control") } catch (e: IllegalArgumentException) { }
        try { bus.getControl("nope", "temperature"); fail("no such part") } catch (e: IllegalArgumentException) { }
    }

    @Test fun `mosaico exposes its sensor controls`() {
        val names = HardwareBus(MosaicoProject.create()).controls().map { "${it.instanceId}.${it.name}" }.toSet()
        assertTrue(names.containsAll(setOf("pir.motion", "ldr.light")))
    }

    // ---------------------------------------------------------------- run lock
    @Test fun `bench is locked only while running`() {
        assertFalse(RunLock.canEdit(RunState.RUNNING))
        assertTrue(RunLock.canEdit(RunState.IDLE))
        assertTrue(RunLock.canEdit(RunState.FINISHED))
        assertTrue(RunLock.canEdit(RunState.ERROR))
    }

    // ---------------------------------------------------------------- layout
    private fun assertNoOverlap(p: Project) {
        val r = benchRects(p)
        for (i in r.indices) for (j in i + 1 until r.size) assertFalse("${p.name}: rect $i overlaps $j", r[i].overlaps(r[j]))
    }

    @Test fun `demo bench parts and board do not overlap`() {
        val p = DemoProject.create()
        assertNoOverlap(p)
        // positions only: wiring unchanged
        assertEquals(10, p.wires.size)
    }

    @Test fun `mosaico still does not overlap with the wider board`() = assertNoOverlap(MosaicoProject.create())

    @Test fun `fitView centres all content inside the viewport with margin`() {
        for (p in listOf(DemoProject.create(), MosaicoProject.create())) {
            val rects = benchRects(p)
            val vw = 1100f; val vh = 800f; val density = 2.5f
            val f = fitView(rects, vw, vh, density)
            for (r in rects) {
                val left = f.offsetX + r.x * density * f.scale
                val right = f.offsetX + (r.x + r.w) * density * f.scale
                val top = f.offsetY + r.y * density * f.scale
                val bottom = f.offsetY + (r.y + r.h) * density * f.scale
                assertTrue("${p.name} left", left >= 0f); assertTrue("${p.name} right", right <= vw)
                assertTrue("${p.name} top", top >= 0f); assertTrue("${p.name} bottom", bottom <= vh)
            }
        }
        // a lone tiny part is not blown up past the cap
        val tiny = fitView(listOf(BenchRect(0f, 0f, 10f, 10f)), 2000f, 2000f, 1f)
        assertEquals(1.5f, tiny.scale, 0f)
    }

    // ---------------------------------------------------------------- thumbnails
    @Test fun `every part and every board has a drawable thumbnail`() {
        var parts = 0
        for (d in ALL_PARTS) {
            val s = partThumbSpec(d)
            assertTrue("${d.id} aspect", s.aspect > 0f)
            assertTrue("${d.id} has pins or a shape", s.dots.isNotEmpty() || d.pins.isEmpty())
            assertEquals("${d.id} dots", d.pins.size, s.dots.size)
            assertTrue(s.dots.all { it.fx in 0f..1f && it.fy in 0f..1f })
            parts++
        }
        var boards = 0
        for (b in ALL_BOARDS) {
            val s = boardThumbSpec(b)
            assertEquals("${b.id} dots", b.pins.size, s.dots.size)
            assertTrue(s.dots.all { it.fx in 0f..1f && it.fy in 0f..1f })
            boards++
        }
        println("THUMBNAIL COVERAGE parts=$parts/${ALL_PARTS.size} boards=$boards/${ALL_BOARDS.size}")
        assertEquals(ALL_PARTS.size, parts); assertEquals(ALL_BOARDS.size, boards)
    }

    @Test fun `thumbnail uses the bench appearance colours`() {
        val led = ALL_PARTS.first { it.id == "led-red" }
        assertEquals(0xFFB71C1CL, partThumbSpec(led).fill)
        assertEquals(0xFFFF5252L, partThumbSpec(led).accent)
    }
}
