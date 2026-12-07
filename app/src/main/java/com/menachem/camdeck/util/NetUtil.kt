package com.menachem.camdeck.util

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder

object NetUtil {
    data class Endpoint(val host: String, val port: Int)

    fun endpoint(url: String): Endpoint? {
        val u = try { Uri.parse(url.trim()) } catch (_: Exception) { return null }
        val host = u.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (u.port > 0) u.port else when (u.scheme?.lowercase()) {
            "rtsps" -> 322
            "http" -> 80
            "https" -> 443
            else -> 554
        }
        return Endpoint(host, port)
    }

    /** TCP connect test of the stream port. Returns null when reachable, or an error string. */
    suspend fun tcpProbe(ep: Endpoint, timeoutMs: Int = 3000): String? = withContext(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(ep.host, ep.port), timeoutMs) }
            null
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Hide credentials and most of the stream token so logs can be shared safely. */
    fun redact(url: String): String {
        return try {
            val u = Uri.parse(url)
            val host = u.host ?: return url
            val port = if (u.port > 0) ":${u.port}" else ""
            val segs = u.pathSegments.joinToString("/") { s -> if (s.length > 6) s.take(4) + "…" else s }
            "${u.scheme}://${if (u.userInfo != null) "***@" else ""}$host$port/$segs"
        } catch (_: Exception) {
            url
        }
    }

    fun isRtsps(url: String): Boolean = url.trim().startsWith("rtsps://", ignoreCase = true)

    /**
     * Turns an encrypted RTSPS link into the plain RTSP link for the same stream.
     *  - UniFi Protect shows rtsps://HOST:7441/TOKEN?enableSrtp; the plain stream is rtsp://HOST:7447/TOKEN.
     *  - Port 7441 becomes 7447. Any other explicit port is kept. With no port, the rtsp default (554) applies.
     *  - The enableSrtp parameter is removed; other query parameters are kept.
     * Returns null when the link is not rtsps://.
     */
    fun rtspsToRtsp(url: String): String? {
        val t = url.trim()
        if (!isRtsps(t)) return null
        var rest = t.substring("rtsps://".length)
        var query = ""
        val q = rest.indexOf('?')
        if (q >= 0) {
            query = rest.substring(q + 1)
            rest = rest.substring(0, q)
        }
        rest = rest.replaceFirst(Regex(":7441(?=/|$)"), ":7447")
        val kept = query.split('&').filter { p ->
            p.isNotBlank() && !p.substringBefore('=').equals("enableSrtp", ignoreCase = true)
        }
        return "rtsp://" + rest + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }

    /** The URL a camera will actually play, after optional rtsps -> rtsp conversion. */
    fun effectiveUrl(url: String, autoConvert: Boolean): String =
        if (autoConvert) rtspsToRtsp(url) ?: url.trim() else url.trim()

    suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "CamDeck/1.0 (personal home display)")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * POST an application/x-www-form-urlencoded body and return the response text.
     * Used for MyZmanim, which only accepts its credentials in the request body.
     */
    suspend fun httpPostForm(url: String, fields: Map<String, String>): String = withContext(Dispatchers.IO) {
        val body = fields.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }.toByteArray(Charsets.UTF_8)
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "CamDeck/1.0 (personal home display)")
        c.setFixedLengthStreamingMode(body.size)
        try {
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
