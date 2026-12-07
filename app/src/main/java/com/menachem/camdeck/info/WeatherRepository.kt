package com.menachem.camdeck.info

import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

data class DayForecast(
    val date: LocalDate,
    val code: Int,
    val max: Double,
    val min: Double,
    val precipPct: Int,
    val precipAmount: Double = 0.0,     // mm, or inches when fahrenheit
    val uvMax: Double = 0.0,
    val windMax: Double = 0.0,
    val sunrise: LocalDateTime? = null,
    val sunset: LocalDateTime? = null,
)

data class HourForecast(
    val time: LocalDateTime,
    val code: Int,
    val temp: Double,
    val precipPct: Int,
    val isDay: Boolean,
    val precipAmount: Double = 0.0,
)

data class Weather(
    val temp: Double,
    val feelsLike: Double,
    val code: Int,
    val isDay: Boolean,
    val wind: Double,
    val humidity: Int,
    val hours: List<HourForecast>,
    val days: List<DayForecast>,
    val sunrise: LocalDateTime?,
    val sunset: LocalDateTime?,
    val fahrenheit: Boolean,
    val fetchedAt: Long,
)

data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

/**
 * Weather from Open-Meteo: free, no API key, no ads, no tracking.
 * Data by Open-Meteo.com (CC BY 4.0).
 * Host names are assembled from parts so upload tools can't rewrite them.
 */
object WeatherRepository {
    private val FORECAST_HOST = listOf("api", "open-meteo", "com").joinToString(".")
    private val GEO_HOST = listOf("geocoding-api", "open-meteo", "com").joinToString(".")

    private val _state = MutableStateFlow<Weather?>(null)
    val state: StateFlow<Weather?> = _state
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private var cacheLoaded = false

    private fun loadCache() {
        if (cacheLoaded) return
        cacheLoaded = true
        val raw = Prefs.getCache("weather") ?: return
        try {
            val o = JSONObject(raw)
            _state.value = parse(JSONObject(o.getString("body")), o.getBoolean("f"), o.getLong("t"))
        } catch (_: Exception) {
        }
    }

