package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.data.FletcherArduino
import com.jondude.esp32projectmaker.data.FletcherProject
import com.jondude.esp32projectmaker.data.FletcherScript
import com.jondude.esp32projectmaker.data.SHIPPED_LAYOUT_VERSION
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.decodeBenchPack
import com.jondude.esp32projectmaker.data.encodeBenchPack
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.domain.validateProject
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.benchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.NativeRunner
import com.jondude.esp32projectmaker.runtime.RunState
import com.jondude.esp32projectmaker.teach.LESSONS
import com.jondude.esp32projectmaker.teach.LessonStep
import com.jondude.esp32projectmaker.teach.MeetFletcher
import com.jondude.esp32projectmaker.teach.TeachEngine
import com.jondude.esp32projectmaker.ui.BenchGeometry
import com.jondude.esp32projectmaker.ui.BenchRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class FletcherTest {
    private val project = FletcherProject.create()
    private val body = project.effectiveBenches().first { it.benchId == "body" }
    private val eyeBench = project.effectiveBenches().first { it.benchId == "eye" }
    private val bodyProject = project.benchProject(body)

    companion object {
        private var loaded = false
        @BeforeClass @JvmStatic fun load() {
            val p = System.getProperty("mp.host.lib") ?: return
            if (File(p).exists()) { System.load(p); loaded = true }
        }
        private fun shims(): Map<String, String> =
            File("src/main/assets/pyshims").listFiles { f -> f.extension == "py" }!!.associate { it.nameWithoutExtension to it.readText() }
    }

    private fun errorsAndWarnings(findings: List<com.jondude.esp32projectmaker.domain.Finding>) =
        findings.filter { it.severity == Severity.ERROR || it.severity == Severity.WARNING }
            .joinToString("\n") { "${it.severity} ${it.rule}: ${it.message}" }

    // ---------------------------------------------------------------- project
    @Test fun `project shape - id, name, two benches, wireless link`() {
        assertEquals("fletcher-arm", project.id)
        assertEquals("Fletcher — robot arm (Advanced Build)", project.name)
        assertEquals(SHIPPED_LAYOUT_VERSION, project.layoutVersion)
        assertEquals(listOf("body", "eye"), project.effectiveBenches().map { it.benchId })
        assertEquals("Body — ESP32-S3", body.name)
        assertEquals("esp32s3-devkitc-1", body.boardId)
        assertEquals("Eye — XIAO ESP32-S3 Sense", eyeBench.name)
        assertEquals("xiao-esp32s3", eyeBench.boardId)
        val link = project.links.single()
        assertEquals("link-wifi", link.id)
        assertEquals("WIRELESS", link.kind)
        assertEquals("body", link.fromBenchId); assertEquals("eye", link.toBenchId)
        assertNull(link.fromPin); assertNull(link.toPin)
    }

    @Test fun `project validates with zero errors and zero warnings across both benches`() {
        val bad = errorsAndWarnings(Validator.validateProject(project))
        assertTrue(bad, bad.isEmpty())
    }

    @Test fun `each bench validates with zero errors and zero warnings when flattened`() {
        for (b in project.effectiveBenches()) {
            val bad = errorsAndWarnings(Validator.validate(project.benchProject(b)))
            assertTrue("${b.name}:\n$bad", bad.isEmpty())
        }
    }

    @Test fun `wiring follows the work order pin map`() {
        fun has(a: String, b: String) = body.wires.any {
            (it.from.toString() == a && it.to.toString() == b) || (it.from.toString() == b && it.to.toString() == a)
        }
        assertTrue(has("psu.POS", "pca.VPLUS")); assertTrue(has("psu.NEG", "pca.GND"))
        assertTrue(has("psu.POS2", "eye.VCC")); assertTrue(has("psu.NEG2", "eye.GND"))
        assertTrue(has("pca.SDA", "board.GPIO8")); assertTrue(has("pca.SCL", "board.GPIO9"))
        listOf("servo-base", "servo-shoulder", "servo-elbow", "servo-wrist", "servo-roll").forEachIndexed { ch, s ->
            assertTrue("$s CH$ch", has("$s.SIG", "pca.CH$ch"))
            assertTrue(has("$s.VCC", "pca.VPWR")); assertTrue(has("$s.GND", "pca.GND"))
        }
        assertEquals("servo-mg996r", body.parts.first { it.instanceId == "servo-elbow" }.partId)
        assertEquals("servo-mg90s", body.parts.first { it.instanceId == "servo-wrist" }.partId)
        for (s in listOf("tof", "gesture")) { assertTrue(has("$s.SDA", "board.GPIO8")); assertTrue(has("$s.SCL", "board.GPIO9")) }
        assertTrue(has("presence.TX", "board.GPIO18")); assertTrue(has("presence.RX", "board.GPIO17"))
        assertTrue(has("mic.SCK", "board.GPIO14")); assertTrue(has("mic.WS", "board.GPIO15")); assertTrue(has("mic.SD", "board.GPIO16"))
        assertTrue(has("eye.DIN", "board.GPIO48"))
        // Radar per work order: VCC from the board's 5V pin, GND to a board GND pin.
        val v5 = com.jondude.esp32projectmaker.data.boardById("esp32s3-devkitc-1").pins.first { it.label == "5V" }.id
        assertTrue(has("presence.VCC", "board.$v5"))
        assertTrue(body.wires.any { w -> listOf(w.from to w.to, w.to to w.from).any { (a, b) ->
            a.toString() == "presence.GND" && b.instanceId == "board" && b.pinId.startsWith("GND") } })
        assertFalse(has("presence.VCC", "psu.POS2")); assertFalse(has("presence.GND", "psu.NEG2"))
        assertFalse(body.wires.any { it.from.toString().startsWith("psu.") && it.to.instanceId == "board" })
    }

    @Test fun `every bench references only real pins and parts`() {
        for (b in project.effectiveBenches()) {
            val flat = project.benchProject(b)
            val resolved = resolvePins(flat, boardById(b.boardId))
            for (w in b.wires) {
                assertTrue("${b.benchId}: unknown pin ${w.from}", resolved.containsKey(w.from))
                assertTrue("${b.benchId}: unknown pin ${w.to}", resolved.containsKey(w.to))
            }
            for (p in b.parts) assertNotNull(p.partId, partById(p.partId))
        }
    }

    @Test fun `parts and board do not overlap and keep 60 dp apart on every bench`() {
        for (b in project.effectiveBenches()) {
            val (bw, bh) = BenchGeometry.boardSize(boardById(b.boardId))
            val rects = b.parts.map {
                val (w, h) = BenchGeometry.partSize(partById(it.partId)!!)
                it.instanceId to BenchRect(it.x, it.y, w, h)
            } + ("board" to BenchRect(b.boardX, b.boardY, bw, bh))
            for (i in rects.indices) for (j in i + 1 until rects.size) {
                assertFalse("${b.benchId}: ${rects[i].first} overlaps ${rects[j].first}", rects[i].second.overlaps(rects[j].second))
                val d = rects[i].second.distanceTo(rects[j].second)
                assertTrue("${b.benchId}: ${rects[i].first}/${rects[j].first} only ${d}dp apart", d >= 60f)
            }
        }
    }

    @Test fun `code and libraries are shipped in both languages`() {
        assertEquals(FletcherScript.BODY, body.microPythonCode)
        assertEquals(FletcherArduino.BODY, body.arduinoCode)
        assertEquals(listOf("Adafruit PCA9685", "VL53L5CX", "APDS9960", "BenchSensors", "Adafruit NeoPixel"), body.arduinoLibraries)
        assertEquals(FletcherScript.EYE, eyeBench.microPythonCode)
        assertTrue(eyeBench.arduinoLibraries.isEmpty())
        assertTrue(eyeBench.arduinoCode.contains("eye: alive (sim - camera is modelled on the MicroPython side)"))
        // The Arduino library names must exist in BenchCore's list.
        val libs = File("../benchcore/server/libraries.json").readText()
        for (l in body.arduinoLibraries) assertTrue(l, libs.contains("\"name\": \"$l\""))
    }

    @Test fun `bench pack v2 round-trips Fletcher`() {
        val decoded = decodeBenchPack(encodeBenchPack(project))
        assertTrue("decode: ${decoded.exceptionOrNull()}", decoded.isSuccess)
        assertEquals(project, decoded.getOrThrow())
    }

    // ---------------------------------------------------------------- lesson
    @Test fun `Meet Fletcher is registered and well formed`() {
        assertTrue(LESSONS.any { it.id == "meet-fletcher" && it.title == "Meet Fletcher" })
        val l = MeetFletcher.lesson
        assertEquals(project.benchProject(body).boardId, l.requiredBoardId)
        assertEquals(12, l.steps.size)
        assertEquals(l.steps.size, l.steps.map { it.id }.toSet().size)
        for (s in l.steps) { assertTrue(s.id, s.id.isNotBlank() && s.title.isNotBlank() && s.instruction.isNotBlank()) }
        assertTrue(l.steps.first() is LessonStep.Say)
        assertEquals(
            listOf("pca9685", "servo-mg996r", "psu-5v5a", "ld2410c", "vl53l5cx", "apds9960", "inmp441"),
            l.steps.filterIsInstance<LessonStep.HighlightPart>().map { it.partId }
        )
        assertEquals(CodeLanguage.MICROPYTHON, (l.steps[9] as LessonStep.Run).language)
    }

    @Test fun `HighlightPart resolves every highlighted part on the body bench`() {
        val expected = mapOf(
            "pca9685" to "pca", "servo-mg996r" to "servo-base", "psu-5v5a" to "psu", "ld2410c" to "presence",
            "vl53l5cx" to "tof", "apds9960" to "gesture", "inmp441" to "mic"
        )
        for (s in MeetFletcher.lesson.steps.filterIsInstance<LessonStep.HighlightPart>()) {
            assertEquals(s.partId, expected[s.partId], s.targetInstance(bodyProject))
            assertFalse(s.verify(bodyProject))
            assertTrue(s.agentActions(bodyProject).isEmpty())
        }
        assertNull(LessonStep.HighlightPart("x", "x", "dht22", "t").targetInstance(bodyProject))
    }

    @Test fun `TeachEngine walks Meet Fletcher to the Run step on next()`() {
        val engine = TeachEngine(MeetFletcher.lesson)
        engine.onProjectChanged(bodyProject)
        assertEquals(0, engine.stepIndex)
        var guard = 0
        while (engine.currentStep !is LessonStep.Run && guard++ < 30) {
            val snap = engine.snapshot(bodyProject)
            assertTrue("step ${engine.stepIndex} must allow Next", snap.canTapNext)
            assertFalse("no Do-it-for-me on ${engine.currentStep}", snap.canDoForMe)
            assertTrue(engine.next(bodyProject))
        }
        assertEquals(9, engine.stepIndex)
        assertTrue(engine.currentStep is LessonStep.Run)
        assertFalse(engine.next(bodyProject))                       // Run needs a real run, Next is refused
        assertTrue(engine.recordRun(CodeLanguage.MICROPYTHON, bodyProject))
        assertTrue(engine.currentStep is LessonStep.Say)
    }

    // ---------------------------------------------------------------- the body code on the real MicroPython
    private fun waitFor(what: String, r: NativeRunner, timeoutMs: Long = 20000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("timed out waiting for $what\n${r.console.value.joinToString("\n")}", cond())
    }

    @Test fun `body code parks, wakes, looks at you and parks again`() {
        assumeTrue("host lib not built", loaded)
        val bus = HardwareBus(bodyProject)
        BenchBridge.bus = bus
        val r = NativeRunner(::shims)
        try {
            r.start(FletcherScript.BODY)
            fun angles(): List<Double> = listOf("servo-base", "servo-shoulder", "servo-elbow", "servo-wrist", "servo-roll")
                .map { bus.servoAngles.value[it] ?: -1.0 }
            fun atPose(p: List<Int>) = angles().zip(p).all { (a, e) -> Math.abs(a - e) <= 2.5 }
            val park = listOf(90, 60, 120, 90, 90)
            // Presence off: the arm is commanded to PARK at start and the eye is dim blue.
            waitFor("PARK", r) { atPose(park) }
            waitFor("asleep eye", r) { bus.neoPixelColors.value["eye"]?.firstOrNull() == 0x000018 }
            // Someone steps up to 40 cm: wake, ALERT, then the wrist tilts toward them and the ring warms.
            bus.setControl("presence", "presence", 1.0)
            bus.setControl("tof", "distance", 40.0)
            waitFor("wake line", r) { r.console.value.any { it.startsWith("presence: someone at") } }
            waitFor("status line", r) { r.console.value.any { it.startsWith("FLETCHER presence=yes") && it.contains("eye=close") } }
            waitFor("look-at pose", r) { atPose(listOf(90, 100, 80, 103, 90)) }
            assertTrue("wrist moved off ALERT's 110", angles()[3] < 108.0)
            assertEquals(0x302010, bus.neoPixelColors.value["eye"]!!.first())
            // Gesture left: glance to base 55, then back.
            bus.setControl("gesture", "gesture", 3.0)
            waitFor("gesture line", r) { r.console.value.contains("gesture: left") }
            waitFor("look left", r) { Math.abs(angles()[0] - 55.0) <= 2.5 }
            waitFor("back to centre", r) { Math.abs(angles()[0] - 90.0) <= 2.5 }
            // Everyone leaves: after ~2 s the arm folds away.
            bus.setControl("gesture", "gesture", 0.0)
            bus.setControl("presence", "presence", 0.0)
            waitFor("parking line", r) { r.console.value.contains("presence: nobody - parking") }
            waitFor("PARK again", r) { atPose(park) }
            waitFor("asleep eye", r) { bus.neoPixelColors.value["eye"]?.firstOrNull() == 0x000018 }
        } finally {
            r.stop()
            BenchBridge.bus = null
        }
        waitFor("runner to stop", r, 5000) { r.state.value != RunState.RUNNING }
    }

    @Test fun `eye code probes the camera and takes a snapshot`() {
        assumeTrue("host lib not built", loaded)
        val bus = HardwareBus(project.benchProject(eyeBench))
        BenchBridge.bus = bus
        val r = NativeRunner(::shims)
        try {
            r.start(FletcherScript.EYE)
            waitFor("snapshot", r) { r.console.value.any { it.startsWith("eye: snapshot #1 - 320x240 synthetic frame") } }
            assertTrue(r.console.value.any { it.startsWith("eye: camera id 0x2642") })
        } finally {
            r.stop()
            BenchBridge.bus = null
        }
    }
}
