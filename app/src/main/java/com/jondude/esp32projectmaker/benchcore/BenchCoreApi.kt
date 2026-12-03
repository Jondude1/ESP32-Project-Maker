package com.jondude.esp32projectmaker.benchcore

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class BenchCoreStatus {
    NOT_CHECKED,
    REACHABLE,
    UNREACHABLE
}

data class HealthCheckResult(
    val status: BenchCoreStatus,
    val health: HealthResponse? = null,
    val detail: String? = null
)

/** HTTP helper for BenchCore `GET /health` and `GET /libraries`. Never throws to UI callers. */
object BenchCoreApi {

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun checkHealth(address: String, client: OkHttpClient = defaultClient): HealthCheckResult {
        return try {
            val url = benchCoreHttpBaseUrl(address) + "/health"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return HealthCheckResult(
                        status = BenchCoreStatus.UNREACHABLE,
                        detail = "HTTP ${resp.code}"
                    )
                }
                val body = resp.body?.string().orEmpty()
                val parsed = BenchCodec.decodeHealth(body).getOrNull()
                if (parsed != null && parsed.ok) {
                    HealthCheckResult(status = BenchCoreStatus.REACHABLE, health = parsed)
                } else {
                    HealthCheckResult(
                        status = BenchCoreStatus.UNREACHABLE,
                        detail = "unexpected /health payload"
                    )
                }
            }
        } catch (e: Throwable) {
            HealthCheckResult(
                status = BenchCoreStatus.UNREACHABLE,
                detail = e.message ?: e.javaClass.simpleName
            )
        }
    }

    /** Returns the service's library catalog, or null on any error (caller falls back to [DEFAULT_BENCHCORE_LIBRARIES]). */
    fun fetchLibraries(address: String, client: OkHttpClient = defaultClient): List<LibraryEntry>? {
        return try {
            val url = benchCoreHttpBaseUrl(address) + "/libraries"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                val parsed = BenchCodec.decodeLibraries(body).getOrNull() ?: return null
                parsed.libraries.takeIf { it.isNotEmpty() }
            }
        } catch (_: Throwable) {
            null
        }
    }
}