    suspend fun refresh(s: AppSettings) {
        loadCache()
        val lat = s.weatherLat ?: return
        val lon = s.weatherLon ?: return
        val unit = if (s.fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch" else "&wind_speed_unit=kmh"
        val url = "https://" + FORECAST_HOST + "/v1/forecast" +
            "?latitude=${fmt(lat)}&longitude=${fmt(lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
            "&hourly=temperature_2m,weather_code,precipitation_probability,precipitation,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum," +
            "uv_index_max,wind_speed_10m_max,sunrise,sunset" +
            "&timezone=auto&forecast_days=10$unit"
        try {
            val body = NetUtil.httpGet(url)
            val now = System.currentTimeMillis()
            _state.value = parse(JSONObject(body), s.fahrenheit, now)
            _error.value = null
            Prefs.putCache("weather", JSONObject().put("body", body).put("f", s.fahrenheit).put("t", now).toString())
        } catch (e: Exception) {
            _error.value = e.message ?: "Weather unavailable"
            EventLog.log("Weather", "Refresh failed: ${e.message}")
        }
    }

    suspend fun search(query: String): List<Place> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val body = NetUtil.httpGet("https://" + GEO_HOST + "/v1/search?name=$q&count=8&language=en&format=json")
        val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<Place>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val detail = listOf(r.optString("admin1"), r.optString("country"))
                .filter { it.isNotBlank() }.joinToString(", ")
            out += Place(r.optString("name"), detail, r.optDouble("latitude"), r.optDouble("longitude"))
        }
        return out
    }

    /**
     * Chance of rain from now through the next [hours] hours. The daily "max probability" counts
     * hours that already passed (and is often high for a trace that never reaches the ground),
     * which is why the card used to show 100% on a dry day.
     */
    fun rainChanceAhead(w: Weather, hours: Int = 12): Int {
        val from = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        return w.hours.filter { !it.time.isBefore(from) }.take(hours).maxOfOrNull { it.precipPct } ?: 0
    }

    /** Expected rain or snow amount over the next [hours] hours. */
    fun rainAmountAhead(w: Weather, hours: Int = 12): Double {
        val from = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        return w.hours.filter { !it.time.isBefore(from) }.take(hours).sumOf { it.precipAmount }
    }

    /** True when rain is worth mentioning: a real chance and a measurable amount. */
    fun rainWorthShowing(pct: Int, amount: Double, fahrenheit: Boolean): Boolean =
        pct >= 30 && amount >= (if (fahrenheit) 0.01 else 0.2)

    fun amountText(v: Double, fahrenheit: Boolean): String =
        if (fahrenheit) String.format(Locale.US, "%.2f in", v) else String.format(Locale.US, "%.1f mm", v)

    private fun fmt(v: Double) = String.format(Locale.US, "%.4f", v)

    private fun parseTime(s: String?): LocalDateTime? =
        try { if (s.isNullOrBlank() || s == "null") null else LocalDateTime.parse(s) } catch (_: Exception) { null }

    private fun dbl(a: JSONArray?, i: Int): Double {
        if (a == null || a.isNull(i)) return 0.0
        val v = a.optDouble(i, 0.0)
        return if (v.isNaN()) 0.0 else v
    }

    private fun int(a: JSONArray?, i: Int): Int = if (a == null || a.isNull(i)) 0 else a.optInt(i, 0)

    private fun parse(o: JSONObject, fahrenheit: Boolean, fetchedAt: Long): Weather {
        val c = o.getJSONObject("current")
        val d = o.getJSONObject("daily")
        val times = d.getJSONArray("time")
        val codes = d.getJSONArray("weather_code")
        val maxes = d.getJSONArray("temperature_2m_max")
        val mins = d.getJSONArray("temperature_2m_min")
        val precip = d.optJSONArray("precipitation_probability_max")
        val precipSum = d.optJSONArray("precipitation_sum")
        val uv = d.optJSONArray("uv_index_max")
        val windMax = d.optJSONArray("wind_speed_10m_max")
        val sunrises = d.optJSONArray("sunrise")
        val sunsets = d.optJSONArray("sunset")
        val days = mutableListOf<DayForecast>()
        for (i in 0 until times.length()) {
            days += DayForecast(
                date = LocalDate.parse(times.getString(i)),
                code = codes.optInt(i),
                max = maxes.optDouble(i),
                min = mins.optDouble(i),
                precipPct = int(precip, i),
                precipAmount = dbl(precipSum, i),
                uvMax = dbl(uv, i),
                windMax = dbl(windMax, i),
                sunrise = parseTime(sunrises?.optString(i)),
                sunset = parseTime(sunsets?.optString(i)),
            )
        }

        val hours = mutableListOf<HourForecast>()
        val h = o.optJSONObject("hourly")
        if (h != null) {
            val hTimes = h.optJSONArray("time")
            val hTemps = h.optJSONArray("temperature_2m")
            val hCodes = h.optJSONArray("weather_code")
            val hPrecip = h.optJSONArray("precipitation_probability")
            val hAmount = h.optJSONArray("precipitation")
            val hDay = h.optJSONArray("is_day")
            val nowHour = parseTime(c.optString("time"))?.withMinute(0)?.withSecond(0)
            if (hTimes != null && hTemps != null && hCodes != null) {
                for (i in 0 until hTimes.length()) {
                    val t = parseTime(hTimes.optString(i)) ?: continue
                    if (nowHour != null && t.isBefore(nowHour)) continue
                    hours += HourForecast(
                        time = t,
                        code = hCodes.optInt(i),
                        temp = hTemps.optDouble(i),
                        precipPct = int(hPrecip, i),
                        isDay = (hDay?.optInt(i, 1) ?: 1) == 1,
                        precipAmount = dbl(hAmount, i),
                    )
                    if (hours.size >= 72) break
                }
            }
        }

        return Weather(
            temp = c.optDouble("temperature_2m"),
            feelsLike = c.optDouble("apparent_temperature"),
            code = c.optInt("weather_code"),
            isDay = c.optInt("is_day", 1) == 1,
            wind = c.optDouble("wind_speed_10m"),
            humidity = c.optInt("relative_humidity_2m"),
            hours = hours,
            days = days,
            sunrise = parseTime(sunrises?.optString(0)),
            sunset = parseTime(sunsets?.optString(0)),
            fahrenheit = fahrenheit,
            fetchedAt = fetchedAt,
        )
    }

    /** WMO weather code -> emoji + short description. */
    fun describe(code: Int, isDay: Boolean = true): Pair<String, String> = when (code) {
        0 -> (if (isDay) "\u2600\uFE0F" else "\uD83C\uDF19") to "Clear"
        1 -> (if (isDay) "\uD83C\uDF24\uFE0F" else "\uD83C\uDF19") to "Mostly clear"
        2 -> (if (isDay) "\u26C5" else "\u2601\uFE0F") to "Partly cloudy"
        3 -> "\u2601\uFE0F" to "Cloudy"
        45, 48 -> "\uD83C\uDF2B\uFE0F" to "Fog"
        51, 53, 55 -> "\uD83C\uDF26\uFE0F" to "Drizzle"
        56, 57 -> "\uD83C\uDF27\uFE0F" to "Freezing drizzle"
        61 -> "\uD83C\uDF27\uFE0F" to "Light rain"
        63 -> "\uD83C\uDF27\uFE0F" to "Rain"
        65 -> "\uD83C\uDF27\uFE0F" to "Heavy rain"
        66, 67 -> "\uD83C\uDF27\uFE0F" to "Freezing rain"
        71 -> "\uD83C\uDF28\uFE0F" to "Light snow"
        73 -> "\uD83C\uDF28\uFE0F" to "Snow"
        75 -> "\u2744\uFE0F" to "Heavy snow"
        77 -> "\uD83C\uDF28\uFE0F" to "Snow grains"
        80, 81 -> "\uD83C\uDF26\uFE0F" to "Showers"
        82 -> "\u26C8\uFE0F" to "Heavy showers"
        85, 86 -> "\uD83C\uDF28\uFE0F" to "Snow showers"
        95 -> "\u26C8\uFE0F" to "Thunderstorm"
        96, 99 -> "\u26C8\uFE0F" to "Thunderstorm, hail"
        else -> "\uD83C\uDF21\uFE0F" to "\u2014"
    }
}
