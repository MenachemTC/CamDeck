package com.menachem.camdeck.info

import android.content.Context
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.ZSource
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

/**
 * Daily zmanim from two free sources, no account or key needed:
 *
 *  - Chabad.org: the same web service the Chabad.org zmanim page itself calls. It is not an
 *    official, documented public API, so it can change without notice. Needs a US ZIP code or a
 *    Chabad.org city ID.
 *  - Hebcal: an official, documented free API (CC BY 4.0). Works from latitude/longitude, so it
 *    uses the weather location. Used automatically when Chabad.org fails or isn't set up.
 *
 * Both are mapped onto the same keys ("shkiah", "shma", ...) so the user's choice of which zmanim
 * to show keeps working whichever source answers. Two more keys, "nextCandles" and
 * "nextHavdalah", come from the week's Hebcal calendar (see HebcalMonth) and show all week.
 *
 * Host names are built from parts: the upload path replaces literal web addresses.
 *
 * Concurrency: one Mutex serialises refreshes (dashboard loop, Settings "Load now"), so two
 * downloads never race and older data never overwrites newer data.
 */
object DailyZmanim {

    data class Entry(val key: String, val en: String, val he: String, val time: LocalDateTime)

    data class Day(
        val date: LocalDate,
        val place: String,
        val entries: List<Entry>,
        val source: String,
        val fetchedAt: Long,
    )

    data class State(val day: Day? = null, val loading: Boolean = false, val error: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val mutex = Mutex()
    private const val CACHE = "daily_zmanim_cache"

    /** Canonical keys, in day order, with English and Hebrew names. */
    val NAMES: LinkedHashMap<String, Pair<String, String>> = linkedMapOf(
        "alos" to ("Alos Hashachar" to "עלות השחר"),
        "misheyakir" to ("Earliest Tallis" to "זמן ציצית ותפילין"),
        "netz" to ("Netz (sunrise)" to "הנץ החמה"),
        "shmaMGA" to ("Latest Shema (MGA)" to "סוף זמן ק\"ש מג\"א"),
        "shma" to ("Latest Shema" to "סוף זמן ק\"ש"),
        "tefilaMGA" to ("Latest Shacharis (MGA)" to "סוף זמן תפילה מג\"א"),
        "tefila" to ("Latest Shacharis" to "סוף זמן תפילה"),
        "chatzos" to ("Chatzos" to "חצות היום"),
        "minchaGedola" to ("Mincha Gedola" to "מנחה גדולה"),
        "minchaKetana" to ("Mincha Ketana" to "מנחה קטנה"),
        "plag" to ("Plag Hamincha" to "פלג המנחה"),
        "candles" to ("Candle lighting (today)" to "הדלקת נרות"),
        "shkiah" to ("Shkiah" to "שקיעה"),
        "tzeis" to ("Tzeis Hakochavim" to "צאת הכוכבים"),
        "shabbosEnds" to ("Shabbos ends (today)" to "מוצאי שבת"),
        "chatzosNight" to ("Chatzos (night)" to "חצות הלילה"),
        "nextCandles" to ("Candle lighting" to "הדלקת נרות"),
        "nextHavdalah" to ("Shabbos/Yom Tov ends" to "מוצאי שבת/יו\"ט"),
    )

    /** One line under each zman in Settings, so it's clear how similar ones differ. */
    val DESCRIPTIONS: Map<String, String> = mapOf(
        "alos" to "Dawn",
        "misheyakir" to "Earliest time for tallis and tefillin",
        "netz" to "Sunrise",
        "shmaMGA" to "Magen Avraham: the earlier, stricter time",
        "shma" to "Gra / Baal HaTanya: the standard time",
        "tefilaMGA" to "Magen Avraham: the earlier, stricter time",
        "tefila" to "Gra / Baal HaTanya: the standard time",
        "chatzos" to "Midday",
        "minchaGedola" to "Earliest Mincha",
        "minchaKetana" to "",
        "plag" to "",
        "candles" to "Only shows on Friday / Erev Yom Tov itself (Chabad.org)",
        "shkiah" to "Sunset",
        "tzeis" to "Nightfall",
        "shabbosEnds" to "Only shows on Shabbos / Yom Tov itself (Chabad.org)",
        "chatzosNight" to "Midnight",
        "nextCandles" to "The coming Friday / Erev Yom Tov, shown all week (Hebcal, uses the minutes set above)",
        "nextHavdalah" to "When the coming Shabbos / Yom Tov ends, shown all week (Hebcal)",
    )

    /** Keys that come from the week's Hebcal calendar instead of today's zmanim. */
    val WEEKLY_KEYS = setOf("nextCandles", "nextHavdalah")

    private val CHABAD_KEYS = mapOf(
        "AlosHashachar" to "alos", "EarliestTefillin" to "misheyakir", "NetzHachamah" to "netz",
        "LatestShema" to "shma", "LatestTefillah" to "tefila", "Chatzos" to "chatzos",
        "MinchahGedolah" to "minchaGedola", "MinchahKetanah" to "minchaKetana", "PlagHaminchah" to "plag",
        "CandleLighting" to "candles", "Shkiah" to "shkiah", "Tzeis" to "tzeis",
        "ShabbosEnds" to "shabbosEnds", "ChatzosNight" to "chatzosNight",
    )

    private val HEBCAL_KEYS = mapOf(
        "alotHaShachar" to "alos", "misheyakir" to "misheyakir", "sunrise" to "netz",
        "sofZmanShmaMGA" to "shmaMGA", "sofZmanShma" to "shma", "sofZmanTfillaMGA" to "tefilaMGA",
        "sofZmanTfilla" to "tefila", "chatzot" to "chatzos", "minchaGedola" to "minchaGedola",
        "minchaKetana" to "minchaKetana", "plagHaMincha" to "plag", "sunset" to "shkiah",
        "tzeit85deg" to "tzeis", "chatzotNight" to "chatzosNight",
    )

    fun label(key: String, hebrew: Boolean, entry: Entry? = null): String {
        val n = NAMES[key]
        return when {
            n != null -> if (hebrew) n.second else n.first
            entry != null -> if (hebrew) entry.he.ifBlank { entry.en } else entry.en
            else -> key
        }
    }

    fun loadCache(context: Context) {
        if (_state.value.day != null) return
        try {
            val raw = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE).getString("day", null) ?: return
            _state.value = _state.value.copy(day = dayFromJson(JSONObject(raw)))
        } catch (_: Exception) {
        }
    }

