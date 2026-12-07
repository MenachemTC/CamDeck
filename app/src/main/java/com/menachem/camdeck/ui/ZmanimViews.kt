@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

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
 * Row of zmanim directly under the camera. Times already passed are dimmed, the next one is
 * highlighted. Hebrew names are laid out right-to-left.
 */
@Composable
fun ZmanimUnderFeed(s: AppSettings, modifier: Modifier = Modifier, overlay: Boolean = false) {
    if (s.zFields.none { it.spot == ZSpot.UNDER_FEED }) return
    val st by DailyZmanim.state.collectAsState()
    val now = rememberNowMinute()
    val rows = zRows(s, st.day, ZSpot.UNDER_FEED)
    val next = rows.filter { it.time.isAfter(now) }.minByOrNull { it.time }
    val size = s.zFeedTextSp.coerceIn(11, 26)
    val note = staleNote(st.day, st.error)
    val dir = if (s.zNames == ZNames.HEBREW) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        Row(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (overlay) androidx.compose.ui.graphics.Color(0xB3000000) else Palette.Card)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (rows.isEmpty()) {
                Text(
                    when {
                        note.isNotBlank() -> note
                        st.loading -> "Loading zmanim\u2026"
                        else -> "Zmanim: set a ZIP in Settings \u2192 Zmanim"
                    },
                    color = if (note.isNotBlank()) Palette.Warn else Palette.TextDim, fontSize = (size - 2).sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            if (note.isNotBlank() && rows.isNotEmpty()) {
                Text(note, color = Palette.Warn, fontSize = (size - 3).sp, modifier = Modifier.padding(horizontal = 6.dp))
            }
            rows.forEach { r ->
                val isNext = r === next
                val past = s.zDimPast && !r.time.isAfter(now) && r.time.toLocalDate() == now.toLocalDate()
                Column(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isNext) Palette.Accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        r.label, fontSize = (size - 3).sp, maxLines = 1,
                        color = when { isNext -> Palette.Accent; past -> Palette.TextDim.copy(alpha = 0.6f); else -> Palette.TextDim }
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            fmt(r.time, s.use24h), fontSize = size.sp,
                            fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium,
                            color = when { isNext -> Palette.Accent; past -> Palette.TextDim; else -> Palette.Text }
                        )
                        if (!s.use24h) Text(" " + ampm(r.time), fontSize = (size - 6).coerceAtLeast(8).sp, color = Palette.TextDim)
                    }
                }
            }
        }
    }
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
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.zNames == ZNames.HEBREW) "\u05D6\u05DE\u05E0\u05D9\u05DD" else "Zmanim", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                st.day?.place?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Palette.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (rows.isEmpty()) {
                    Text(
                        if (s.zFields.none { it.spot == ZSpot.CARD }) "Choose zmanim for this card in Settings \u2192 Zmanim." else if (st.loading) "Loading\u2026" else "No data yet.",
                        color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }
                rows.forEach { r ->
                    val isNext = r === next
                    val past = s.zDimPast && !r.time.isAfter(now) && r.time.toLocalDate() == now.toLocalDate()
                    val c = when { isNext -> Palette.Accent; past -> Palette.TextDim; else -> Palette.Text }
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(r.label, color = c, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            full(r.time, s.use24h),
                            color = c, fontSize = 14.sp, fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            if (note.isNotBlank()) Text(note, color = Palette.Warn, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Zmanim placed in the clock bar. Draws nothing when none are. */
@Composable
fun ZmanimClockItems(s: AppSettings, modifier: Modifier = Modifier) {
    if (s.zFields.none { it.spot == ZSpot.CLOCK }) return
    val st by DailyZmanim.state.collectAsState()
    val rows = zRows(s, st.day, ZSpot.CLOCK)
    if (rows.isEmpty()) return
    val stale = st.day?.date != LocalDate.now()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        rows.forEach { r ->
            Text(r.label + " ", color = Palette.TextDim, fontSize = 13.sp)
            Text(
                full(r.time, s.use24h),
                color = if (stale) Palette.Warn else Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
    }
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
        SliderRow("Text size under the camera", s.zFeedTextSp, 11..26, 1, { "$it" }) { v -> Prefs.update { it.copy(zFeedTextSp = v) } }
        SwitchRow("Dim times that passed, highlight the next one", null, s.zDimPast) { v -> Prefs.update { it.copy(zDimPast = v) } }
        ChoiceRow("Zmanim card (for times set to \"Zmanim card\")", Placement.entries.map { it to it.label }, s.zPlacement) { v ->
            Prefs.update { it.copy(zPlacement = v) }
        }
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
                            color = if (sel) androidx.compose.ui.graphics.Color(0xFF00131F) else Palette.Text, fontSize = 13.sp,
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
