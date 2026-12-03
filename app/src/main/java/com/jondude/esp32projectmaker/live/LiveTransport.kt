package com.jondude.esp32projectmaker.live

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

interface LiveTransportListener {
    fun onOpen()
    fun onMessage(text: String)
    fun onClosed(code: Int, reason: String)
    fun onError(error: Throwable, httpCode: Int? = null)
}

/** Minimal WebSocket transport abstraction for Live Helios sessions (mirrors BenchTransport). */
interface LiveTransport {
    fun connect(url: String, listener: LiveTransportListener)
    fun send(text: String): Boolean
    fun close(code: Int = 1000, reason: String = "normal")
}

fun defaultLiveOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS) // WebSockets stay open while session toggle is ON
    .writeTimeout(15, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()

/** Production WebSocket transport backed by OkHttp 4.12. Never includes query tokens in error messages. */
class OkHttpLiveTransport(
    private val client: OkHttpClient = defaultLiveOkHttpClient()
) : LiveTransport {

    @Volatile
    private var socket: WebSocket? = null

    override fun connect(url: String, listener: LiveTransportListener) {
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: Throwable) {
            listener.onError(IllegalArgumentException("Invalid relay address"))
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
                    val code = response?.code
                    val detail = if (response != null) {
                        val msg = buildString {
                            append("HTTP ").append(response.code)
                            if (response.message.isNotBlank()) append(" ").append(response.message)
                        }
                        RuntimeException(msg, t)
                    } else {
                        t
                    }
                    listener.onError(detail, httpCode = code)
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