    /** True when Chabad.org has a location to ask for. */
    fun chabadReady(s: AppSettings) = s.zZip.isNotBlank() || s.zCityId.isNotBlank()

    /**
     * Downloads [date]. Tries the chosen source, falls back to the other one, and on total
     * failure keeps the previous day on screen (the views mark it as not updated).
     */
    suspend fun refresh(context: Context, s: AppSettings, date: LocalDate = LocalDate.now()): Boolean = mutex.withLock {
        _state.value = _state.value.copy(loading = true)
        val errors = mutableListOf<String>()
        var day: Day? = null
        val order = if (s.zSource == ZSource.CHABAD) listOf(ZSource.CHABAD, ZSource.HEBCAL) else listOf(ZSource.HEBCAL, ZSource.CHABAD)
        for (src in order) {
            try {
                day = when (src) {
                    ZSource.CHABAD -> if (chabadReady(s)) fetchChabad(s, date) else { errors += "Chabad.org: no ZIP set"; null }
                    ZSource.HEBCAL -> if (s.weatherLat != null && s.weatherLon != null) fetchHebcal(s, date) else { errors += "Hebcal: no location"; null }
                }
                if (day != null && day.entries.isNotEmpty()) break
                if (day != null) { errors += "${src.label}: no times returned"; day = null }
            } catch (e: Exception) {
                errors += "${src.label}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        val d = day
        if (d == null) {
            val msg = errors.joinToString("; ")
            EventLog.log("Zmanim", "Refresh failed: $msg")
            _state.value = _state.value.copy(loading = false, error = msg)
            return@withLock false
        }
        val note = if (errors.isNotEmpty()) "${d.source} (${errors.first()})" else d.source
        val final = d.copy(source = note)
        try {
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE).edit().putString("day", dayToJson(final).toString()).apply()
        } catch (_: Exception) {
        }
        _state.value = State(day = final, loading = false, error = "")
        true
    }

    // ---------------- Chabad.org ----------------

    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

    private suspend fun fetchChabad(s: AppSettings, date: LocalDate): Day {
        val useCity = s.zCityId.isNotBlank()
        val id = (if (useCity) s.zCityId else s.zZip).trim()
        val type = if (useCity) 1 else 2
        val tdate = "${date.monthValue}-${date.dayOfMonth}-${date.year}"
        val slash = "${date.monthValue}/${date.dayOfMonth}/${date.year}"
        val host = "https://" + listOf("www", "chabad", "org").joinToString(".")
        val url = "$host/webservices/zmanim/zmanim/Get_Zmanim?locationid=${enc(id)}&locationtype=$type" +
            "&tdate=$tdate&aid=143790&startdate=${enc(slash)}&enddate=${enc(slash)}"
        val text = NetUtil.httpGet(
            url,
            mapOf(
                "Accept" to "application/json",
                "Accept-Language" to "en-US,en;q=0.9",
                "User-Agent" to UA,
                "X-User-Agent" to "$UA co_ajax/2.0",
                "Referer" to "$host/calendar/zmanim_cdo/locationid/$id/locationtype/$type/tdate/$tdate",
            )
        )
        val o = JSONObject(text)
        val days = o.optJSONArray("Days") ?: throw IllegalStateException("unexpected reply")
        val d0 = days.optJSONObject(0) ?: throw IllegalStateException("no day in reply")
        val out = LinkedHashMap<String, Entry>()
        val groups = d0.optJSONArray("TimeGroups") ?: JSONArray()
        for (i in 0 until groups.length()) {
            val g = groups.optJSONObject(i) ?: continue
            val gType = g.optString("ZmanType")
            if (gType == "ShaahZmanit") continue
            val gTitle = g.optString("Title")
            val gHe = g.optString("HebrewTitle").let { if (it == "null") "" else it }
            val items = g.optJSONArray("Items") ?: continue
            for (j in 0 until items.length()) {
                val it = items.optJSONObject(j) ?: continue
                val type2 = it.optString("ZmanType").ifBlank { gType }
                val t = parseAspNet(it.optString("Date")) ?: continue
                val isDefault = it.optBoolean("Default", items.length() == 1)
                val canon = CHABAD_KEYS[type2]
                val itemTitle = it.optString("Title").let { x -> if (x == "null") "" else x }
                if (canon != null && isDefault && canon !in out) {
                    out[canon] = Entry(canon, NAMES[canon]?.first ?: gTitle, NAMES[canon]?.second ?: gHe, t)
                } else {
                    // Other opinions are offered too, under their own keys.
                    val key = "c:$type2:${it.optInt("Order", j)}"
                    if (key !in out) {
                        val en = if (itemTitle.isNotBlank() && itemTitle != gTitle) "$gTitle – $itemTitle" else gTitle
                        out[key] = Entry(key, en, gHe, t)
                    }
                }
            }
        }
        val place = o.optString("LocationName").let { if (it == "null") "" else it }
        return Day(date, place, out.values.sortedBy { it.time }, "Chabad.org", System.currentTimeMillis())
    }

    private val aspNet = Regex("""/Date\((-?\d+)([+-]\d{4})?\)/""")

    private fun parseAspNet(s: String): LocalDateTime? {
        val m = aspNet.find(s) ?: return null
        val ms = m.groupValues[1].toLongOrNull() ?: return null
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        return if (dt.year < 1900) null else dt
    }

    // ---------------- Hebcal ----------------

    private suspend fun fetchHebcal(s: AppSettings, date: LocalDate): Day {
        val lat = s.weatherLat ?: throw IllegalStateException("no location")
        val lon = s.weatherLon ?: throw IllegalStateException("no location")
        val host = "https://" + listOf("www", "hebcal", "com").joinToString(".")
        val url = "$host/zmanim?cfg=json" +
            "&latitude=" + String.format(Locale.US, "%.5f", lat) +
            "&longitude=" + String.format(Locale.US, "%.5f", lon) +
            "&tzid=" + enc(TimeZone.getDefault().id) +
            "&date=$date"
        val o = JSONObject(NetUtil.httpGet(url))
        val times = o.optJSONObject("times") ?: throw IllegalStateException("unexpected reply")
        val out = LinkedHashMap<String, Entry>()
        val keys = times.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val canon = HEBCAL_KEYS[k] ?: continue
            val t = try {
                OffsetDateTime.parse(times.optString(k)).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
            } catch (_: Exception) { null } ?: continue
            out[canon] = Entry(canon, NAMES[canon]?.first ?: k, NAMES[canon]?.second ?: "", t)
        }
        return Day(date, s.weatherPlace.substringBefore(','), out.values.sortedBy { it.time }, "Hebcal", System.currentTimeMillis())
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---------------- cache ----------------

    private fun dayToJson(d: Day): JSONObject = JSONObject()
        .put("date", d.date.toString()).put("place", d.place).put("source", d.source).put("at", d.fetchedAt)
        .put("entries", JSONArray().also { a ->
            d.entries.forEach { e -> a.put(JSONObject().put("k", e.key).put("en", e.en).put("he", e.he).put("t", e.time.toString())) }
        })

    private fun dayFromJson(o: JSONObject): Day {
        val a = o.getJSONArray("entries")
        val list = (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            Entry(e.getString("k"), e.optString("en"), e.optString("he"), LocalDateTime.parse(e.getString("t")))
        }
        return Day(LocalDate.parse(o.getString("date")), o.optString("place"), list, o.optString("source"), o.optLong("at"))
    }
}
