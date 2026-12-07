@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.Placement
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.data.ZField
import com.menachem.camdeck.data.ZNames
import com.menachem.camdeck.data.ZSource
import com.menachem.camdeck.data.ZSpot
import com.menachem.camdeck.info.DailyZmanim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private data class ZRow(val label: String, val time: LocalDateTime)

private fun zRows(s: AppSettings, day: DailyZmanim.Day?, spot: ZSpot): List<ZRow> {
    if (day == null) return emptyList()
    val hebrew = s.zNames == ZNames.HEBREW
    return s.zFields.filter { it.spot == spot }.mapNotNull { f ->
        val e = day.entries.firstOrNull { it.key == f.key } ?: return@mapNotNull null
        ZRow(f.label.ifBlank { DailyZmanim.label(f.key, hebrew, e) }, e.time)
    }
}

private fun fmt(t: LocalDateTime, use24h: Boolean): String =
    t.format(DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm", Locale.US))

private fun ampm(t: LocalDateTime): String = t.format(DateTimeFormatter.ofPattern("a", Locale.US))

private fun full(t: LocalDateTime, use24h: Boolean): String = if (use24h) fmt(t, true) else fmt(t, false) + " " + ampm(t)

@Composable
private fun rememberNowMinute(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            now = LocalDateTime.now()
        }
    }
    return now
}

/** "⚠ Dec 6 — not updated" style note, or "" when the data is today's. */
private fun staleNote(day: DailyZmanim.Day?, error: String): String {
    if (day == null) return if (error.isNotBlank()) "\u26A0 Zmanim unavailable: $error" else ""
    if (day.date != LocalDate.now()) {
        return "\u26A0 " + day.date.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)) + " \u2014 not updated"
    }
    return ""
}

/**
 * Lays children out in lines. Each line's free space is shared evenly between the items, so a
 * short list spreads across the width instead of leaving an empty box. Items that don't fit go to
 * another line instead of being scrolled out of sight. With [fill] = false the row is only as wide
 * as its widest line (used for the overlay on the video).
 */
@Composable
fun SpreadRow(modifier: Modifier = Modifier, fill: Boolean = true, minGap: Dp = 6.dp, lineGap: Dp = 2.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = minGap.roundToPx()
        val lg = lineGap.roundToPx()
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else Constraints.Infinity
        val ps = measurables.map { it.measure(Constraints(maxWidth = maxW)) }
        val lines = mutableListOf<MutableList<Placeable>>()
        var cur = mutableListOf<Placeable>()
        var w = 0
        for (pl in ps) {
            val add = if (cur.isEmpty()) pl.width else w + gap + pl.width
            if (cur.isNotEmpty() && add > maxW) {
                lines += cur
                cur = mutableListOf(pl)
                w = pl.width
            } else {
                cur += pl
                w = add
            }
        }
        if (cur.isNotEmpty()) lines += cur
        val widest = lines.maxOfOrNull { l -> l.sumOf { it.width } + gap * (l.size - 1) } ?: 0
        val width = (if (fill && constraints.hasBoundedWidth) constraints.maxWidth else minOf(widest, maxW))
            .coerceAtLeast(constraints.minWidth)
        val heights = lines.map { l -> l.maxOf { it.height } }
        val height = (heights.sum() + lg * (lines.size - 1).coerceAtLeast(0))
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            var y = 0
            lines.forEachIndexed { li, l ->
                val total = l.sumOf { it.width }
                val space = if (fill) ((width - total).toFloat() / (l.size + 1)).coerceAtLeast(0f)
                else ((width - total - gap * (l.size - 1)).toFloat() / 2f).coerceAtLeast(0f)
                var x = space
                for (pl in l) {
                    pl.placeRelative(x.roundToInt(), y + (heights[li] - pl.height) / 2)
                    x += pl.width + if (fill) space else gap.toFloat()
                }
                y += heights[li] + lg
            }
        }
    }
}

private fun countdown(now: LocalDateTime, t: LocalDateTime): String {
    val m = Duration.between(now, t).toMinutes()
    return when {
        m < 0 || m >= 180 -> ""
        m >= 60 -> "${m / 60}h ${m % 60}m"
        else -> "${m}m"
    }
}

