@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.CustomEvent
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.data.ZNames
import com.menachem.camdeck.info.CalEvent
import com.menachem.camdeck.info.CalendarRepository
import com.menachem.camdeck.info.DailyZmanim
import com.menachem.camdeck.info.EventStore
import com.menachem.camdeck.info.HebcalMonth
import com.menachem.camdeck.info.HebrewDate
import com.menachem.camdeck.info.HolidayItem
import com.menachem.camdeck.info.Weather
import com.menachem.camdeck.info.WeatherRepository
import com.menachem.camdeck.util.EventLog
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Large pop-up used by the weather and calendar cards. Closes itself when nobody has touched the
 * screen for the time set in Settings → Always on, so the camera is never left covered.
 */
@Composable
private fun DetailDialog(title: String, subtitle: String, onDismiss: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    ReturnWhenIdle(Prefs.current.homeReturnSec) { onDismiss() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .trackTouches()
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (subtitle.isNotBlank()) Text(subtitle, color = Palette.Accent, fontSize = 14.sp, maxLines = 1)
                }
                actions()
                TextButton(onClick = onDismiss) { Text("Close", fontSize = 16.sp) }
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Card)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(label, color = Palette.TextDim, fontSize = 12.sp)
        Text(value, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = Palette.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

/** Adds " · 0.12 in" when the source gives amounts, nothing when it doesn't. */
private fun withAmount(pct: Int, amount: Double, fahrenheit: Boolean): String {
    val a = WeatherRepository.amountText(amount, fahrenheit)
    return "$pct%" + if (a.isNotEmpty()) " \u00B7 $a" else ""
}

// ------------------------------------------------------------------ weather

@Composable
fun WeatherDetailDialog(s: AppSettings, w: Weather, onDismiss: () -> Unit) {
    val (icon, desc0) = WeatherRepository.describe(w.code, w.isDay)
    val desc = w.condText.ifBlank { desc0 }
    val today = w.days.firstOrNull()
    val speed = if (w.fahrenheit) "mph" else "km/h"
    val rainPct = WeatherRepository.rainChanceAhead(w)
    val rainAmt = WeatherRepository.rainAmountAhead(w)
    val updated = SimpleDateFormat(if (s.use24h) "HH:mm" else "h:mm a", Locale.US).format(Date(w.fetchedAt))
    DetailDialog(s.weatherPlace.substringBefore(','), "Updated $updated \u00B7 ${w.source}", onDismiss) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(weatherGradient(w.code, w.isDay))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(icon, fontSize = 52.sp)
                Spacer(Modifier.width(12.dp))
                Text("${w.temp.roundToInt()}\u00B0", color = OnSky, fontSize = 60.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(desc, color = OnSky, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    Text("Feels like ${w.feelsLike.roundToInt()}\u00B0", color = OnSkyDim, fontSize = 15.sp)
                    if (today != null) Text("High ${today.max.roundToInt()}\u00B0 \u00B7 Low ${today.min.roundToInt()}\u00B0", color = OnSkyDim, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            SpreadRow(Modifier.fillMaxWidth(), fill = true, minGap = 8.dp, lineGap = 8.dp) {
                Stat("Rain, next 12 h", withAmount(rainPct, rainAmt, w.fahrenheit))
                if (w.humidity > 0) Stat("Humidity", "${w.humidity}%")
                Stat("Wind", "${w.wind.roundToInt()} $speed")
                if (today != null && today.windMax > 0) Stat("Gusts today up to", "${today.windMax.roundToInt()} $speed")
                if (today != null && today.uvMax > 0) Stat("UV index max", String.format(Locale.US, "%.0f", today.uvMax))
                w.sunrise?.let { Stat("Sunrise", hm(it, s.use24h)) }
                w.sunset?.let { Stat("Sunset", hm(it, s.use24h)) }
            }

            SectionLabel("Next hours \u2014 swipe sideways")
            val nowHour = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
            val hours = w.hours.filter { !it.time.isBefore(nowHour) }.take(48)
            val fmt = DateTimeFormatter.ofPattern(if (s.use24h) "HH:mm" else "h a", Locale.US)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Card)
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp, horizontal = 4.dp)
            ) {
                hours.forEachIndexed { i, h ->
                    val newDay = i == 0 || h.time.hour == 0
                    Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (newDay) (if (i == 0) "Today" else h.time.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())) else " ",
                            color = Palette.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                        Text(if (i == 0) "Now" else h.time.format(fmt).lowercase(), color = Palette.TextDim, fontSize = 12.sp)
                        Text(WeatherRepository.describe(h.code, h.isDay).first, fontSize = 22.sp)
                        Text("${h.temp.roundToInt()}\u00B0", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (h.precipPct > 0) "${h.precipPct}%" else "\u2013", color = RainBlue, fontSize = 12.sp)
                        Text(
                            if (h.precipAmount > 0.0) WeatherRepository.amountText(h.precipAmount, w.fahrenheit) else " ",
                            color = Palette.TextDim, fontSize = 10.sp
                        )
                    }
                }
            }

            SectionLabel("${w.days.size} days")
            val gMin = w.days.minOfOrNull { it.min } ?: 0.0
            val gMax = w.days.maxOfOrNull { it.max } ?: 1.0
            val span = (gMax - gMin).coerceAtLeast(1.0)
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(Palette.Card).padding(horizontal = 12.dp, vertical = 4.dp)) {
                w.days.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(78.dp)) {
                            Text(
                                if (i == 0) "Today" else d.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                                color = Palette.Text, fontSize = 15.sp, maxLines = 1
                            )
                            Text(d.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)), color = Palette.TextDim, fontSize = 11.sp)
                        }
                        Text(WeatherRepository.describe(d.code).first, fontSize = 22.sp, modifier = Modifier.width(36.dp))
                        Text(
                            WeatherRepository.describe(d.code).second, color = Palette.TextDim, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(120.dp)
                        )
                        Text(
                            if (d.precipPct > 0) withAmount(d.precipPct, d.precipAmount, w.fahrenheit) else "",
                            color = RainBlue, fontSize = 12.sp, modifier = Modifier.width(110.dp)
                        )
                        Text("${d.min.roundToInt()}\u00B0", color = Palette.TextDim, fontSize = 15.sp, textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
                        // temperature range bar, on a scale shared by all days
                        Row(Modifier.weight(1f).padding(horizontal = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.CardHi)) {
                            val a = ((d.min - gMin) / span).toFloat().coerceIn(0f, 1f)
                            val b = ((d.max - d.min) / span).toFloat().coerceIn(0.02f, 1f)
                            val c = (1f - a - b).coerceAtLeast(0f)
                            if (a > 0f) Spacer(Modifier.weight(a))
                            Box(Modifier.weight(b).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Palette.Accent))
                            if (c > 0f) Spacer(Modifier.weight(c))
                        }
                        Text("${d.max.roundToInt()}\u00B0", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(40.dp))
                    }
                }
            }
            Text(
                when {
                    w.source.startsWith("Google") -> "Weather data: Google"
                    w.source.startsWith("US National") -> "Weather data: US National Weather Service (weather.gov)"
                    else -> "Weather data: ${w.source} \u00B7 Open-Meteo.com (CC BY 4.0)"
                },
                color = Palette.TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

// ------------------------------------------------------------------ calendar

private fun hebDateText(d: LocalDate, hebrew: Boolean): String {
    val p = HebrewDate.partsOf(d)
    return if (hebrew) "${HebrewDate.letters(p.day)} ${p.monthHe} ${HebrewDate.letters(p.year)}" else "${p.day} ${p.monthName} ${p.year}"
}

private fun itemTitle(h: HolidayItem, hebrew: Boolean): String = if (hebrew && h.hebrew.isNotBlank()) h.hebrew else h.title

private fun itemColor(h: HolidayItem): Color = when (h.category) {
    "holiday" -> Palette.Accent2
    "roshchodesh" -> Palette.Accent
    "candles", "havdalah" -> Palette.Warn
    else -> Palette.TextDim
}

private fun eventTime(ev: CalEvent, use24h: Boolean): String {
    if (ev.allDay) return "All day"
    val f = SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault())
    return f.format(Date(ev.begin)) + " \u2013 " + f.format(Date(ev.end))
}

