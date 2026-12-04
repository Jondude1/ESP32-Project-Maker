package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.data.FletcherProject
import com.jondude.esp32projectmaker.data.FletcherScript
import com.jondude.esp32projectmaker.data.FlashBinary
import com.jondude.esp32projectmaker.data.SHIM_FILES
import com.jondude.esp32projectmaker.data.buildArduinoPackage
import com.jondude.esp32projectmaker.data.buildMicroPythonPackage
import com.jondude.esp32projectmaker.data.flashChipString
import com.jondude.esp32projectmaker.data.sha256Hex
import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.effectiveBenches
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FlashPackageTest {
    private val shims = SHIM_FILES.associateWith { "# shim $it\n" }
    private val project = Project(id = "p1", name = "Blink", boardId = "esp32s3-devkitc-1")
    private val bench = BoardBench(
        benchId = "main", name = "Blink", boardId = "esp32s3-devkitc-1",
        microPythonCode = "print('hi')\n", arduinoCode = "void setup(){}\nvoid loop(){}\n"
    )

    @Test fun shimListMatchesAssets() {
        val dir = java.io.File("src/main/assets/pyshims")
        val onDisk = dir.listFiles { f -> f.name.endsWith(".py") }!!.map { it.name }.toSet()
        assertEquals(onDisk, SHIM_FILES.toSet())
    }

    @Test fun microPythonPackageContents() {
        val pkg = buildMicroPythonPackage(project, bench, shims, now = 1L)
        assertEquals("print('hi')\n", String(pkg.contents.getValue("main.py")))
        for (s in SHIM_FILES) assertTrue("missing $s", pkg.contents.containsKey(s))
        assertEquals(1 + SHIM_FILES.size, pkg.manifest.files.size)
        for (f in pkg.manifest.files) {
            val bytes = pkg.contents.getValue(f.path)
            assertEquals(sha256Hex(bytes), f.sha256)
            assertEquals(bytes.size, f.sizeBytes)
            assertEquals(null, f.address)
            assertTrue(f.runsOnHardware)
        }
        assertEquals("micropython", pkg.manifest.language)
        assertEquals("esp32s3", pkg.manifest.chip)
    }

    @Test fun packageHashStableAndSensitive() {
        val a = buildMicroPythonPackage(project, bench, shims, now = 1L).manifest.packageHash
        val b = buildMicroPythonPackage(project, bench, shims, now = 999L).manifest.packageHash
        val c = buildMicroPythonPackage(project, bench.copy(microPythonCode = "print('bye')\n"), shims, now = 1L).manifest.packageHash
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(64, a.length)
    }

    @Test fun manifestAndRequestUseFlashdKeys() {
        val pkg = buildMicroPythonPackage(project, bench, shims, now = 5L)
        val req = Json.parseToJsonElement(pkg.requestJson(expectedMac = "aa:bb", flashFirmware = true, port = "/dev/ttyACM0")).jsonObject
        assertEquals(setOf("manifest", "files", "expectedMac", "flashFirmware", "port"), req.keys)
        assertEquals("aa:bb", req["expectedMac"]!!.jsonPrimitive.content)
        assertTrue(req["flashFirmware"]!!.jsonPrimitive.boolean)
        val m = req["manifest"]!!.jsonObject
        assertEquals(
            setOf(
                "format", "version", "projectId", "projectName", "createdAtEpochMs", "language", "chip",
                "benchId", "boardName", "files", "packageHash"
            ),
            m.keys
        )
        assertEquals("esp32-project-maker/flash-package", m["format"]!!.jsonPrimitive.content)
        assertEquals(1, m["version"]!!.jsonPrimitive.content.toInt())
        for (f in m["files"]!!.jsonArray) {
            assertEquals(setOf("path", "sha256", "sizeBytes", "address", "runsOnHardware"), f.jsonObject.keys)
        }
        val files = req["files"]!!.jsonObject
        assertEquals(pkg.contents.keys, files.keys)
        assertEquals(
            "print('hi')\n",
            String(Base64.getDecoder().decode(files["main.py"]!!.jsonPrimitive.content))
        )
    }

    @Test fun arduinoPackageSegments() {
        val bins = listOf(
            FlashBinary("bootloader.bin", "0x0", byteArrayOf(1, 2, 3)),
            FlashBinary("app.bin", "0x10000", byteArrayOf(4, 5, 6, 7))
        )
        val pkg = buildArduinoPackage(project, bench, bins, now = 1L)
        val byPath = pkg.manifest.files.associateBy { it.path }
        val sketch = byPath.getValue("sketch.ino")
        assertEquals(null, sketch.address)
        assertEquals(false, sketch.runsOnHardware)
        assertEquals("0x10000", byPath.getValue("app.bin").address)
        assertEquals("0x0", byPath.getValue("bootloader.bin").address)
        assertTrue(byPath.getValue("app.bin").runsOnHardware)
        assertEquals("arduino", pkg.manifest.language)
        val raw = Json.parseToJsonElement(pkg.requestJson()).jsonObject["manifest"]!!.jsonObject["files"]!!.jsonArray
        assertTrue(raw.any { it.jsonObject["address"] is JsonNull })
    }

    @Test fun chipStrings() {
        assertEquals("esp32s3", flashChipString("ESP32-S3 (WROOM-1)"))
        assertEquals("esp32s3", flashChipString("ESP32-S3"))
        assertEquals("esp32", flashChipString("ESP32 (WROOM-32)"))
        assertEquals("esp32c3", flashChipString("ESP32-C3 (MINI-1)"))
    }

    @Test fun fletcherBodyRoundTrip() {
        val full = FletcherProject.create()
        val body = full.effectiveBenches().first { it.benchId == FletcherProject.BODY_BENCH }
        val pkg = buildMicroPythonPackage(full, body, shims, now = 1L)
        assertEquals(FletcherScript.BODY, String(pkg.contents.getValue("main.py")))
        assertEquals("esp32s3", pkg.manifest.chip)
        assertEquals("body", pkg.manifest.benchId)
    }
}
