package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.flash.CompileClient
import com.jondude.esp32projectmaker.flash.FlashClient
import com.jondude.esp32projectmaker.flash.FlashSettings
import com.jondude.esp32projectmaker.flash.FlashSettingsData
import com.jondude.esp32projectmaker.flash.FlashTransport
import com.jondude.esp32projectmaker.flash.HttpReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

private class FakeTransport(val reply: (String, String, Map<String, String>, String?) -> HttpReply) : FlashTransport {
    val calls = mutableListOf<Triple<String, String, Map<String, String>>>()
    var lastBody: String? = null
    override fun get(url: String, headers: Map<String, String>): HttpReply {
        calls += Triple("GET", url, headers); return reply("GET", url, headers, null)
    }
    override fun post(url: String, headers: Map<String, String>, jsonBody: String): HttpReply {
        calls += Triple("POST", url, headers); lastBody = jsonBody; return reply("POST", url, headers, jsonBody)
    }
}

class FlashClientTest {
    private val settings = FlashSettingsData(baseUrl = "http://pi:8652/", token = "sekret")

    @Test fun healthAndDetectParse() {
        val t = FakeTransport { _, url, _, _ ->
            when {
                url.endsWith("/health") -> HttpReply(200, """{"ok":true,"service":"flashd","version":"1.0.0","espflash":true,"firmware":["a.bin"]}""")
                url.endsWith("/detect") -> HttpReply(200, """{"devices":[{"port":"/dev/ttyACM0","chip":"ESP32-S3","mac":"aa:bb","flashSize":"8MB"}]}""")
                else -> HttpReply(404, "")
            }
        }
        val c = FlashClient(t) { settings }
        val h = c.health()!!
        assertEquals("1.0.0", h.version); assertTrue(h.espflash); assertEquals(listOf("a.bin"), h.firmware)
        assertFalse(t.calls[0].third.containsKey("Authorization"))
        val d = c.detect()
        assertEquals("aa:bb", d.value!!.single().mac)
        assertEquals("Bearer sekret", t.calls[1].third["Authorization"])
        assertEquals("http://pi:8652/detect", t.calls[1].second)
    }

    @Test fun postJobSendsTokenAndReturnsId() {
        val t = FakeTransport { _, _, _, _ -> HttpReply(202, """{"jobId":"job-7"}""") }
        val r = FlashClient(t) { settings }.postJob("{}")
        assertEquals("job-7", r.value)
        assertEquals("Bearer sekret", t.calls.single().third["Authorization"])
        assertEquals("{}", t.lastBody)
    }

    @Test fun getJobParsesDoneAndError() {
        val done = FakeTransport { _, _, _, _ -> HttpReply(200, """{"jobId":"j","status":"done","log":"ok","result":{"bootLog":"hi"}}""") }
        val j = FlashClient(done) { settings }.getJob("j").value!!
        assertEquals("done", j.status); assertEquals("ok", j.log); assertTrue(j.resultJson!!.contains("bootLog")); assertNull(j.error)
        val err = FakeTransport { _, _, _, _ -> HttpReply(200, """{"jobId":"j","status":"error","log":"x","result":{"error":"wrong board"}}""") }
        val e = FlashClient(err) { settings }.getJob("j").value!!
        assertEquals("error", e.status); assertEquals("wrong board", e.error)
    }

    @Test fun unauthorizedIsAPlainMessage() {
        val t = FakeTransport { _, _, _, _ -> HttpReply(401, """{"ok":false,"error":"bad or missing token"}""") }
        val c = FlashClient(t) { settings }
        for (msg in listOf(c.detect().error, c.postJob("{}").error, c.getJob("x").error)) {
            assertNotNull(msg); assertTrue(msg!!, msg.contains("rejected the token"))
        }
    }

    @Test fun unreachableNeverThrows() {
        val t = FakeTransport { _, _, _, _ -> HttpReply(0, "timeout") }
        val c = FlashClient(t) { settings }
        assertNull(c.health())
        assertTrue(c.detect().error!!.contains("timeout"))
    }

    @Test fun compileOkParsesBinaries() {
        val b64 = Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7))
        val t = FakeTransport { _, _, _, _ -> HttpReply(200, """{"ok":true,"binaries":[{"name":"app.bin","address":"0x10000","base64":"$b64"}]}""") }
        val out = CompileClient(t) { settings.copy(compileUrl = "http://h:8653") }.compile("b", "esp32s3", "void setup(){}", listOf("Servo"))
        assertTrue(out.ok)
        assertEquals("0x10000", out.binaries.single().address)
        assertEquals(listOf<Byte>(9, 8, 7), out.binaries.single().bytes.toList())
        assertEquals("http://h:8653/compile", t.calls.single().second)
        assertTrue(t.lastBody!!.contains("\"libraries\""))
    }

    @Test fun compileFailureKeepsStageAndMessage() {
        val t = FakeTransport { _, _, _, _ -> HttpReply(200, """{"ok":false,"stage":"libraries","message":"BenchSensors is simulator-only"}""") }
        val out = CompileClient(t) { settings }.compile("b", "esp32s3", "x", listOf("BenchSensors"))
        assertFalse(out.ok)
        assertEquals("libraries", out.stage)
        assertEquals("BenchSensors is simulator-only", out.message)
    }

    @Test fun settingsRedactTokenAndRoundTrip() {
        assertFalse(settings.toString().contains("sekret"))
        val dir = java.nio.file.Files.createTempDirectory("flash").toFile()
        val s = FlashSettings(dir)
        assertEquals("http://192.168.4.44:8652", s.load().baseUrl)
        s.save(settings)
        assertEquals("sekret", s.load().token)
        dir.deleteRecursively()
    }
}