/**
 * Big month view: every cell lists its holidays and events. Tap a day for its details, where
 * events can be added by hand or scanned from an invitation; tap one of your events to edit it.
 * Swipe left/right on the grid to change month.
 */
@Composable
fun CalendarDetailDialog(s: AppSettings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now()
    var shown by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    LaunchedEffect(shown, s.weatherLat, s.weatherLon, s.candleMinutes) { HebcalMonth.load(shown, s) }
    val all by HebcalMonth.data.collectAsState()
    val items = all[shown.toString()].orEmpty()
    val byDate = remember(items) { items.groupBy { it.date } }
    var events by remember { mutableStateOf<Map<LocalDate, List<CalEvent>>>(emptyMap()) }
    val live by Prefs.settings.collectAsState()
    LaunchedEffect(shown, s.calendarIds, live.customEvents) { events = CalendarRepository.monthEvents(context, shown, s.calendarIds) }
    // null = closed; otherwise (event to edit, or null for a new one) and its day
    var editing by remember { mutableStateOf<Pair<CustomEvent?, LocalDate>?>(null) }
    var scanning by remember { mutableStateOf(false) }
    val cells = remember(shown) { buildCells(shown) }
    val hebrew = s.hebrewDateHebrew
    val title = shown.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + shown.year
    val sub = if (hebrew) HebrewDate.monthRangeHebrew(shown) else HebrewDate.monthRange(shown)

    DetailDialog(title, sub, onDismiss, actions = {
        // Big buttons, kept clear of the corner and the Close button.
        NavText("\u2039") { shown = shown.minusMonths(1) }
        if (shown != YearMonth.from(today)) NavText("Today") { shown = YearMonth.from(today); selected = today }
        NavText("\u203A") { shown = shown.plusMonths(1) }
        Spacer(Modifier.width(24.dp))
    }) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(2.4f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth()) {
                    listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY).forEach { dow ->
                        Text(
                            dow.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            color = if (dow == DayOfWeek.SATURDAY) Palette.Accent else Palette.TextDim,
                            fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                        )
                    }
                }
                // Weeks stretch to fill the space but never get shorter than 76 dp; then they scroll.
                // Swipe left/right to change month.
                val weeks = cells.size / 7
                var drag by remember { mutableStateOf(0f) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag < -100f) shown = shown.plusMonths(1)
                            if (drag > 100f) shown = shown.minusMonths(1)
                            drag = 0f
                        },
                        onDragCancel = { drag = 0f },
                    ) { change, amount -> change.consume(); drag += amount }
                }) {
                  val rowH = maxOf(76.dp, maxHeight / weeks)
                  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                cells.chunked(7).forEach { week ->
                    Row(Modifier.height(rowH).fillMaxWidth()) {
                        week.forEachIndexed { col, cell ->
                            Box(Modifier.weight(1f).fillMaxHeight().padding(2.dp)) {
                                if (cell != null) BigDayCell(
                                    cell, col == 6, cell.date == today, cell.date == selected,
                                    byDate[cell.date].orEmpty(), events[cell.date].orEmpty(), s
                                ) { selected = cell.date }
                            }
                        }
                    }
                }
                  }
                }
            }
            DayDetails(
                selected, byDate[selected].orEmpty(), events[selected].orEmpty(), s,
                Modifier.weight(1f).fillMaxHeight(),
                onAdd = { editing = null to selected },
                onScan = { scanning = true },
                onEdit = { id -> live.customEvents.firstOrNull { it.id == id }?.let { editing = it to selected } }
            )
        }
    }
    editing?.let { (ev, day) -> EventEditorDialog(ev, day, { editing = null }) }
    if (scanning) InviteScanDialog(selected) { scanning = false }
}

