@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.Placement
import com.menachem.camdeck.data.WidgetSlot
import com.menachem.camdeck.info.CalEvent
import com.menachem.camdeck.info.CalendarRepository
import com.menachem.camdeck.info.HebcalMonth
import com.menachem.camdeck.info.HebrewDate
import com.menachem.camdeck.info.HolidayItem
import com.menachem.camdeck.info.Weather
import com.menachem.camdeck.info.WeatherRepository
import com.menachem.camdeck.info.ZmanimRepository
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

// ------------------------------------------------------------------ layout plumbing

sealed class PanelItem {
    data object Weather : PanelItem()
    data object Month : PanelItem()
    data object Agenda : PanelItem()
    data object Zmanim : PanelItem()      // Shabbos & Yom Tov (Hebcal)
    data object Daily : PanelItem()       // daily zmanim card
    data class Widget(val slot: WidgetSlot) : PanelItem()
}

/** Key used for the per-card size settings. */
val PanelItem.sizeKey: String
    get() = when (this) {
        PanelItem.Weather -> "weather"
        PanelItem.Month -> "month"
        PanelItem.Agenda -> "agenda"
        PanelItem.Zmanim -> "shabbos"
        PanelItem.Daily -> "zmanim"
        is PanelItem.Widget -> "w${slot.id}"
    }

/** Cards that have size settings, with their names for the Settings screen. */
val SIZED_CARDS = listOf(
    "weather" to "Weather",
    "month" to "Month calendar",
    "agenda" to "Upcoming events",
    "shabbos" to "Shabbos & Yom Tov",
    "zmanim" to "Zmanim card",
)

fun defaultWidth(key: String): Int = when (key) {
    "weather" -> 16
    "month" -> 12
    else -> 10
}

fun panelItems(s: AppSettings, where: Placement): List<PanelItem> {
    val out = mutableListOf<PanelItem>()
    if (s.weatherPlacement == where) out += PanelItem.Weather
    if (s.monthPlacement == where) out += PanelItem.Month
    if (s.agendaPlacement == where) out += PanelItem.Agenda
    if (s.zmanimPlacement == where) out += PanelItem.Zmanim
    if (s.zPlacement == where) out += PanelItem.Daily
    s.widgets.filter { it.placement == where }.forEach { out += PanelItem.Widget(it) }
    return out
}

/**
 * Vertical, scrollable column of cards beside the camera. A card with a height set in
 * Settings → Display → Card sizes gets exactly that height and lays itself out to fit it.
 */
@Composable
fun SidePanel(activity: MainActivity, settings: AppSettings, items: List<PanelItem>, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { item ->
            val h = if (item is PanelItem.Widget) 0 else settings.cardHeights[item.sizeKey] ?: 0
            val mod = if (h > 0) Modifier.fillMaxWidth().height(h.dp) else Modifier.fillMaxWidth()
            PanelItemView(activity, settings, item, compact = h > 0, modifier = mod)
        }
    }
}

/** Horizontal row of compact cards above or below the camera. Widths are relative. */
@Composable
fun Strip(activity: MainActivity, settings: AppSettings, items: List<PanelItem>, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { item ->
            val w = (settings.cardWidths[item.sizeKey] ?: defaultWidth(item.sizeKey)).coerceIn(3, 50)
            PanelItemView(activity, settings, item, compact = true, modifier = Modifier.weight(w / 10f).fillMaxHeight())
        }
    }
}

@Composable
fun PanelItemView(activity: MainActivity, settings: AppSettings, item: PanelItem, compact: Boolean, modifier: Modifier) {
    when (item) {
        PanelItem.Weather -> WeatherCard(settings, modifier)
        PanelItem.Month -> MonthCalendarCard(settings, compact, modifier)
        PanelItem.Agenda -> AgendaCard(compact, modifier)
        PanelItem.Zmanim -> ShabbosCard(compact, modifier)
        PanelItem.Daily -> ZmanimCard(settings, modifier)
        is PanelItem.Widget -> WidgetCard(activity, settings, item.slot, compact, modifier)
    }
}

@Composable
fun PanelCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Card)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(20.dp))
            .padding(padding),
        content = content
    )
}

@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000 - (value % 1000))
        }
    }
    return now
}

private fun timePattern(s: AppSettings) = when {
    s.use24h && s.showSeconds -> "HH:mm:ss"
    s.use24h -> "HH:mm"
    s.showSeconds -> "h:mm:ss"
    else -> "h:mm"
}

