package com.jondude.esp32projectmaker

import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.live.DEFAULT_LIVE_RELAY_URL
import com.jondude.esp32projectmaker.live.LIVE_ACTOR_PREFIX
import com.jondude.esp32projectmaker.live.LiveSessionClient
import com.jondude.esp32projectmaker.live.LiveSessionConfig
import com.jondude.esp32projectmaker.live.LiveSessionSettings
import com.jondude.esp32projectmaker.live.LiveSessionState
import com.jondude.esp32projectmaker.live.LiveSessionStatus
import com.jondude.esp32projectmaker.live.LiveTransport
import com.jondude.esp32projectmaker.live.LiveTransportListener
import com.jondude.esp32projectmaker.live.buildLiveSessionUrl
import com.jondude.esp32projectmaker.live.normalizeLiveRelayBaseUrl
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.runtime.RunState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LiveSessionTest {

    private val json = Json { ignoreUnknownKeys = true }

    private class FakeLiveTransport : LiveTransport {
        var connectedUrl: String? = null
        var listener: LiveTransportListener? = null
        val sent: MutableList<String> = mutableListOf()
        var closed: Boolean = false

        override fun connect(url: String, listener: LiveTransportListener) {
            connectedUrl = url
            this.listener = listener
        }

        override fun send(text: String): Boolean {
            if (closed) return false
            sent += text
            return true
        }

        override fun close(code: Int, reason: String) {
            closed = true
        }

        fun simulateOpen() {
            listener?.onOpen()
        }

        fun simulateMessage(text: String) {
            listener?.onMessage(text)
        }

        fun simulateClosed(code: Int, reason: String = "") {
            closed = true
            listener?.onClosed(code, reason)
        }

        fun simulateError(error: Throwable, httpCode: Int? = null) {
            closed = true
            listener?.onError(error, httpCode)
        }
    }

    @Test
    fun `hello frame is sent on open with current project name and URL contains role=app`() {
        val fakeBench = FakeBenchController(DemoProject.create())
        val tools = AgentTools(fakeBench)
        val transports = mutableListOf<FakeLiveTransport>()
        val states = mutableListOf<LiveSessionState>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { FakeLiveTransport().also { transports += it } },
            onState = { states += it }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "unit-test-token")
        assertEquals(1, transports.size)
        assertEquals(LiveSessionStatus.CONNECTING, states.last().status)
        assertTrue(transports[0].connectedUrl!!.contains("role=app"))
        assertTrue(transports[0].connectedUrl!!.contains("token=unit-test-token"))

        transports[0].simulateOpen()
        assertEquals(LiveSessionStatus.ON, states.last().status)
        assertEquals(1, transports[0].sent.size)
        val hello = json.parseToJsonElement(transports[0].sent[0]).jsonObject
        assertEquals("hello", hello["type"]?.jsonPrimitive?.content)
        assertEquals(fakeBench.project.name, hello["project"]?.jsonPrimitive?.content)
    }

    @Test
    fun `request frame executes tool on fake bench, announces with Helios live prefix, replies with same id, and undo works`() {
        val fakeBench = FakeBenchController(
            Project(id = "empty-bench", name = "Empty DevKitC", boardId = "esp32-devkitc-v4")
        )
        val tools = AgentTools(fakeBench)
        val transport = FakeLiveTransport()
        val announcements = mutableListOf<Pair<String, Boolean>>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { transport },
            onAnnouncement = { msg, ok -> announcements += msg to ok }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "tok")
        transport.simulateOpen()
        transport.sent.clear() // ignore hello frame

        // 1. place_part
        transport.simulateMessage(
            """{"type":"request","id":"req-1","tool":"place_part","args":{"part_type":"led-red","x":410,"y":420},"from":"helios"}"""
        )
        assertEquals(1, fakeBench.project.parts.size)
        assertEquals("led-red-1", fakeBench.project.parts[0].instanceId)
        assertEquals(1, announcements.size)
        assertTrue(announcements[0].second)
        assertTrue(announcements[0].first.startsWith(LIVE_ACTOR_PREFIX))
        assertTrue(announcements[0].first.contains("led-red-1"))

        assertEquals(1, transport.sent.size)
        val placeRes = json.parseToJsonElement(transport.sent[0]).jsonObject
        assertEquals("result", placeRes["type"]?.jsonPrimitive?.content)
        assertEquals("req-1", placeRes["id"]?.jsonPrimitive?.content)
        assertEquals(true, placeRes["ok"]?.jsonPrimitive?.boolean)
        assertTrue(placeRes["announcement"]?.jsonPrimitive?.content.orEmpty().contains("led-red-1"))
        assertEquals("led-red-1", placeRes["data"]?.jsonObject?.get("instanceId")?.jsonPrimitive?.content)

        // 2. read_bench
        transport.simulateMessage("""{"type":"request","id":"req-2","tool":"read_bench","args":{}}""")
        val readRes = json.parseToJsonElement(transport.sent[1]).jsonObject
        assertEquals("req-2", readRes["id"]?.jsonPrimitive?.content)
        assertEquals(true, readRes["ok"]?.jsonPrimitive?.boolean)
        assertNotNull(readRes["data"]?.jsonObject?.get("parts"))

        // 3. undo restores empty bench
        transport.simulateMessage("""{"type":"request","id":"req-3","tool":"undo","args":{}}""")
        val undoRes = json.parseToJsonElement(transport.sent[2]).jsonObject
        assertEquals("req-3", undoRes["id"]?.jsonPrimitive?.content)
        assertEquals(true, undoRes["ok"]?.jsonPrimitive?.boolean)
        assertEquals(0, fakeBench.project.parts.size)
        assertTrue(announcements.last().first.startsWith(LIVE_ACTOR_PREFIX))
        assertTrue(announcements.last().first.contains("Undid:"))
    }

    @Test
    fun `ping request replies with pong data without adding transcript announcements`() {
        val fakeBench = FakeBenchController(DemoProject.create())
        val tools = AgentTools(fakeBench)
        val transport = FakeLiveTransport()
        val announcements = mutableListOf<Pair<String, Boolean>>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { transport },
            onAnnouncement = { msg, ok -> announcements += msg to ok }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "tok")
        transport.simulateOpen()
        transport.sent.clear()

        transport.simulateMessage("""{"type":"request","id":"ping-99","tool":"ping","args":{}}""")
        assertEquals(1, transport.sent.size)
        val res = json.parseToJsonElement(transport.sent[0]).jsonObject
        assertEquals("result", res["type"]?.jsonPrimitive?.content)
        assertEquals("ping-99", res["id"]?.jsonPrimitive?.content)
        assertEquals(true, res["ok"]?.jsonPrimitive?.boolean)
        assertEquals("pong", res["announcement"]?.jsonPrimitive?.content)
        assertEquals(true, res["data"]?.jsonObject?.get("pong")?.jsonPrimitive?.boolean)
        assertEquals(fakeBench.project.name, res["data"]?.jsonObject?.get("project")?.jsonPrimitive?.content)
        assertTrue("ping should not clutter Guide transcript", announcements.isEmpty())
    }

    @Test
    fun `run lock refuses mutating request and surfaces ok=false error frame`() {
        val fakeBench = FakeBenchController(DemoProject.create()).apply {
            runState = RunState.RUNNING
        }
        val tools = AgentTools(fakeBench)
        val transport = FakeLiveTransport()
        val announcements = mutableListOf<Pair<String, Boolean>>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { transport },
            onAnnouncement = { msg, ok -> announcements += msg to ok }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "tok")
        transport.simulateOpen()
        transport.sent.clear()

        transport.simulateMessage(
            """{"type":"request","id":"req-lock","tool":"place_part","args":{"part_type":"dht22"}}"""
        )
        val res = json.parseToJsonElement(transport.sent[0]).jsonObject
        assertEquals("req-lock", res["id"]?.jsonPrimitive?.content)
        assertEquals(false, res["ok"]?.jsonPrimitive?.boolean)
        assertTrue(res["error"]?.jsonPrimitive?.content.orEmpty().contains("locked", ignoreCase = true))
        assertFalse(announcements.single().second)
        assertTrue(announcements.single().first.startsWith(LIVE_ACTOR_PREFIX))
    }

    @Test
    fun `bad token surfaces as ERROR immediately on close code and HTTP 401 without retrying`() {
        val fakeBench = FakeBenchController()
        val tools = AgentTools(fakeBench)
        val transports = mutableListOf<FakeLiveTransport>()
        val states = mutableListOf<LiveSessionState>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { FakeLiveTransport().also { transports += it } },
            onState = { states += it }
        )

        // Simulate auth rejection via WebSocket close code (e.g. 4401 / 1008)
        client.start(DEFAULT_LIVE_RELAY_URL, "bad-tok")
        assertEquals(1, transports.size)
        transports[0].simulateClosed(4401, "unauthorized")
        assertEquals(LiveSessionStatus.ERROR, states.last().status)
        assertEquals("must not retry on auth close code", 1, transports.size)

        // Simulate auth rejection via HTTP 401 upgrade failure
        client.start(DEFAULT_LIVE_RELAY_URL, "bad-tok-2")
        assertEquals(2, transports.size)
        transports[1].simulateError(RuntimeException("HTTP 401 Unauthorized"), httpCode = 401)
        assertEquals(LiveSessionStatus.ERROR, states.last().status)
        assertTrue(states.last().detail.orEmpty().contains("401"))
        assertEquals("must not retry on HTTP 401", 2, transports.size)
    }

    @Test
    fun `unexpected failure retries exactly once then surfaces ERROR with no retry loop`() {
        val fakeBench = FakeBenchController()
        val tools = AgentTools(fakeBench)
        val transports = mutableListOf<FakeLiveTransport>()
        val states = mutableListOf<LiveSessionState>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { FakeLiveTransport().also { transports += it } },
            onState = { states += it }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "good-tok")
        assertEquals(1, transports.size)

        // First failure triggers the single retry
        transports[0].simulateError(RuntimeException("connection refused"))
        assertEquals(2, transports.size)
        assertEquals(LiveSessionStatus.CONNECTING, states.last().status)

        // Second failure surfaces ERROR and stops retrying
        transports[1].simulateError(RuntimeException("connection refused"))
        assertEquals(2, transports.size)
        assertEquals(LiveSessionStatus.ERROR, states.last().status)
        assertTrue(states.last().detail.orEmpty().contains("connection refused"))
    }

    @Test
    fun `stop ends session to OFF and ignores late callbacks from old transport`() {
        val fakeBench = FakeBenchController()
        val tools = AgentTools(fakeBench)
        val transport = FakeLiveTransport()
        val states = mutableListOf<LiveSessionState>()
        val client = LiveSessionClient(
            tools = tools,
            controller = fakeBench,
            transportFactory = { transport },
            onState = { states += it }
        )

        client.start(DEFAULT_LIVE_RELAY_URL, "tok")
        transport.simulateOpen()
        assertEquals(LiveSessionStatus.ON, states.last().status)

        client.stop()
        assertTrue(transport.closed)
        assertEquals(LiveSessionStatus.OFF, states.last().status)

        // Late error after stop must not flip state to ERROR or retry
        transport.simulateError(RuntimeException("socket closed"))
        assertEquals(LiveSessionStatus.OFF, states.last().status)
    }

    @Test
    fun `LiveSessionSettings persists config, redacts token in toString, and normalizes relay URLs`() {
        val dir: File = Files.createTempDirectory("live-settings-test").toFile()
        try {
            val store = LiveSessionSettings(dir)
            val initial = store.load()
            assertEquals(DEFAULT_LIVE_RELAY_URL, initial.address)
            assertEquals("", initial.token)

            val saved = store.save(LiveSessionConfig("ws://100.67.98.121:8651", "secret-token-xyz"))
            assertFalse(saved.toString().contains("secret-token-xyz"))
            assertTrue(saved.toString().contains("<redacted>"))

            val reloaded = store.load()
            assertEquals("ws://100.67.98.121:8651", reloaded.address)
            assertEquals("secret-token-xyz", reloaded.token)

            assertEquals("ws://100.67.98.121:8651/session", normalizeLiveRelayBaseUrl("http://100.67.98.121:8651"))
            assertEquals("ws://100.67.98.121:8651/session", normalizeLiveRelayBaseUrl("100.67.98.121:8651"))
            assertEquals(
                "ws://100.67.98.121:8651/session?role=app&token=abc123",
                buildLiveSessionUrl("ws://100.67.98.121:8651/session?old=1", "abc123")
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
