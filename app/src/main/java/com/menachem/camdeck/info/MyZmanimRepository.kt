package com.menachem.camdeck.info

import android.content.Context
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * MyZmanim developer API (HTTP/JSON flavour).
 *
 *  - Endpoints: POST <base>/searchPostal, <base>/searchGps, <base>/getDay
 *  - Body: application/x-www-form-urlencoded with User, Key, Coding=JS, and the call's parameters.
 *    Credentials are only accepted in the body, never in the URL.
 *  - Failures come back as HTTP 200 with a non-empty ErrMsg; then every other field must be ignored.
 *  - getDay needs a LocationID (from searchPostal / searchGps, or from the MyZmanim app for a
 *    street address or shul).
 *
 * The response is flattened into dotted paths ("Zman.ShemaGra", "Place.Name", ...) so the user can
 * pick any value it contains, including ones added by MyZmanim later, without an app update.
 *
 * Concurrency: one [Mutex] serialises refreshes so the dashboard loop, the date-change check and a
 * "Load now" press in Settings can't run two downloads at once or overwrite newer data with older.
 */
object MyZmanimRepository {

    // Host assembled from parts on purpose (see scripts/restore-urls.py: the upload path mangles
    // literal web addresses in source files).
    private val BASE = "https://" + listOf("api", "myzmanim", "com").joinToString(".") + "/engine1.json.aspx"

    data class Value(val raw: String, val time: LocalDateTime?)

    data class Day(
        val date: LocalDate,
        val placeName: String,
        val values: Map<String, Value>,   // dotted path -> value, in response order
        val fetchedAtMs: Long,
    )

    data class State(
        val day: Day? = null,
        val loading: Boolean = false,
        val error: String = "",
        val lastAttemptMs: Long = 0L,
    )

    data class Location(val id: String, val name: String)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val mutex = Mutex()
    private const val CACHE = "myzmanim_cache"

    /** Loads the cached day from disk so the card has something to show before the network is up. */
    fun loadCache(context: Context) {
        if (_state.value.day != null) return
        try {
            val p = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            val json = p.getString("json", null) ?: return
            val date = LocalDate.parse(p.getString("date", null) ?: return)
            val at = p.getLong("at", 0L)
            val day = parseDay(JSONObject(json), date, at)
            _state.value = _state.value.copy(day = day)
        } catch (_: Exception) {
        }
    }

    /**
     * Downloads [date] (default today). Keeps the previous data on failure so the card never goes
     * blank; the card shows the error and the date the data is for.
     */
    suspend fun refresh(context: Context, s: AppSettings, date: LocalDate = LocalDate.now()): Boolean {
        if (!s.mzConfigured) return false
        return mutex.withLock {
            _state.value = _state.value.copy(loading = true, lastAttemptMs = System.currentTimeMillis())
            try {
                val text = NetUtil.httpPostForm(
                    "$BASE/getDay",
                    mapOf(
                        "User" to s.mzUser.trim(),
                        "Key" to s.mzKey.trim(),
                        "Coding" to "JS",
                        "Language" to "en",
                        "LocationID" to s.mzLocationId.trim(),
                        "InputDate" to date.toString(),
                    )
                )
                val o = JSONObject(text)
                val err = o.optString("ErrMsg", "").let { if (it == "null") "" else it }
                if (err.isNotBlank()) throw IllegalStateException(explain(err))
                val now = System.currentTimeMillis()
                val day = parseDay(o, date, now)
                if (day.values.isEmpty()) throw IllegalStateException("MyZmanim returned no data")
                context.getSharedPreferences(CACHE, Context.MODE_PRIVATE).edit()
                    .putString("json", text).putString("date", date.toString()).putLong("at", now).apply()
                _state.value = State(day = day, loading = false, error = "", lastAttemptMs = now)
                true
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                EventLog.log("MyZmanim", "Refresh failed: $msg")
                _state.value = _state.value.copy(loading = false, error = msg)
                false
            }
        }
    }

    suspend fun searchPostal(user: String, key: String, query: String): Location =
        search("searchPostal", mapOf("User" to user.trim(), "Key" to key.trim(), "Coding" to "JS", "Query" to query.trim()))

    suspend fun searchGps(user: String, key: String, lat: Double, lon: Double): Location =
        search(
            "searchGps",
            mapOf(
                "User" to user.trim(), "Key" to key.trim(), "Coding" to "JS",
                "Latitude" to String.format(Locale.US, "%.5f", lat),
                "Longitude" to String.format(Locale.US, "%.5f", lon),
            )
        )