/** True after today's sunset at the weather location (the Hebrew date has already advanced). */
private fun isAfterSunset(): Boolean {
    val sunset = WeatherRepository.state.value?.sunset ?: return false
    if (sunset.toLocalDate() != LocalDate.now()) return false
    return LocalDateTime.now().isAfter(sunset)
}

// ------------------------------------------------------------------ clock

/** Small one-line clock shown above or below the camera. */
@Composable
fun ClockBar(s: AppSettings, updateReady: Boolean, setupIncomplete: Boolean, onOpenSettings: () -> Unit) {
    val now = rememberNow()
    val date = Date(now)
    val weather by WeatherRepository.state.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            SimpleDateFormat(timePattern(s), Locale.getDefault()).format(date),
            color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.Light
        )
        if (!s.use24h) {
            Text(
                SimpleDateFormat("a", Locale.getDefault()).format(date),
                color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp)
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(date),
            color = Palette.TextDim, fontSize = 16.sp, maxLines = 1
        )
        if (s.showHebrewDate) {
            Text(
                "  \u00B7  " + HebrewDate.format(now, isAfterSunset()),
                color = Palette.Accent, fontSize = 16.sp, maxLines = 1
            )
        }
        Spacer(Modifier.width(16.dp))
        ZmanimClockItems(s, Modifier.weight(1f, fill = false))
        Spacer(Modifier.weight(1f))
        val w = weather
        if (s.weatherPlacement == Placement.OFF && w != null) {
            Text(
                "${WeatherRepository.describe(w.code, w.isDay).first} ${w.temp.roundToInt()}\u00B0",
                color = Palette.Text, fontSize = 18.sp
            )
        }
        if (updateReady) {
            Text(
                "Update ready",
                color = Color(0xFF00131F), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Palette.Good)
                    .clickable { onOpenSettings() }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        GearButton(setupIncomplete, onOpenSettings)
    }
}

/** Clock pill floating over the video in camera-only layout. */
@Composable
fun MiniClockOverlay(s: AppSettings, modifier: Modifier) {
    val now = rememberNow()
    val weather by WeatherRepository.state.collectAsState()
    Row(
        modifier
            .background(Color(0x99000000), RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            SimpleDateFormat(if (s.use24h) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(now)),
            color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium
        )
        val w = weather
        if (s.weatherPlacement != Placement.OFF && w != null) {
            Text("${WeatherRepository.describe(w.code, w.isDay).first} ${w.temp.roundToInt()}\u00B0", color = Color.White, fontSize = 20.sp)
        }
    }
}

// ------------------------------------------------------------------ weather (compact, dense)

private fun weatherGradient(code: Int, isDay: Boolean): Brush {
    val colors = when {
        !isDay -> listOf(Color(0xFF16243F), Color(0xFF2C4170))
        code in 95..99 -> listOf(Color(0xFF353A52), Color(0xFF575C78))
        code in setOf(71, 73, 75, 77, 85, 86) -> listOf(Color(0xFF6F88A6), Color(0xFFA6BAD0))
        code in 51..67 || code in 80..82 -> listOf(Color(0xFF41566F), Color(0xFF687F98))
        code == 3 || code == 45 || code == 48 -> listOf(Color(0xFF56677A), Color(0xFF8595A8))
        else -> listOf(Color(0xFF2F78D0), Color(0xFF6FAEEA))
    }
    return Brush.verticalGradient(colors)
}

private val OnSky = Color.White
private val OnSkyDim = Color(0xD9FFFFFF)
private val RainBlue = Color(0xFFBFE3FF)

/**
 * Weather card that packs as much as fits:
 *  - always: icon, temperature, condition, high/low, feels-like, rain chance, sunset
 *  - from ~110 dp tall: the next hours
 *  - from ~190 dp tall: the next days in one row
 * It measures its own space, so it works at any size in the side panel or above/below the camera.
 */