/** One zman. Two-line (label over time) for the clock bar, one line for under the video. */
@Composable
private fun ZChip(r: ZRow, isNext: Boolean, past: Boolean, use24h: Boolean, now: LocalDateTime, twoLine: Boolean, size: Int, onVideo: Boolean) {
    val dim = if (onVideo) Color(0xCCFFFFFF) else Palette.TextDim
    val main = if (onVideo) Color.White else Palette.Text
    val timeColor = when { isNext -> Palette.Accent; past -> dim.copy(alpha = 0.6f); else -> main }
    val labelColor = when { isNext -> Palette.Accent; past -> dim.copy(alpha = 0.55f); else -> dim }
    val bg = if (isNext) Palette.Accent.copy(alpha = if (onVideo) 0.30f else 0.18f) else Color.Transparent
    val cd = if (isNext) countdown(now, r.time) else ""
    val weight = if (isNext) FontWeight.Bold else FontWeight.SemiBold
    if (twoLine) {
        Column(
            Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 7.dp, vertical = 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(r.label, fontSize = (size - 4).sp, lineHeight = (size - 2).sp, color = labelColor, maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmt(r.time, use24h), fontSize = size.sp, lineHeight = (size + 2).sp, fontWeight = weight, color = timeColor)
                if (!use24h) Text(ampm(r.time).lowercase(), fontSize = (size - 6).coerceAtLeast(8).sp, color = labelColor, modifier = Modifier.padding(start = 1.dp, bottom = 2.dp))
                if (cd.isNotBlank()) Text(" \u00B7 $cd", fontSize = (size - 5).coerceAtLeast(8).sp, color = Palette.Accent, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    } else {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(r.label + " ", fontSize = (size - 3).sp, color = labelColor, maxLines = 1)
            Text(fmt(r.time, use24h), fontSize = size.sp, fontWeight = weight, color = timeColor)
            if (!use24h) Text(ampm(r.time).lowercase(), fontSize = (size - 6).coerceAtLeast(8).sp, color = labelColor)
            if (cd.isNotBlank()) Text(" ($cd)", fontSize = (size - 4).coerceAtLeast(8).sp, color = Palette.Accent)
        }
    }
}

@Composable
private fun ZLine(s: AppSettings, spot: ZSpot, modifier: Modifier, twoLine: Boolean, size: Int, onVideo: Boolean, fill: Boolean) {
    val st by DailyZmanim.state.collectAsState()
    val now = rememberNowMinute()
    val rows = zRows(s, st.day, spot)
    val next = rows.filter { it.time.isAfter(now) }.minByOrNull { it.time }
    val note = staleNote(st.day, st.error)
    val dir = if (s.zNames == ZNames.HEBREW) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        if (rows.isEmpty()) {
            Text(
                when {
                    note.isNotBlank() -> note
                    st.loading -> "Loading zmanim\u2026"
                    else -> "Zmanim: Settings \u2192 Zmanim"
                },
                color = if (note.isNotBlank()) Palette.Warn else if (onVideo) Color(0xCCFFFFFF) else Palette.TextDim,
                fontSize = (size - 3).sp, maxLines = 1, modifier = modifier
            )
        } else {
            SpreadRow(modifier, fill = fill) {
                if (note.isNotBlank()) Text(note, color = Palette.Warn, fontSize = (size - 4).coerceAtLeast(9).sp, maxLines = 1)
                rows.forEach { r ->
                    val past = s.zDimPast && !r.time.isAfter(now) && r.time.toLocalDate() == now.toLocalDate()
                    ZChip(r, r === next, past, s.use24h, now, twoLine, size, onVideo)
                }
            }
        }
    }
}

/**
 * Zmanim set to "Under the camera". With [overlay] they sit on a translucent strip over the bottom
 * of the video and take no screen space; otherwise they form one slim line under it.
 */
@Composable
fun ZmanimUnderFeed(s: AppSettings, modifier: Modifier = Modifier, overlay: Boolean = false) {
    if (s.zFields.none { it.spot == ZSpot.UNDER_FEED }) return
    val size = s.zFeedTextSp.coerceIn(11, 26)
    val mod = if (overlay) {
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xA6000000)).padding(horizontal = 6.dp, vertical = 3.dp)
    } else {
        modifier.padding(horizontal = 2.dp)
    }
    ZLine(s, ZSpot.UNDER_FEED, mod, twoLine = false, size = size, onVideo = overlay, fill = !overlay)
}

