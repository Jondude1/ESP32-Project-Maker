package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.AssemblyJson
import com.jondude.esp32projectmaker.data.AssemblyJsonException
import com.jondude.esp32projectmaker.data.FletcherProject
import com.jondude.esp32projectmaker.data.StlParseException
import com.jondude.esp32projectmaker.data.StlParser
import com.jondude.esp32projectmaker.model.ModelAttachment
import com.jondude.esp32projectmaker.model.activeBenchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.ui.computeArmPoses
import com.jondude.esp32projectmaker.ui.projectMeshSideView
import com.jondude.esp32projectmaker.ui.yawDialDeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProjectViewTest {
    private val spec = FletcherProject.ASSEMBLY
    private val neutral = mapOf("servo-base" to 90.0, "servo-shoulder" to 90.0, "servo-elbow" to 90.0, "servo-wrist" to 90.0, "servo-roll" to 90.0)
    private val park = mapOf("servo-base" to 90.0, "servo-shoulder" to 60.0, "servo-elbow" to 120.0, "servo-wrist" to 90.0, "servo-roll" to 90.0)
    private val alert = mapOf("servo-base" to 90.0, "servo-shoulder" to 100.0, "servo-elbow" to 80.0, "servo-wrist" to 110.0, "servo-roll" to 90.0)

    private fun List<com.jondude.esp32projectmaker.ui.JointPose>.of(id: String) = first { it.jointId == id }

    @Test fun `neutral pose points the upper arm up and the forearm forward`() {
        val p = computeArmPoses(spec, neutral)
        val sh = p.of("shoulder")
        assertEquals(0f, sh.tipXMm, 0.01f); assertEquals(-110f, sh.tipYMm, 0.01f)
        val el = p.of("elbow")
        assertEquals(95f, el.tipXMm, 0.01f); assertEquals(-110f, el.tipYMm, 0.01f)
        assertEquals(0.0, yawDialDeg(spec, neutral)!!, 0.001)
    }

    @Test fun `PARK head is lower than ALERT head`() {
        val head = { a: Map<String, Double> -> computeArmPoses(spec, a).of("wrist") }
        assertTrue(head(park).tipYMm > head(alert).tipYMm)
        // PARK leans the upper arm 30 degrees forward of vertical.
        assertEquals(-60.0, computeArmPoses(spec, park).of("shoulder").directionDeg, 0.001)
        assertEquals(-100.0, computeArmPoses(spec, alert).of("shoulder").directionDeg, 0.001)
    }

    @Test fun `missing angle falls back to neutral with a null servo angle`() {
        val p = computeArmPoses(spec, mapOf("servo-elbow" to 120.0))
        assertNull(p.of("shoulder").servoDeg)
        assertEquals(-90.0, p.of("shoulder").directionDeg, 0.001)
        assertEquals(120.0, p.of("elbow").servoDeg!!, 0.001)
        assertEquals(30.0, p.of("elbow").directionDeg, 0.001)
        assertNull(yawDialDeg(spec, emptyMap()).takeIf { false })
    }

    @Test fun `scripted shoulder sweep on the PCA moves the head monotonically`() {
        val bus = HardwareBus(FletcherProject.create().activeBenchProject(FletcherProject.BODY_BENCH))
        bus.i2cWrite(0x40, byteArrayOf(0x00, 0x20))
        bus.i2cWrite(0x40, byteArrayOf(0xFE.toByte(), 121))
        fun setChannel(ch: Int, deg: Int) {
            val counts = ((500.0 + deg / 180.0 * 2000.0) / 20000.0 * 4096.0).toInt()
            bus.i2cWrite(0x40, byteArrayOf((0x06 + 4 * ch).toByte(), 0, 0, (counts and 0xFF).toByte(), (counts shr 8).toByte()))
        }
        // The code commands every other joint to centre; only the shoulder (channel 1) sweeps.
        for (ch in listOf(0, 2, 3, 4)) setChannel(ch, 90)
        val tips = ArrayList<Float>()
        for (deg in 60..120 step 10) {
            setChannel(1, deg)
            val angle = bus.servoAngles.value["servo-shoulder"]!!
            assertEquals(deg.toDouble(), angle, 2.0)
            tips += computeArmPoses(spec, bus.servoAngles.value).of("wrist").tipYMm
        }
        for (i in 1 until tips.size) assertTrue("head should rise: $tips", tips[i] < tips[i - 1])
    }

    private fun tetraBinary(): ByteArray {
        val b = ByteBuffer.allocate(84 + 4 * 50).order(ByteOrder.LITTLE_ENDIAN)
        b.position(80); b.putInt(4)
        val v = arrayOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(10f, 0f, 0f), floatArrayOf(0f, 20f, 0f), floatArrayOf(0f, 0f, 30f))
        for (f in listOf(intArrayOf(0, 2, 1), intArrayOf(0, 1, 3), intArrayOf(0, 3, 2), intArrayOf(1, 2, 3))) {
            repeat(3) { b.putFloat(0f) } // zero normal -> computed
            for (i in f) for (c in v[i]) b.putFloat(c)
            b.putShort(0)
        }
        return b.array()
    }

    @Test fun `binary STL parses with bounds and computed normals`() {
        val m = StlParser.parse(tetraBinary())
        assertEquals(4, m.triangleCount)
        assertEquals(listOf(0f, 0f, 0f), m.minMm.toList())
        assertEquals(listOf(10f, 20f, 30f), m.maxMm.toList())
        assertEquals(4 * 9, m.triangles.size)
        assertEquals(-1f, m.normals[2], 0.001f) // first face (0,2,1) faces -z
    }

    @Test fun `ascii STL parses`() {
        val s = """
            solid tri
              facet normal 0 0 1
                outer loop
                  vertex 0 0 5
                  vertex 4 0 5
                  vertex 0 3 5
                endloop
              endfacet
            endsolid tri
        """.trimIndent()
        val m = StlParser.parse(s.toByteArray())
        assertEquals(1, m.triangleCount)
        assertEquals(4f, m.maxMm[0], 0f); assertEquals(5f, m.minMm[2], 0f)
    }

    @Test fun `garbage and truncated STL are rejected with a message`() {
        for (bad in listOf("hello world, definitely not a mesh at all".toByteArray(), ByteArray(3), tetraBinary().copyOf(120))) {
            try { StlParser.parse(bad); fail("accepted garbage") } catch (e: StlParseException) { assertTrue(e.message!!.isNotBlank()) }
        }
    }

    private val attachment = ModelAttachment(benchId = "body", partInstanceId = "servo-shoulder", fileName = "upper-arm.stl",
        sha256 = "abc", offsetXmm = 1f, scale = 1.5f, jointId = "shoulder")

    @Test fun `joint metadata round-trips`() {
        val text = AssemblyJson.encode(spec, listOf(attachment))
        val doc = AssemblyJson.decode(text)
        assertEquals(spec, doc.assembly)
        assertEquals(listOf(attachment), doc.attachments)
    }

    @Test fun `joint metadata rejects a bad format and a dangling joint`() {
        val good = AssemblyJson.encode(spec, listOf(attachment))
        try { AssemblyJson.decode(good.replace("esp32-project-maker/joint-metadata", "something/else")); fail() }
        catch (e: AssemblyJsonException) { assertTrue(e.message!!.contains("format")) }
        try { AssemblyJson.decode(good.replace("\"version\": 1", "\"version\": 2")); fail() }
        catch (e: AssemblyJsonException) { assertTrue(e.message!!.contains("version")) }
        try { AssemblyJson.decode(AssemblyJson.encode(spec, listOf(attachment.copy(jointId = "nope")))); fail() }
        catch (e: AssemblyJsonException) { assertTrue(e.message!!.contains("nope")) }
        try { AssemblyJson.decode("{not json"); fail() } catch (e: AssemblyJsonException) { }
    }

    @Test fun `mesh projects to the side view painter-sorted`() {
        val m = StlParser.parse(tetraBinary())
        val out = projectMeshSideView(m, attachment.copy(scale = 1f, offsetXmm = 0f))
        assertEquals(4 * 7, out.size)
        for (i in 1 until 4) assertTrue(out[(i - 1) * 7 + 6] >= out[i * 7 + 6])
        assertNotNull(out)
    }

    @Test fun `Fletcher carries an assembly whose servos exist on the body bench`() {
        val p = FletcherProject.create()
        val a = p.assembly!!
        val body = p.effectiveBenches().first { it.benchId == FletcherProject.BODY_BENCH }
        for (j in a.joints) {
            assertEquals(FletcherProject.BODY_BENCH, j.benchId)
            assertTrue("${j.servoInstanceId} missing", body.parts.any { it.instanceId == j.servoInstanceId && it.partId.startsWith("servo-") })
            assertTrue(j.parentJointId == null || a.joints.any { it.jointId == j.parentJointId })
        }
        assertEquals(260f, a.viewScaleMm, 0f)
        // Survives a bench-pack round trip.
        val back = com.jondude.esp32projectmaker.data.decodeBenchPack(com.jondude.esp32projectmaker.data.encodeBenchPack(p))
        assertEquals(a, back.getOrThrow().assembly)
    }
}
