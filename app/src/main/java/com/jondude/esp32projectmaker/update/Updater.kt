package com.jondude.esp32projectmaker.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A published release the installed app could update to. */
data class ReleaseInfo(val version: String, val apkName: String, val apkUrl: String)

/**
 * Semver-ish numeric compare: true when [remote] is strictly newer than [current]. A leading "v" is ignored; missing
 * parts count as 0 ("1.2" == "1.2.0"); anything after a "-" (pre-release) or "+" (build) is ignored; non-numeric
 * parts count as 0.
 */
fun isNewer(remote: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        .split('.').map { it.trim().toIntOrNull() ?: 0 }
    val r = parts(remote)
    val c = parts(current)
    for (i in 0 until maxOf(r.size, c.size)) {
        val a = r.getOrElse(i) { 0 }
        val b = c.getOrElse(i) { 0 }
        if (a != b) return a > b
    }
    return false
}

/** Parses GitHub's `releases/latest` JSON; null if there is no tag or no `.apk` asset. */
fun parseRelease(body: String): ReleaseInfo? {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
    val tag = root["tag_name"]?.jsonPrimitive?.content ?: return null
    val assets: JsonArray = root["assets"]?.jsonArray ?: return null
    val apk = assets.map { it.jsonObject }.firstOrNull {
        it["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
    } ?: return null
    val url = apk["browser_download_url"]?.jsonPrimitive?.content ?: return null
    return ReleaseInfo(tag.removePrefix("v"), apk["name"]!!.jsonPrimitive.content, url)
}

/**
 * Minimal in-app updater: asks GitHub for the latest release, downloads its APK into cacheDir and hands it to the
 * Android installer. No background service, no silent install.
 */
object Updater {
    const val LATEST_URL = "https://api.github.com/repos/Jondude1/ESP32-Project-Maker/releases/latest"

    /** The latest release if it is newer than [installedVersion]; null when up to date. Throws on network/parse errors. */
    suspend fun check(installedVersion: String): ReleaseInfo? = withContext(Dispatchers.IO) {
        val body = httpGet(LATEST_URL).toString(Charsets.UTF_8)
        parseRelease(body)?.takeIf { isNewer(it.version, installedVersion) }
    }

    private fun open(url: String): HttpURLConnection {
        var u = url
        // Follow redirects by hand: GitHub redirects release assets to a CDN on another host.
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "ESP32-Project-Maker-Updater")
            val code = c.responseCode
            if (code in 300..399) {
                u = URL(URL(u), c.getHeaderField("Location") ?: throw IllegalStateException("redirect without Location")).toString()
                c.disconnect()
            } else if (code == 200) return c
            else { c.disconnect(); throw IllegalStateException("HTTP $code from $u") }
        }
        throw IllegalStateException("too many redirects")
    }

    private fun httpGet(url: String): ByteArray {
        val c = open(url)
        try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    /** Downloads the release APK into `cacheDir/updates/` and returns the file. */
    suspend fun download(context: Context, release: ReleaseInfo, onProgress: (Float) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, release.apkName)
            val c = open(release.apkUrl)
            try {
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                    }
                }
            } finally { c.disconnect() }
            out
        }

    /**
     * Launches the system installer for [apk]. If the app may not install packages yet, opens the
     * "install unknown apps" settings page for this app instead and returns false (the user taps Update again after).
     */
    fun install(context: Context, apk: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