/** Optional card version (side panel / above / below). */
@Composable
fun ZmanimCard(s: AppSettings, modifier: Modifier = Modifier) {
    val st by DailyZmanim.state.collectAsState()
    val now = rememberNowMinute()
    val rows = zRows(s, st.day, ZSpot.CARD)
    val next = rows.filter { it.time.isAfter(now) }.minByOrNull { it.time }
    val note = staleNote(st.day, st.error)
    val dir = if (s.zNames == ZNames.HEBREW) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        Column(
            modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.Card)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(20.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (rows.isEmpty()) {
                    Text(
                        if (s.zFields.none { it.spot == ZSpot.CARD }) "Choose zmanim for this card in Settings \u2192 Zmanim." else if (st.loading) "Loading\u2026" else "No data yet.",
                        color = Palette.TextDim, fontSize = 13.sp
                    )
                }
                rows.forEach { r ->
                    val isNext = r === next
                    val past = s.zDimPast && !r.time.isAfter(now) && r.time.toLocalDate() == now.toLocalDate()
                    val c = when { isNext -> Palette.Accent; past -> Palette.TextDim; else -> Palette.Text }
                    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, color = c, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val cd = if (isNext) countdown(now, r.time) else ""
                        if (cd.isNotBlank()) Text("$cd  ", color = Palette.Accent, fontSize = 11.sp)
                        Text(full(r.time, s.use24h), color = c, fontSize = 14.sp, fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
            if (note.isNotBlank()) Text(note, color = Palette.Warn, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Zmanim placed in the clock bar: label over time, spread across the free space. */
@Composable
fun ZmanimClockItems(s: AppSettings, modifier: Modifier = Modifier) {
    if (s.zFields.none { it.spot == ZSpot.CLOCK }) return
    ZLine(s, ZSpot.CLOCK, modifier, twoLine = true, size = s.zFeedTextSp.coerceIn(12, 22), onVideo = false, fill = true)
}

// ------------------------------------------------------------------ settings

@Composable
fun ZmanimSettings(s: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by DailyZmanim.state.collectAsState()
    var zipDraft by remember(s.zZip) { mutableStateOf(s.zZip) }
    var cityDraft by remember(s.zCityId) { mutableStateOf(s.zCityId) }
    var note by remember { mutableStateOf("") }
    val hebrew = s.zNames == ZNames.HEBREW

    SectionHeader("Zmanim", "Free daily zmanim. No account or key needed.")
    SettingsCard {
        ChoiceRow("Source", ZSource.entries.map { it to it.label }, s.zSource) { v -> Prefs.update { it.copy(zSource = v) } }
        Hint(
            "Chabad.org: the times from the Chabad.org zmanim page, by US ZIP code (or a Chabad.org city ID). " +
                "It isn't an official public API, so if it ever stops answering, CamDeck switches to Hebcal by itself and says so on screen.\n" +
                "Hebcal: official free API, calculated for the weather location."
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                zipDraft, { zipDraft = it.filter { c -> c.isDigit() }.take(5) },
                label = { Text("ZIP code") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                cityDraft, { cityDraft = it.filter { c -> c.isDigit() }.take(9) },
                label = { Text("or Chabad.org city ID") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                Prefs.update { it.copy(zZip = zipDraft, zCityId = cityDraft) }
                note = "Loading\u2026"
                scope.launch {
                    val ok = DailyZmanim.refresh(context, Prefs.current)
                    val d = DailyZmanim.state.value.day
                    note = if (ok && d != null) "Loaded ${d.entries.size} times from ${d.source}${if (d.place.isNotBlank()) " for ${d.place}" else ""}."
                    else "Failed: ${DailyZmanim.state.value.error}"
                }
            }) { Text("Save & load") }
            if (note.isNotBlank()) Text(note, color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }
        Hint("City ID: open a city on the Chabad.org zmanim page; the number after /locationid/ in the address is the ID. Leave it empty to use the ZIP.")
    }
    SettingsCard {
        ChoiceRow("Names", ZNames.entries.map { it to it.label }, s.zNames) { v -> Prefs.update { it.copy(zNames = v) } }
        Text("Quick layout", color = Palette.Text, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Button(onClick = { Prefs.update { st2 -> st2.copy(zFields = st2.zFields.map { it.copy(spot = ZSpot.CLOCK) }) } }) { Text("All next to the time") }
            Button(onClick = { Prefs.update { st2 -> st2.copy(zFields = st2.zFields.map { it.copy(spot = ZSpot.UNDER_FEED) }) } }) { Text("All under the camera") }
        }
        Hint("Next to the time: shown in the clock bar beside the date, label over time, spread across the free space. Make sure the clock is on (Settings \u2192 Display).")
        SwitchRow(
            "Draw \"under the camera\" zmanim over the bottom of the video",
            "Takes no space at all. Off: a slim line below the video instead.",
            s.zFeedOverlay
        ) { v -> Prefs.update { it.copy(zFeedOverlay = v) } }
        SliderRow("Zmanim text size", s.zFeedTextSp, 11..26, 1, { "$it" }) { v -> Prefs.update { it.copy(zFeedTextSp = v) } }
        SwitchRow("Dim times that passed, highlight the next one with a countdown", null, s.zDimPast) { v -> Prefs.update { it.copy(zDimPast = v) } }
        ChoiceRow("Zmanim card (for times set to \"Zmanim card\")", Placement.entries.map { it to it.label }, s.zPlacement) { v ->
            Prefs.update { it.copy(zPlacement = v) }
        }
    }

    SectionHeader("Other zmanim on screen", "Turn these off if the zmanim above already cover what you need.")
    SettingsCard {
        ChoiceRow("Shabbos & Yom Tov card (Hebcal candle lighting / havdalah)", Placement.entries.map { it to it.label }, s.zmanimPlacement) { v ->
            Prefs.update { it.copy(zmanimPlacement = v) }
        }
        SwitchRow(
            "Candle lighting & havdalah in the calendar's list",
            "The list of upcoming days under the month calendar.",
            s.monthListCandles
        ) { v -> Prefs.update { it.copy(monthListCandles = v) } }
    }

    SectionHeader("Which zmanim, and where", "Use the arrows to change the order.")
    SettingsCard {
        val day = st.day
        // Every key we know of: the standard list first, then any extra opinions today's source returned.
        val keys = (DailyZmanim.NAMES.keys + (day?.entries?.map { it.key } ?: emptyList()) + s.zFields.map { it.key }).distinct()
        val chosen = s.zFields.map { it.key }
        val ordered = chosen + keys.filter { it !in chosen }
        ordered.forEach { key ->
            val f = s.zFields.firstOrNull { it.key == key }
            val e = day?.entries?.firstOrNull { it.key == key }
            val idx = chosen.indexOf(key)
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(DailyZmanim.label(key, hebrew, e), color = Palette.Text, fontSize = 15.sp)
                        Text(
                            if (e != null) full(e.time, s.use24h) else "not in today's data",
                            color = Palette.TextDim, fontSize = 12.sp
                        )
                    }
                    if (idx >= 0) {
                        TextButton(enabled = idx > 0, onClick = {
                            Prefs.update { st2 ->
                                val l = st2.zFields.toMutableList(); val i = l.indexOfFirst { it.key == key }
                                if (i > 0) { val x = l.removeAt(i); l.add(i - 1, x) }
                                st2.copy(zFields = l)
                            }
                        }) { Text("\u25B2") }
                        TextButton(enabled = idx < chosen.size - 1, onClick = {
                            Prefs.update { st2 ->
                                val l = st2.zFields.toMutableList(); val i = l.indexOfFirst { it.key == key }
                                if (i >= 0 && i < l.size - 1) { val x = l.removeAt(i); l.add(i + 1, x) }
                                st2.copy(zFields = l)
                            }
                        }) { Text("\u25BC") }
                    }
                }
                FlowRowSimple(ZSpot.entries.map { spot ->
                    @Composable {
                        val sel = (f?.spot ?: ZSpot.OFF) == spot
                        Text(
                            spot.label,
                            color = if (sel) Color(0xFF00131F) else Palette.Text, fontSize = 13.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) Palette.Accent else Palette.CardHi)
                                .clickable {
                                    Prefs.update { st2 ->
                                        val l = st2.zFields.toMutableList()
                                        val i = l.indexOfFirst { it.key == key }
                                        if (spot == ZSpot.OFF) {
                                            if (i >= 0) l.removeAt(i)
                                        } else if (i >= 0) {
                                            l[i] = l[i].copy(spot = spot)
                                        } else {
                                            l.add(ZField(key, spot))
                                        }
                                        st2.copy(zFields = l)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                })
            }
            ThinDivider()
        }
    }
}