    private suspend fun search(call: String, body: Map<String, String>): Location {
        val o = JSONObject(NetUtil.httpPostForm("$BASE/$call", body))
        val err = o.optString("ErrMsg", "").let { if (it == "null") "" else it }
        if (err.isNotBlank()) throw IllegalStateException(explain(err))
        val id = o.optString("LocationID", "").let { if (it == "null") "" else it }
        if (id.isBlank()) throw IllegalStateException("No location found")
        val name = listOf("LocationName", "Name", "Place").map { o.optString(it, "") }
            .firstOrNull { it.isNotBlank() && it != "null" } ?: ""
        return Location(id, name)
    }

    private fun explain(err: String): String = when (err) {
        "DoNotUseDemoCredentials" -> "Demo credentials can't be used. Enter your own User and Key."
        "NotAuthorizedSeeApiDashboardForDetails" -> "User or Key rejected (or the account is blocked). Check the MyZmanim API dashboard."
        "InvalidLocation" -> "The Location ID isn't valid."
        "LocationNotFound" -> "Location not found."
        "DateOutOfRange" -> "MyZmanim doesn't have data for that date."
        else -> err
    }

    // ---------------- parsing ----------------

    private fun parseDay(o: JSONObject, date: LocalDate, at: Long): Day {
        val out = LinkedHashMap<String, Value>()
        flatten("", o, out)
        out.remove("ErrMsg")
        val place = out["Place.Name"]?.raw ?: out["Place.NameShort"]?.raw ?: ""
        return Day(date, place, out, at)
    }

    private fun flatten(prefix: String, v: Any?, out: MutableMap<String, Value>) {
        when (v) {
            is JSONObject -> {
                val keys = v.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    flatten(if (prefix.isEmpty()) k else "$prefix.$k", v.opt(k), out)
                }
            }
            is JSONArray -> for (i in 0 until v.length()) flatten("$prefix[$i]", v.opt(i), out)
            null, JSONObject.NULL -> {}
            else -> {
                val raw = v.toString()
                if (raw.isBlank() || raw == "null") return
                out[prefix] = Value(raw, parseTime(raw))
            }
        }
    }

    private val isoLike = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?.*""")
    private val msDate = Regex("""^/Date\((-?\d+)([+-]\d{4})?\)/$""")

    /**
     * MyZmanim times look like "2026-12-07T16:28:25" (sometimes with a fraction or offset).
     * The year 0001 placeholder means "doesn't apply today" (e.g. candle lighting on a weekday).
     */
    fun parseTime(raw: String): LocalDateTime? {
        val t = raw.trim()
        try {
            if (isoLike.matches(t)) {
                val core = t.substring(0, if (t.length >= 19 && t[16] == ':') 19 else 16)
                val dt = LocalDateTime.parse(if (core.length == 16) "$core:00" else core)
                return if (dt.year < 1900) null else dt
            }
            msDate.matchEntire(t)?.let { m ->
                val ms = m.groupValues[1].toLong()
                val dt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), java.time.ZoneId.systemDefault())
                return if (dt.year < 1900) null else dt
            }
        } catch (_: Exception) {
        }
        return null
    }

    /** True for values that are dates/times but carry the "not applicable" placeholder year. */
    fun isPlaceholder(raw: String): Boolean = raw.startsWith("0001-") || raw.startsWith("/Date(-62135")

    fun format(v: Value, use24h: Boolean, seconds: Boolean): String {
        val t = v.time ?: return if (isPlaceholder(v.raw)) "" else v.raw
        val pattern = when {
            use24h && seconds -> "HH:mm:ss"
            use24h -> "HH:mm"
            seconds -> "h:mm:ss a"
            else -> "h:mm a"
        }
        // Exactly midnight means a plain date (e.g. the civil date field), not a zman.
        if (t.toLocalTime() == LocalTime.MIDNIGHT) {
            return t.toLocalDate().format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
        }
        return t.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    /** Readable default label for a path such as "Zman.ShemaMA72" -> "Shema MA72". */
    fun defaultLabel(path: String): String {
        val last = path.substringAfterLast('.')
        return last.replace(Regex("([a-z])([A-Z0-9])"), "$1 $2").replace(Regex("([A-Z])([A-Z][a-z])"), "$1 $2")
    }
}
