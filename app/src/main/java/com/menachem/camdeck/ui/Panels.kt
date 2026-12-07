@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.info.CalEvent
import com.menachem.camdeck.info.CalendarRepository
import com.menachem.camdeck.info.HebrewDate
import com.menachem.camdeck.info.WeatherRepository
import com.menachem.camdeck.info.ZmanimRepository
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

@Composable
fun SidePanel(
    activity: MainActivity,
    settings: AppSettings,
    setupIncomplete: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (settings.showClock) ClockCard(settings)
            if (settings.showWeather) WeatherCard(settings)
            if (settings.showZmanim) ZmanimCard()
            if (settings.showCalendar) CalendarCard()
            if (settings.showWidgets) {
                settings.widgets.forEach { slot ->
                    PanelCard(padding = 4.dp) {
                        AndroidView(
                            factory = { ctx ->
                                activity.widgetHost.createView(ctx, slot.id)
                                    ?: TextView(ctx).apply { text = "Widget unavailable — remove it in Settings" }
                            },
                            modifier = Modifier.fillMaxWidth().height(slot.heightDp.dp)
                        )
                    }
                }
            }
            if (!settings.showClock) Spacer(Modifier.height(36.dp))
        }
        GearButton(setupIncomplete, onOpenSettings, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
fun PanelCard(padding: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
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

private fun isAfterSunset(now: Long): Boolean {
    val sunset = WeatherRepository.state.value?.sunset ?: return false
    val today = LocalDate.now()
    if (sunset.toLocalDate() != today) return false
    return LocalDateTime.now().isAfter(sunset)
}

@Composable
fun ClockCard(s: AppSettings) {
    val now = rememberNow()
    val date = Date(now)
    PanelCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                SimpleDateFormat(timePattern(s), Locale.getDefault()).format(date),
                color = Palette.Text, fontSize = 64.sp, fontWeight = FontWeight.Light, lineHeight = 66.sp
            )
            if (!s.use24h) {
                Text(
                    SimpleDateFormat("a", Locale.getDefault()).format(date),
                    color = Palette.TextDim, fontSize = 20.sp,
                    modifier = Modifier.padding(start = 6.dp, bottom = 12.dp)
                )
            }
        }
        Text(
            SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(date),
            color = Palette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Medium
        )
        if (s.showHebrewDate) {
            val after = isAfterSunset(now)
            Text(
                HebrewDate.format(now, after) + if (after) "  · after sunset" else "",
                color = Palette.TextDim, fontSize = 15.sp
            )
        }
    }
}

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
        if (s.showWeather && w != null) {
            Text("${WeatherRepository.describe(w.code, w.isDay).first} ${w.temp.roundToInt()}°", color = Color.White, fontSize = 20.sp)
        }
    }
}

@Composable
fun WeatherCard(s: AppSettings) {
    val weather by WeatherRepository.state.collectAsState()
    val error by WeatherRepository.error.collectAsState()
    val now = rememberNow()
    PanelCard {
        val w = weather
        if (s.weatherLat == null) {
            Text("Weather", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Pick your town in Settings → Weather & calendar.", color = Palette.TextDim, fontSize = 14.sp)
            return@PanelCard
        }
        if (w == null) {
            Text(if (error != null) "Weather unavailable" else "Loading weather…", color = Palette.TextDim, fontSize = 15.sp)
            return@PanelCard
        }
        val (icon, desc) = WeatherRepository.describe(w.code, w.isDay)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 44.sp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("${w.temp.roundToInt()}°", color = Palette.Text, fontSize = 40.sp, fontWeight = FontWeight.Light, lineHeight = 42.sp)
                Text(desc, color = Palette.TextDim, fontSize = 14.sp)
            }
        }
        val today = w.days.firstOrNull()
        Text(
            buildString {
                append("Feels ${w.feelsLike.roundToInt()}°")
                if (today != null) append("  ·  H ${today.max.roundToInt()}° L ${today.min.roundToInt()}°")
                append("  ·  ${w.humidity}%")
            },
            color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.days.drop(1).take(3).forEach { d ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = Palette.TextDim, fontSize = 12.sp)
                    Text(WeatherRepository.describe(d.code).first, fontSize = 22.sp)
                    Text("${d.max.roundToInt()}° / ${d.min.roundToInt()}°", color = Palette.Text, fontSize = 13.sp)
                    if (d.precipPct >= 20) Text("💧${d.precipPct}%", color = Palette.Accent, fontSize = 11.sp)
                }
            }
        }
        val ageMin = ((now - w.fetchedAt) / 60_000).toInt()
        Text(
            (if (ageMin < 1) "Updated just now" else "Updated $ageMin min ago") + "  ·  Open-Meteo",
            color = if (ageMin > 120) Palette.Warn else Palette.TextDim.copy(alpha = 0.6f),
            fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
fun ZmanimCard() {
    val items by ZmanimRepository.items.collectAsState()
    PanelCard {
        Text("Shabbos & Yom Tov", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        if (items.isEmpty()) {
            Text("Times appear once a location is set.", color = Palette.TextDim, fontSize = 13.sp)
        }
        items.take(6).forEach { z ->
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
        Text("Hebcal", color = Palette.TextDim.copy(alpha = 0.6f), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun CalendarCard() {
    val context = LocalContext.current
    val events by CalendarRepository.events.collectAsState()
    PanelCard {
        Text("Coming up", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        if (!CalendarRepository.hasPermission(context)) {
            Text("Allow calendar access in Settings → Weather & calendar.", color = Palette.TextDim, fontSize = 13.sp)
            return@PanelCard
        }
        if (events.isEmpty()) {
            Text("Nothing scheduled.", color = Palette.TextDim, fontSize = 13.sp)
            return@PanelCard
        }
        var lastHeader = ""
        events.take(8).forEach { ev ->
            val header = dayHeader(ev)
            if (header != lastHeader) {
                Text(header, color = Palette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                lastHeader = header
            }
            EventRow(ev)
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
