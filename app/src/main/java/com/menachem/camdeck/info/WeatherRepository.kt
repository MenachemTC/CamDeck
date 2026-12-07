package com.menachem.camdeck.info

import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

data class DayForecast(val date: LocalDate, val code: Int, val max: Double, val min: Double, val precipPct: Int)

data class Weather(
    val temp: Double,
    val feelsLike: Double,
    val code: Int,
    val isDay: Boolean,
    val wind: Double,
    val humidity: Int,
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
 */
object WeatherRepository {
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
        val unit = if (s.fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else "&wind_speed_unit=kmh"
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${fmt(lat)}&longitude=${fmt(lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
            "&timezone=auto&forecast_days=4$unit"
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
        val body = NetUtil.httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=8&language=en&format=json")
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

    private fun fmt(v: Double) = String.format(Locale.US, "%.4f", v)

    private fun parse(o: JSONObject, fahrenheit: Boolean, fetchedAt: Long): Weather {
        val c = o.getJSONObject("current")
        val d = o.getJSONObject("daily")
        val times = d.getJSONArray("time")
        val codes = d.getJSONArray("weather_code")
        val maxes = d.getJSONArray("temperature_2m_max")
        val mins = d.getJSONArray("temperature_2m_min")
        val precip = d.optJSONArray("precipitation_probability_max")
        val sunrises = d.optJSONArray("sunrise")
        val sunsets = d.optJSONArray("sunset")
        val days = mutableListOf<DayForecast>()
        for (i in 0 until times.length()) {
            days += DayForecast(
                date = LocalDate.parse(times.getString(i)),
                code = codes.optInt(i),
                max = maxes.optDouble(i),
                min = mins.optDouble(i),
                precipPct = precip?.optInt(i, 0) ?: 0,
            )
        }
        fun parseTime(s: String?): LocalDateTime? =
            try { if (s.isNullOrBlank()) null else LocalDateTime.parse(s) } catch (_: Exception) { null }
        return Weather(
            temp = c.optDouble("temperature_2m"),
            feelsLike = c.optDouble("apparent_temperature"),
            code = c.optInt("weather_code"),
            isDay = c.optInt("is_day", 1) == 1,
            wind = c.optDouble("wind_speed_10m"),
            humidity = c.optInt("relative_humidity_2m"),
            days = days,
            sunrise = parseTime(sunrises?.optString(0)),
            sunset = parseTime(sunsets?.optString(0)),
            fahrenheit = fahrenheit,
            fetchedAt = fetchedAt,
        )
    }

    /** WMO weather code -> emoji + short description. */
    fun describe(code: Int, isDay: Boolean = true): Pair<String, String> = when (code) {
        0 -> (if (isDay) "☀️" else "🌙") to "Clear"
        1 -> (if (isDay) "🌤️" else "🌙") to "Mostly clear"
        2 -> "⛅" to "Partly cloudy"
        3 -> "☁️" to "Overcast"
        45, 48 -> "🌫️" to "Fog"
        51, 53, 55 -> "🌦️" to "Drizzle"
        56, 57 -> "🌧️" to "Freezing drizzle"
        61 -> "🌧️" to "Light rain"
        63 -> "🌧️" to "Rain"
        65 -> "🌧️" to "Heavy rain"
        66, 67 -> "🌧️" to "Freezing rain"
        71 -> "🌨️" to "Light snow"
        73 -> "🌨️" to "Snow"
        75 -> "❄️" to "Heavy snow"
        77 -> "🌨️" to "Snow grains"
        80, 81 -> "🌦️" to "Showers"
        82 -> "⛈️" to "Heavy showers"
        85, 86 -> "🌨️" to "Snow showers"
        95 -> "⛈️" to "Thunderstorm"
        96, 99 -> "⛈️" to "Thunderstorm, hail"
        else -> "🌡️" to "—"
    }
}