@Composable
private fun BigDayCell(
    cell: MonthCell,
    shabbos: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    holidays: List<HolidayItem>,
    events: List<CalEvent>,
    s: AppSettings,
    onClick: () -> Unit,
) {
    val major = holidays.any { it.major }
    val bg = when {
        isSelected -> Palette.Accent.copy(alpha = 0.32f)
        isToday -> Palette.Accent.copy(alpha = 0.18f)
        major -> Palette.Accent2.copy(alpha = 0.18f)
        shabbos -> Palette.CardHi
        else -> Palette.Card
    }
    // Candle lighting / havdalah are shown in the day panel; the cell keeps holidays, parsha and events.
    val lines = holidays.filter { it.category != "candles" && it.category != "havdalah" }
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 5.dp, vertical = 3.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                "${cell.date.dayOfMonth}", color = if (isToday) Palette.Accent else Palette.Text,
                fontSize = 16.sp, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f)
            )
            Text(
                when {
                    cell.hDay == 1 && s.hebrewLetters -> cell.hMonthHe
                    cell.hDay == 1 -> cell.hMonth
                    s.hebrewLetters -> HebrewDate.gematria(cell.hDay)
                    else -> "${cell.hDay}"
                },
                color = if (cell.hDay == 1) Palette.Accent2 else Palette.TextDim, fontSize = 12.sp, maxLines = 1
            )
        }
        val maxLines = 4
        var used = 0
        lines.forEach { h ->
            if (used < maxLines) {
                Text(itemTitle(h, s.hebrewDateHebrew), color = itemColor(h), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                used++
            }
        }
        events.forEach { ev ->
            if (used < maxLines) {
                Text(
                    ev.title, color = if (ev.customId.isNotEmpty()) Color(EventStore.RED) else Palette.Good,
                    fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = bidiStyle()
                )
                used++
            }
        }
        val more = lines.size + events.size - used
        if (more > 0) Text("+$more more", color = Palette.TextDim, fontSize = 9.sp)
    }
}

