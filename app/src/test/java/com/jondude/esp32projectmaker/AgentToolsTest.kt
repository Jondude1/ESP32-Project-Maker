package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolsTest {

    @Test
    fun `place_part adds part with friendly sequential id, announces, and undo restores pre-place project`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        val before = fake.project

        val res = tools.execute(
            "place_part",
            buildJsonObject {
                put("part_type", "led-red")
                put("x", 500)
                put("y", 300)
            }
        )
        assertTrue(res.ok)
        assertTrue("announcement should mention display name and instance id: ${res.announcement}",
            res.announcement.contains("LED red") && res.announcement.contains("led-red-1"))
        assertEquals(1, fake.project.parts.size)
        assertEquals("led-red-1", fake.project.parts.single().instanceId)
        assertEquals(500f, fake.project.parts.single().x)
        assertEquals(300f, fake.project.parts.single().y)

        val second = tools.execute("place_part", buildJsonObject { put("part_type", "led-red") })
        assertTrue(second.ok)
        assertEquals("led-red-2", fake.project.parts[1].instanceId)

        val undo2 = tools.undo()
        assertTrue(undo2.ok)
        assertTrue(undo2.announcement.startsWith("Undid: "))
        assertEquals(1, fake.project.parts.size)

        val undo1 = tools.undo()
        assertTrue(undo1.ok)
        assertEquals(before, fake.project)
        assertFalse(tools.canUndo)
    }

    @Test
    fun `place_part rejects unknown part type without pushing undo`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)

        val res = tools.execute("place_part", buildJsonObject { put("part_type", "flux-capacitor") })
        assertFalse(res.ok)
        assertTrue(res.announcement.contains("flux-capacitor"))
        assertTrue(fake.project.parts.isEmpty())
        assertFalse(tools.canUndo)
    }

    @Test
    fun `add_wire connects board to part pin and rejects bogus pin and duplicate`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        tools.execute("place_part", buildJsonObject { put("part_type", "dht22") })

        val okWire = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "board.GPIO4")
                put("to", "dht22-1.DATA")
            }
        )
        assertTrue(okWire.ok)
        assertTrue(okWire.announcement.contains("board.GPIO4"))
        assertTrue(okWire.announcement.contains("dht22-1.DATA"))
        assertEquals(1, fake.project.wires.size)

        // Duplicate (same direction and reversed direction) must fail.
        val dup1 = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "board.GPIO4")
                put("to", "dht22-1.DATA")
            }
        )
        assertFalse(dup1.ok)
        val dup2 = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "dht22-1.DATA")
                put("to", "board.GPIO4")
            }
        )
        assertFalse(dup2.ok)
        assertEquals(1, fake.project.wires.size)

        // Bogus pin must fail cleanly.
        val bogusPin = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "board.GPIO999")
                put("to", "dht22-1.DATA")
            }
        )
        assertFalse(bogusPin.ok)
        assertTrue(bogusPin.announcement.contains("GPIO999"))

        // Bogus instance must fail cleanly.
        val bogusInst = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "board.GPIO4")
                put("to", "ghost-1.DATA")
            }
        )
        assertFalse(bogusInst.ok)
        assertTrue(bogusInst.announcement.contains("ghost-1"))

        // Rail label convenience (e.g. board.3V3 -> canonical board.3V3@L0) works cleanly.
        val railWire = tools.execute(
            "add_wire",
            buildJsonObject {
                put("from", "board.3V3")
                put("to", "dht22-1.VCC")
            }
        )
        assertTrue(railWire.ok)
        assertEquals(2, fake.project.wires.size)
        assertTrue(fake.project.wires[1].from.pinId.startsWith("3V3"))
    }

    @Test
    fun `set_code and read_code round-trip for both MicroPython and Arduino`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)

        val pyCode = "from machine import Pin\nprint('hello bench')\n"
        val inoCode = "void setup() { Serial.begin(115200); }\nvoid loop() {}\n"

        val setPy = tools.execute(
            "set_code",
            buildJsonObject {
                put("language", "micropython")
                put("text", pyCode)
            }
        )
        assertTrue(setPy.ok)
        val readPy = tools.execute("read_code", buildJsonObject { put("language", "micropython") })
        assertTrue(readPy.ok)
        assertEquals(pyCode, readPy.data?.jsonObject?.get("text")?.jsonPrimitive?.content)

        val setIno = tools.execute(
            "set_code",
            buildJsonObject {
                put("language", "arduino")
                put("text", inoCode)
            }
        )
        assertTrue(setIno.ok)
        val readIno = tools.execute("read_code", buildJsonObject { put("language", "arduino") })
        assertTrue(readIno.ok)
        assertEquals(inoCode, readIno.data?.jsonObject?.get("text")?.jsonPrimitive?.content)

        // Undo reverts Arduino code while preserving MicroPython code.
        assertTrue(tools.undo().ok)
        assertEquals("", fake.code(CodeLanguage.ARDUINO))
        assertEquals(pyCode, fake.code(CodeLanguage.MICROPYTHON))
    }

    @Test
    fun `run-lock refuses mutations while running and allows stop`() {
        val fake = FakeBenchController(DemoProject.create())
        val tools = AgentTools(fake)
        val frozenProject = fake.project

        fake.runState = RunState.RUNNING

        val placeRes = tools.execute("place_part", buildJsonObject { put("part_type", "led-green") })
        assertFalse(placeRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, placeRes.announcement)

        val moveRes = tools.execute(
            "move_part",
            buildJsonObject { put("instance", "led1"); put("x", 10); put("y", 20) }
        )
        assertFalse(moveRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, moveRes.announcement)

        val removeRes = tools.execute("remove_part", buildJsonObject { put("instance", "led1") })
        assertFalse(removeRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, removeRes.announcement)

        val wireRes = tools.execute(
            "add_wire",
            buildJsonObject { put("from", "board.GPIO4"); put("to", "led1.A") }
        )
        assertFalse(wireRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, wireRes.announcement)

        val removeWireRes = tools.execute("remove_wire", buildJsonObject { put("wire_id", "w1") })
        assertFalse(removeWireRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, removeWireRes.announcement)

        val codeRes = tools.execute(
            "set_code",
            buildJsonObject { put("language", "micropython"); put("text", "print(1)") }
        )
        assertFalse(codeRes.ok)
        assertEquals(AgentTools.LOCKED_MESSAGE, codeRes.announcement)

        val runAgain = tools.execute("run", buildJsonObject { put("language", "micropython") })
        assertFalse(runAgain.ok)

        assertEquals(frozenProject, fake.project)

        // stop is always allowed.
        val stopRes = tools.execute("stop")
        assertTrue(stopRes.ok)
        assertEquals(RunState.IDLE, fake.runState)

        // Now edits work again.
        val placeAfterStop = tools.execute("place_part", buildJsonObject { put("part_type", "led-green") })
        assertTrue(placeAfterStop.ok)
    }

    @Test
    fun `count_parts reports total, per-partId counts, and per-instance list`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        tools.execute("place_part", buildJsonObject { put("part_type", "led-red") })
        tools.execute("place_part", buildJsonObject { put("part_type", "led-red") })
        tools.execute("place_part", buildJsonObject { put("part_type", "dht22") })

        val res = tools.execute("count_parts")
        assertTrue(res.ok)
        val obj = res.data!!.jsonObject
        assertEquals(3, obj["total"]!!.jsonPrimitive.int)
        val byPart = obj["byPartId"]!!.jsonObject
        assertEquals(2, byPart["led-red"]!!.jsonPrimitive.int)
        assertEquals(1, byPart["dht22"]!!.jsonPrimitive.int)
        val instances = obj["instances"]!!.jsonArray
        assertEquals(3, instances.size)
        assertEquals(
            setOf("led-red-1", "led-red-2", "dht22-1"),
            instances.map { it.jsonObject["instanceId"]!!.jsonPrimitive.content }.toSet()
        )
    }

    @Test
    fun `highlight tools set and clear highlight and structural edit clears it`() {
        val fake = FakeBenchController(DemoProject.create())
        val tools = AgentTools(fake)

        val hp = tools.execute("highlight_part", buildJsonObject { put("instance", "dht1") })
        assertTrue(hp.ok)
        assertEquals("dht1", fake.highlight?.partInstanceId)

        val hpin = tools.execute(
            "highlight_pin",
            buildJsonObject {
                put("pins", buildJsonArray {
                    add(kotlinx.serialization.json.JsonPrimitive("board.GPIO33"))
                    add(kotlinx.serialization.json.JsonPrimitive("dht1.DATA"))
                })
            }
        )
        assertTrue(hpin.ok)
        assertEquals(
            setOf(PinRef(BOARD_INSTANCE, "GPIO33"), PinRef("dht1", "DATA")),
            fake.highlight?.pins
        )

        val hw = tools.execute("highlight_wire", buildJsonObject { put("wire_id", "w3") })
        assertTrue(hw.ok)
        assertEquals("w3", fake.highlight?.wireId)

        val clr = tools.execute("clear_highlight")
        assertTrue(clr.ok)
        assertNull(fake.highlight)

        // Structural edit auto-clears highlight.
        tools.execute("highlight_part", buildJsonObject { put("instance", "led1") })
        assertNotNull(fake.highlight)
        tools.execute("move_part", buildJsonObject { put("instance", "led1"); put("x", 700); put("y", 450) })
        assertNull(fake.highlight)
    }

    @Test
    fun `remove_part removes attached wires and undo restores both part and wires`() {
        val fake = FakeBenchController(DemoProject.create())
        val tools = AgentTools(fake)
        val initialWireCount = fake.project.wires.size
        val dhtWireCount = fake.project.wires.count {
            it.from.instanceId == "dht1" || it.to.instanceId == "dht1"
        }
        assertTrue(dhtWireCount > 0)

        val rm = tools.execute("remove_part", buildJsonObject { put("instance", "dht1") })
        assertTrue(rm.ok)
        assertTrue(fake.project.parts.none { it.instanceId == "dht1" })
        assertTrue(fake.project.wires.none { it.from.instanceId == "dht1" || it.to.instanceId == "dht1" })
        assertEquals(initialWireCount - dhtWireCount, fake.project.wires.size)

        val undo = tools.undo()
        assertTrue(undo.ok)
        assertTrue(fake.project.parts.any { it.instanceId == "dht1" })
        assertEquals(initialWireCount, fake.project.wires.size)
    }

    @Test
    fun `read_bench, read_console, and read_checks reflect live state`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        repeat(40) { i -> fake.console += "line-$i" }
        // Place an unpowered DHT22 so Validator produces warnings.
        tools.execute("place_part", buildJsonObject { put("part_type", "dht22") })

        val bench = tools.execute("read_bench")
        assertTrue(bench.ok)
        val snapObj = bench.data!!.jsonObject
        assertEquals("esp32-devkitc-v4", snapObj["boardId"]!!.jsonPrimitive.content)
        assertEquals(1, snapObj["parts"]!!.jsonArray.size)
        assertEquals(30, snapObj["consoleTail"]!!.jsonArray.size)

        val con = tools.execute("read_console")
        assertTrue(con.ok)
        val lines = con.data!!.jsonObject["lines"]!!.jsonArray
        assertEquals(30, lines.size)
        assertEquals("line-10", lines.first().jsonPrimitive.content)
        assertEquals("line-39", lines.last().jsonPrimitive.content)

        val checks = tools.execute("read_checks")
        assertTrue(checks.ok)
        assertTrue(checks.data!!.jsonObject["warnings"]!!.jsonPrimitive.int >= 2)
    }

    @Test
    fun `undo stack is capped at 50 entries`() {
        val fake = FakeBenchController()
        val tools = AgentTools(fake)
        repeat(60) { i ->
            val res = tools.execute(
                "set_code",
                buildJsonObject {
                    put("language", "micropython")
                    put("text", "print($i)")
                }
            )
            assertTrue(res.ok)
        }
        assertEquals(AgentTools.UNDO_CAP, tools.undoDepth)
        var undone = 0
        while (tools.undo().ok) undone++
        assertEquals(AgentTools.UNDO_CAP, undone)
        assertFalse(tools.execute("undo", JsonObject(emptyMap())).ok)
    }
}
