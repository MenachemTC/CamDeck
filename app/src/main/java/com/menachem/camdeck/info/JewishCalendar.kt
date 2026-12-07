package com.menachem.camdeck.info

import android.icu.util.HebrewCalendar
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import android.icu.util.Calendar as IcuCalendar

/** Hebrew date, computed offline with Android's built-in ICU HebrewCalendar. */
object HebrewDate {
    private val months = arrayOf(
        "Tishrei", "Cheshvan", "Kislev", "Teves", "Shevat", "Adar I", "Adar",
        "Nisan", "Iyar", "Sivan", "Tammuz", "Av", "Elul"
    )

    fun format(millis: Long, afterSunset: Boolean): String {
        val hc = HebrewCalendar()
        hc.timeInMillis = millis
        if (afterSunset) hc.add(IcuCalendar.DAY_OF_MONTH, 1)
        val year = hc.get(IcuCalendar.YEAR)
        val month = hc.get(IcuCalendar.MONTH)
        val day = hc.get(IcuCalendar.DAY_OF_MONTH)
        val leap = ((7 * year + 1) % 19) < 7
        val name = if (month == 6 && leap) "Adar II" else months.getOrElse(month) { "" }
        return "$day $name $year"
    }
}

data class ZmanItem(val label: String, val value: String, val highlight: Boolean = false)

/**
 * Shabbos and Yom Tov times from Hebcal (free, nonprofit, no ads, CC BY 4.0).
 * Uses the same location as the weather panel.
 */
object ZmanimRepository {
    private val _items = MutableStateFlow<List<ZmanItem>>(emptyList())
    val items: StateFlow<List<ZmanItem>> = _items

    suspend fun refresh(s: AppSettings) {
        val lat = s.weatherLat ?: return
        val lon = s.weatherLon ?: return
        val tz = TimeZone.getDefault().id
        val url = "https://<scrubbed-url-domain>/shabbat?cfg=json" +
            "&latitude=${String.format(Locale.US, "%.4f", lat)}" +
            "&longitude=${String.format(Locale.US, "%.4f", lon)}" +
            "&tzid=$tz&b=${s.candleMinutes}&M=on"
        try {
            val body = NetUtil.httpGet(url)
            val arr = JSONObject(body).optJSONArray("items") ?: return
            val timeFmt = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US)
            val dayFmt = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
            val out = mutableListOf<ZmanItem>()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val category = it.optString("category")
                val date = it.optString("date")
                val title = it.optString("title")
                val pretty = try {
                    if (date.contains("T")) OffsetDateTime.parse(date).format(timeFmt)
                    else LocalDate.parse(date).format(dayFmt)
                } catch (_: Exception) { date }
                when (category) {
                    "candles" -> out += ZmanItem("Candle lighting", pretty, highlight = true)
                    "havdalah" -> out += ZmanItem("Havdalah", pretty, highlight = true)
                    "parashat" -> out += ZmanItem(title, "")
                    "holiday" -> out += ZmanItem(title, pretty)
                }
            }
            _items.value = out
        } catch (e: Exception) {
            EventLog.log("Zmanim", "Refresh failed: ${e.message}")
        }
    }
}