@Composable
private fun DayDetails(
    day: LocalDate,
    holidays: List<HolidayItem>,
    events: List<CalEvent>,
    s: AppSettings,
    modifier: Modifier,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val zst by DailyZmanim.state.collectAsState()
    val context = LocalContext.current
    val hebrewZ = s.zNames == ZNames.HEBREW
    // Zmanim for the selected day: hidden until asked for; stays open while you tap other days.
    var showZ by remember { mutableStateOf(false) }
    var zErr by remember(day) { mutableStateOf("") }
    var zLoading by remember(day) { mutableStateOf(false) }
    val zDay = zst.days[day] ?: zst.day?.takeIf { it.date == day }
    LaunchedEffect(day, showZ) {
        if (showZ && DailyZmanim.cached(day) == null) {
            zLoading = true
            zErr = ""
            try {
                DailyZmanim.dayFor(context, Prefs.current, day)
            } catch (e: Exception) {
                zErr = e.message ?: e.javaClass.simpleName
                EventLog.log("Zmanim", "Calendar look-up for $day failed: $zErr")
            }
            zLoading = false
        }
    }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .padding(12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault())), color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(hebDateText(day, s.hebrewDateHebrew), color = Palette.Accent, fontSize = 15.sp)
            }
            // Small toggle for this day's zmanim.
            Text(
                (if (hebrewZ) "\u05D6\u05DE\u05E0\u05D9\u05DD" else "Zmanim") + if (showZ) " \u25B4" else " \u25BE",
                color = if (showZ) Color(0xFF00131F) else Palette.Accent, fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (showZ) Palette.Accent else Palette.CardHi)
                    .clickable { showZ = !showZ }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
        if (showZ) {
            val f = DateTimeFormatter.ofPattern(if (s.use24h) "HH:mm" else "h:mm a", Locale.US)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Palette.CardHi)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                when {
                    zDay != null && zDay.entries.isNotEmpty() -> {
                        zDay.entries.forEach { e ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                Text(
                                    DailyZmanim.label(e.key, hebrewZ, e), color = Palette.TextDim, fontSize = 13.sp,
                                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = bidiStyle()
                                )
                                Text(e.time.format(f).lowercase(), color = Palette.Text, fontSize = 13.sp)
                            }
                        }
                        Text(
                            listOf(zDay.place, zDay.source).filter { it.isNotBlank() }.joinToString(" \u00B7 "),
                            color = Palette.TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    zLoading -> Text("Loading zmanim\u2026", color = Palette.TextDim, fontSize = 13.sp)
                    zErr.isNotBlank() -> Text("Couldn't load zmanim: $zErr", color = Palette.Warn, fontSize = 13.sp)
                    else -> Text("No zmanim for this day.", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
        }
        if (holidays.isNotEmpty()) {
            SectionLabel("Jewish calendar")
            holidays.forEach { h ->
                Text(itemTitle(h, s.hebrewDateHebrew), color = itemColor(h), fontSize = 14.sp, modifier = Modifier.padding(vertical = 1.dp), style = bidiStyle())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionLabel("Events") }
            TextButton(onClick = onScan) {
                InviteScanIcon(24.dp)
                Spacer(Modifier.width(4.dp))
                Text("Scan")
            }
            TextButton(onClick = onAdd) { Text("+ Add") }
        }
        if (events.isEmpty()) {
            Text(
                if (CalendarRepository.hasPermission(context)) "Nothing scheduled." else "Nothing added. (Tablet calendar not allowed yet.)",
                color = Palette.TextDim, fontSize = 13.sp
            )
        }
        events.forEach { ev ->
            val mine = ev.customId.isNotEmpty()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (mine) Modifier.clickable { onEdit(ev.customId) } else Modifier)
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(4.dp).height(30.dp).background(Color(ev.color or 0xFF000000.toInt()), RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        ev.title, color = if (mine) Color(EventStore.RED) else Palette.Text, fontSize = 14.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = bidiStyle()
                    )
                    Text(eventTime(ev, s.use24h) + if (ev.calendarName.isNotBlank()) "  \u00B7  ${ev.calendarName}" else "", color = Palette.TextDim, fontSize = 11.sp, maxLines = 1)
                }
                if (mine) Text("Edit", color = Palette.Accent, fontSize = 12.sp)
            }
        }
    }
}
