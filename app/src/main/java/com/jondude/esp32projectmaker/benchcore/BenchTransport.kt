package com.jondude.esp32projectmaker.benchcore

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

interface BenchTransportListener {
    fun onOpen()
    fun onMessage(text: String)
    fun onClosed(code: Int, reason: String)
    fun onError(error: Throwable)
}

/** Minimal WebSocket transport abstraction so JVM tests can inject a fake transport. */
interface BenchTransport {
    fun connect(url: String, listener: BenchTransportListener)
    fun send(text: String): Boolean
    fun close(code: Int = 1000, reason: String = "normal")
}

fun defaultBenchOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS) // WebSockets stay open indefinitely
    .writeTimeout(15, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()

/** Production WebSocket transport backed by OkHttp 4.12. */
class OkHttpBenchTransport(
    private val client: OkHttpClient = defaultBenchOkHttpClient()
) : BenchTransport {

    @Volatile
    private var socket: WebSocket? = null

    override fun connect(url: String, listener: BenchTransportListener) {
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: Throwable) {
            listener.onError(e)
            return
        }
        socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    listener.onOpen()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    listener.onMessage(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    socket = null
                    listener.onClosed(code, reason)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    socket = null
                    val detail = if (response != null) {
                        val body = runCatching { response.body?.string() }.getOrNull().orEmpty().trim()
                        val msg = buildString {
                            append("HTTP ").append(response.code)
                            if (response.message.isNotBlank()) append(" ").append(response.message)
                            if (body.isNotBlank()) append(": ").append(body.take(200))
                        }
                        RuntimeException(msg, t)
                    } else {
                        t
                    }
                    listener.onError(detail)
                }
            }
        )
    }

    override fun send(text: String): Boolean = socket?.send(text) ?: false

    override fun close(code: Int, reason: String) {
        val ws = socket
        socket = null
        ws?.close(code, reason)
    }
}
