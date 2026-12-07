package com.menachem.camdeck.util

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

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

    /**
     * UniFi Protect shows "rtsps://host:7441/TOKEN?enableSrtp". The plain RTSP version of the
     * same stream is "rtsp://host:7447/TOKEN", which every player handles.
     */
    fun unifiRtspsToRtsp(url: String): String? {
        val t = url.trim()
        if (!t.startsWith("rtsps://", ignoreCase = true)) return null
        return "rtsp://" + t.substring(8).replace(":7441/", ":7447/").substringBefore("?")
    }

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
}