@Composable
fun WeatherCard(s: AppSettings, modifier: Modifier) {
    val weather by WeatherRepository.state.collectAsState()
    val error by WeatherRepository.error.collectAsState()
    val now = rememberNow()
    val w = weather
    if (w == null) {
        PanelCard(modifier, padding = 12.dp) {
            Text("Weather", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    s.weatherLat == null -> "Pick your town in Settings \u2192 Weather & calendar."
                    error != null -> "Weather unavailable right now."
                    else -> "Loading weather\u2026"
                },
                color = Palette.TextDim, fontSize = 13.sp
            )
        }
        return
    }
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .background(weatherGradient(w.code, w.isDay), shape)
    ) {
        val bounded = constraints.hasBoundedHeight
        val showHours = !bounded || maxHeight >= 110.dp
        val showDays = !bounded || maxHeight >= 190.dp
        val hourCount = (maxWidth.value / 46f).toInt().coerceIn(4, 12)
        val dayCount = (maxWidth.value / 52f).toInt().coerceIn(3, 7)
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            WeatherHeader(s, w)
            if (showHours) {
                Spacer(Modifier.height(6.dp))
                HourlyRow(s, w, hourCount)
            }
            if (showDays) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x33FFFFFF)))
                Spacer(Modifier.height(4.dp))
                DailyRow(w, dayCount)
                val ageMin = ((now - w.fetchedAt) / 60_000).toInt()
                if (ageMin > 60) {
                    Text("Updated $ageMin min ago", color = Palette.Warn, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun WeatherHeader(s: AppSettings, w: Weather) {
    val (icon, desc) = WeatherRepository.describe(w.code, w.isDay)
    val today = w.days.firstOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 30.sp)
        Spacer(Modifier.width(6.dp))
        Text("${w.temp.roundToInt()}\u00B0", color = OnSky, fontSize = 36.sp, fontWeight = FontWeight.Light, lineHeight = 38.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(desc, color = OnSky, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val hl = if (today != null) "H ${today.max.roundToInt()}\u00B0  L ${today.min.roundToInt()}\u00B0  \u00B7  " else ""
            Text(hl + "Feels ${w.feelsLike.roundToInt()}\u00B0", color = OnSkyDim, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (today != null && today.precipPct > 0) Text("\uD83D\uDCA7 ${today.precipPct}%", color = RainBlue, fontSize = 12.sp)
            w.sunset?.let { ss ->
                if (ss.toLocalDate() == LocalDate.now()) {
                    Text(
                        "\uD83C\uDF07 " + ss.format(DateTimeFormatter.ofPattern(if (s.use24h) "HH:mm" else "h:mm", Locale.US)),
                        color = OnSkyDim, fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun HourlyRow(s: AppSettings, w: Weather, count: Int) {
    val nowHour = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
    val hours = w.hours.filter { !it.time.isBefore(nowHour) }.take(count)
    if (hours.isEmpty()) return
    val fmt = DateTimeFormatter.ofPattern(if (s.use24h) "HH" else "ha", Locale.US)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        hours.forEachIndexed { i, h ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (i == 0) "Now" else h.time.format(fmt).lowercase(), color = OnSkyDim, fontSize = 10.sp)
                Text(WeatherRepository.describe(h.code, h.isDay).first, fontSize = 15.sp)
                Text("${h.temp.roundToInt()}\u00B0", color = OnSky, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(if (h.precipPct >= 20) "${h.precipPct}%" else " ", color = RainBlue, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun DailyRow(w: Weather, count: Int) {
    val days = w.days.take(count)
    if (days.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        days.forEachIndexed { i, d ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (i == 0) "Today" else d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    color = OnSkyDim, fontSize = 10.sp
                )
                Text(WeatherRepository.describe(d.code).first, fontSize = 15.sp)
                Row {
                    Text("${d.max.roundToInt()}\u00B0", color = OnSky, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(" ${d.min.roundToInt()}\u00B0", color = OnSkyDim, fontSize = 11.sp)
                }
                Text(if (d.precipPct >= 20) "${d.precipPct}%" else " ", color = RainBlue, fontSize = 9.sp)
            }
        }
    }
}

// ------------------------------------------------------------------ month calendar with Hebrew dates

private data class MonthCell(val date: LocalDate, val hDay: Int, val hMonth: String)

private fun buildCells(ym: YearMonth): List<MonthCell?> {
    val out = ArrayList<MonthCell?>()
    repeat(ym.atDay(1).dayOfWeek.value % 7) { out.add(null) }   // weeks start on Sunday
    for (d in 1..ym.lengthOfMonth()) {
        val date = ym.atDay(d)
        val p = HebrewDate.partsOf(date)
        out.add(MonthCell(date, p.day, p.monthName))
    }
    while (out.size % 7 != 0) out.add(null)
    return out
}

@Composable
fun MonthCalendarCard(s: AppSettings, compact: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val today by produceState(LocalDate.now()) {
        while (true) {
            delay(60_000)
            value = LocalDate.now()
        }
    }
    var shown by remember { mutableStateOf(YearMonth.now()) }
    val thisMonth = YearMonth.from(today)
    // Browsing another month snaps back after a minute.
    LaunchedEffect(shown, thisMonth) {
        if (shown != thisMonth) {
            delay(60_000)
            shown = thisMonth
        }
    }
    LaunchedEffect(shown, s.weatherLat, s.weatherLon, s.candleMinutes, today) { HebcalMonth.load(shown, s) }
    val all by HebcalMonth.data.collectAsState()
    val items = all[shown.toString()] ?: emptyList()
    val byDate = remember(items) { items.groupBy { it.date } }
    var eventDays by remember { mutableStateOf<Set<LocalDate>>(emptySet()) }
    LaunchedEffect(shown, s.calendarIds, today) { eventDays = CalendarRepository.eventDays(context, shown, s.calendarIds) }
    val cells = remember(shown) { buildCells(shown) }
    val hebrewHeader = remember(shown) { HebrewDate.monthRange(shown) }

    PanelCard(modifier, padding = if (compact) 10.dp else 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    shown.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + shown.year,
                    color = Palette.Text, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.SemiBold
                )
                Text(hebrewHeader, color = Palette.Accent, fontSize = 12.sp, maxLines = 1)
            }
            NavText("\u2039") { shown = shown.minusMonths(1) }
            if (shown != thisMonth) NavText("Today") { shown = thisMonth }
            NavText("\u203A") { shown = shown.plusMonths(1) }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            val order = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
            order.forEach { dow ->
                Text(
                    dow.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    color = if (dow == DayOfWeek.SATURDAY) Palette.Accent else Palette.TextDim,
                    fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                )
            }
        }
        Column(if (compact) Modifier.weight(1f) else Modifier) {
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth().then(if (compact) Modifier.weight(1f) else Modifier.height(46.dp))) {
                    week.forEachIndexed { col, cell ->
                        DayCell(
                            cell = cell,
                            shabbos = col == 6,
                            today = today,
                            holidays = if (cell != null) byDate[cell.date] else null,
                            hasEvent = cell != null && cell.date in eventDays,
                            hebrewLetters = s.hebrewLetters,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            }
        }
        if (!compact && s.monthShowList) HolidayList(items, today)
    }
}

@Composable
private fun NavText(label: String, onClick: () -> Unit) {
    Text(
        label, color = Palette.TextDim, fontSize = if (label.length == 1) 22.sp else 13.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
private fun DayCell(
    cell: MonthCell?,
    shabbos: Boolean,
    today: LocalDate,
    holidays: List<HolidayItem>?,
    hasEvent: Boolean,
    hebrewLetters: Boolean,
    modifier: Modifier,
) {
    Box(modifier.padding(1.dp)) {
        if (cell != null) {
            val isToday = cell.date == today
            val major = holidays?.any { it.major } == true
            val holiday = holidays?.any { it.category == "holiday" } == true
            val roshChodesh = holidays?.any { it.category == "roshchodesh" } == true
            val bg = when {
                isToday -> Palette.Accent.copy(alpha = 0.25f)
                major -> Palette.Accent2.copy(alpha = 0.20f)
                shabbos -> Palette.CardHi
                else -> Color.Transparent
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        "${cell.date.dayOfMonth}",
                        color = if (isToday) Palette.Accent else Palette.Text,
                        fontSize = 13.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        when {
                            cell.hDay == 1 -> cell.hMonth.take(5)
                            hebrewLetters -> HebrewDate.gematria(cell.hDay)
                            else -> "${cell.hDay}"
                        },
                        color = if (cell.hDay == 1) Palette.Accent2 else Palette.TextDim,
                        fontSize = 10.sp, maxLines = 1
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (holiday) Dot(Palette.Accent2)
                    if (roshChodesh) Dot(Palette.Accent)
                    if (hasEvent) Dot(Palette.Good)
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(5.dp).background(color, CircleShape))
}

/** This month's upcoming holidays, Rosh Chodesh, next candle lighting, havdalah and parsha. */
@Composable
private fun HolidayList(items: List<HolidayItem>, today: LocalDate) {
    val shown = mutableListOf<HolidayItem>()
    val seen = mutableSetOf<String>()
    for (h in items) {
        if (h.date.isBefore(today)) continue
        when (h.category) {
            "candles", "havdalah", "parashat" -> if (seen.add(h.category)) shown += h
            "holiday", "roshchodesh" -> shown += h
        }
        if (shown.size >= 7) break
    }
    if (shown.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    val fmt = DateTimeFormatter.ofPattern("EEE d", Locale.getDefault())
    shown.forEach { h ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(h.date.format(fmt), color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.width(52.dp))
            Text(
                h.title, color = if (h.major) Palette.Accent2 else Palette.Text, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
        }
    }
}

// ------------------------------------------------------------------ agenda, Shabbos times

@Composable
fun AgendaCard(compact: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val events by CalendarRepository.events.collectAsState()
    PanelCard(modifier, padding = 12.dp) {
        Text("Coming up", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        if (!CalendarRepository.hasPermission(context)) {
            Text("Allow calendar access in Settings \u2192 Weather & calendar.", color = Palette.TextDim, fontSize = 13.sp)
            return@PanelCard
        }
        if (events.isEmpty()) {
            Text("Nothing scheduled.", color = Palette.TextDim, fontSize = 13.sp)
            return@PanelCard
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            var lastHeader = ""
            events.take(if (compact) 6 else 10).forEach { ev ->
                val header = dayHeader(ev)
                if (header != lastHeader) {
                    Text(header, color = Palette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    lastHeader = header
                }
                EventRow(ev)
            }
        }
    }
}

private fun dayHeader(ev: CalEvent): String {
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    if (ev.allDay) fmt.timeZone = TimeZone.getTimeZone("UTC")
    val day = fmt.format(Date(ev.begin))
    val local = SimpleDateFormat("yyyyMMdd", Locale.US)
    val today = local.format(Date())
    val tomorrow = local.format(Date(System.currentTimeMillis() + 86_400_000L))
    return when {
        day < today && !ev.allDay -> "Now"
        day <= today -> "Today"
        day == tomorrow -> "Tomorrow"
        else -> {
            val pretty = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
            if (ev.allDay) pretty.timeZone = TimeZone.getTimeZone("UTC")
            pretty.format(Date(ev.begin))
        }
    }
}

@Composable
private fun EventRow(ev: CalEvent) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(4.dp)
                .height(28.dp)
                .background(Color(ev.color or 0xFF000000.toInt()), RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ev.title, color = Palette.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (ev.allDay) "All day" else SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ev.begin)),
                color = Palette.TextDim, fontSize = 12.sp
            )
        }
    }
}

@Composable
fun ShabbosCard(compact: Boolean, modifier: Modifier) {
    val items by ZmanimRepository.items.collectAsState()
    PanelCard(modifier, padding = 12.dp) {
        Text("Shabbos & Yom Tov", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        if (items.isEmpty()) {
            Text("Times appear once a location is set.", color = Palette.TextDim, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            items.take(if (compact) 5 else 8).forEach { z ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        z.label, color = if (z.highlight) Palette.Text else Palette.TextDim, fontSize = 14.sp,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (z.value.isNotBlank()) {
                        Text(z.value, color = if (z.highlight) Palette.Accent else Palette.TextDim, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Android widgets (locked by default)

/** Wraps a widget; while locked, taps never reach it, so it can't open other apps. */
class TouchBlockFrame(context: Context) : FrameLayout(context) {
    var blockTouches: Boolean = true

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = blockTouches || super.onInterceptTouchEvent(ev)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = if (blockTouches) false else super.onTouchEvent(event)
}

@Composable
private fun WidgetCard(activity: MainActivity, s: AppSettings, slot: WidgetSlot, compact: Boolean, modifier: Modifier) {
    val viewModifier = if (compact) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(slot.heightDp.dp)
    PanelCard(modifier, padding = 4.dp) {
        AndroidView(
            factory = { ctx ->
                TouchBlockFrame(ctx).apply {
                    val child = activity.widgetHost.createView(ctx, slot.id)
                        ?: TextView(ctx).apply {
                            text = "Widget unavailable \u2014 remove it in Settings"
                            setTextColor(android.graphics.Color.LTGRAY)
                        }
                    addView(child, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            update = { frame -> frame.blockTouches = !s.widgetsInteractive },
            modifier = viewModifier
        )
    }
}
