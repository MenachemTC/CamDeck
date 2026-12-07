@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.MzField
import com.menachem.camdeck.data.MzSpot
import com.menachem.camdeck.data.Placement
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.info.MyZmanimRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class MzRow(val field: MzField, val text: String, val time: LocalDateTime?)

private fun mzRows(settings: AppSettings, day: MyZmanimRepository.Day?, spots: Set<MzSpot>): List<MzRow> {
    if (day == null) return emptyList()
    return settings.mzFields.filter { it.spot in spots }.mapNotNull { f ->
        val v = day.values[f.path] ?: return@mapNotNull null
        var text = MyZmanimRepository.format(v, settings.use24h, settings.mzShowSeconds)
        if (text.isBlank()) return@mapNotNull null          // "not today" placeholder
        val t = v.time
        if (t != null && t.toLocalTime() != java.time.LocalTime.MIDNIGHT && t.toLocalDate() != day.date) {
            text = t.format(DateTimeFormatter.ofPattern("EEE ", Locale.US)) + text
        }
        MzRow(f, text, t)
    }
}

/** Minute ticker so "next zman" highlighting and dimming move along without a refresh. */
@Composable
private fun rememberNowMinute(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = LocalDateTime.now()
        }
    }
    return now
}

/** The MyZmanim card: the values the user picked, in the user's order and with the user's labels. */
@Composable
fun MyZmanimCard(settings: AppSettings, modifier: Modifier = Modifier) {
    val st by MyZmanimRepository.state.collectAsState()
    val now = rememberNowMinute()
    val day = st.day
    val rows = mzRows(settings, day, setOf(MzSpot.CARD, MzSpot.BOTH))
    val next = rows.filter { it.time != null && it.time.isAfter(now) }.minByOrNull { it.time!! }

    Column(
        modifier
            .background(Palette.Card, RoundedCornerShape(18.dp))
            .border(1.dp, Palette.Stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(settings.mzTitle, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val place = settings.mzLocationName.ifBlank { day?.placeName ?: "" }
            if (place.isNotBlank()) {
                Text(place, color = Palette.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.padding(top = 6.dp))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            when {
                !settings.mzConfigured -> Text("Set up MyZmanim in Settings \u2192 MyZmanim.", color = Palette.TextDim, fontSize = 14.sp)
                settings.mzFields.none { it.spot != MzSpot.CLOCK } ->
                    Text("Pick which values to show in Settings \u2192 MyZmanim.", color = Palette.TextDim, fontSize = 14.sp)
                day == null && st.loading -> Text("Loading\u2026", color = Palette.TextDim, fontSize = 14.sp)
                day == null -> Text("No data yet.", color = Palette.TextDim, fontSize = 14.sp)
                else -> rows.forEach { r ->
                    val isNext = r === next
                    val past = settings.mzDimPast && r.time != null && !r.time.isAfter(now) && r.time.toLocalDate() == now.toLocalDate()
                    val color = when {
                        isNext -> Palette.Accent
                        past -> Palette.TextDim
                        else -> Palette.Text
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            r.field.label, color = color, fontSize = 15.sp,
                            fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(r.text, color = color, fontSize = 15.sp, fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
        // Staleness is shown, never hidden: an old day or a failed refresh is spelled out.
        val today = LocalDate.now()
        val footer = when {
            day != null && day.date != today ->
                "\u26A0 Showing ${day.date.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))} \u2014 not updated today" +
                    if (st.error.isNotBlank()) " (${st.error})" else ""
            st.error.isNotBlank() && settings.mzConfigured -> "\u26A0 Couldn't update: ${st.error}"
            else -> ""
        }
        if (footer.isNotBlank()) {
            Text(footer, color = Palette.Warn, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 3)
        }
    }
}

/** Values the user placed in the clock bar, e.g. "Shkiah 4:28 PM". Draws nothing when none. */
@Composable
fun MyZmanimClockItems(settings: AppSettings, modifier: Modifier = Modifier) {
    if (!settings.mzConfigured || settings.mzFields.none { it.spot != MzSpot.CARD }) return
    val st by MyZmanimRepository.state.collectAsState()
    val today = LocalDate.now()
    val day = st.day
    val rows = mzRows(settings, day, setOf(MzSpot.CLOCK, MzSpot.BOTH))
    if (rows.isEmpty()) return
    val stale = day != null && day.date != today
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        rows.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.field.label + " ", color = Palette.TextDim, fontSize = 14.sp)
                Text(r.text, color = if (stale) Palette.Warn else Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Settings section for MyZmanim. Every edit goes through Prefs.update so a slow network call
 * finishing later can't overwrite changes made in the meantime.
 */
@Composable
fun MyZmanimSettings(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mz by MyZmanimRepository.state.collectAsState()
    var zip by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }

    SectionHeader("MyZmanim", "Zmanim from your MyZmanim developer account. Pick any value and where it shows.")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Uses your own MyZmanim developer API account (User + Key from the MyZmanim API dashboard). " +
                "The key stays on this tablet and is sent only to MyZmanim.",
            color = Palette.TextDim, fontSize = 13.sp
        )
        OutlinedTextField(
            value = settings.mzUser, onValueChange = { Prefs.update { st -> st.copy(mzUser = it.trim()) } },
            label = { Text("API User") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = settings.mzKey, onValueChange = { Prefs.update { st -> st.copy(mzKey = it.trim()) } },
            label = { Text("API Key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation()
        )

        Text("Location", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = zip, onValueChange = { zip = it }, label = { Text("ZIP / postal code") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = Modifier.weight(1f)
            )
            Button(enabled = !busy && zip.isNotBlank() && settings.mzUser.isNotBlank() && settings.mzKey.isNotBlank(), onClick = {
                busy = true; note = "Searching\u2026"
                scope.launch {
                    note = try {
                        val loc = MyZmanimRepository.searchPostal(settings.mzUser, settings.mzKey, zip)
                        Prefs.update { st -> st.copy(mzLocationId = loc.id, mzLocationName = loc.name) }
                        "Found ${loc.name.ifBlank { "location" }} (ID ${loc.id})"
                    } catch (e: Exception) {
                        "Search failed: ${e.message}"
                    }
                    busy = false
                }
            }) { Text("Find") }
        }
        val lat = settings.weatherLat
        val lon = settings.weatherLon
        OutlinedButton(
            enabled = !busy && lat != null && lon != null && settings.mzUser.isNotBlank() && settings.mzKey.isNotBlank(),
            onClick = {
                if (lat == null || lon == null) return@OutlinedButton
                busy = true; note = "Searching\u2026"
                scope.launch {
                    note = try {
                        val loc = MyZmanimRepository.searchGps(settings.mzUser, settings.mzKey, lat, lon)
                        Prefs.update { st -> st.copy(mzLocationId = loc.id, mzLocationName = loc.name) }
                        "Found ${loc.name.ifBlank { "location" }} (ID ${loc.id})"
                    } catch (e: Exception) {
                        "Search failed: ${e.message}"
                    }
                    busy = false
                }
            }
        ) { Text("Use the weather location (${settings.weatherPlace.substringBefore(',')})") }
        OutlinedTextField(
            value = settings.mzLocationId, onValueChange = { Prefs.update { st -> st.copy(mzLocationId = it.trim()) } },
            label = { Text("Location ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("For a street address or shul, get the ID in the MyZmanim app: map pin \u2192 Address or Shul \u2192 tap the address.") }
        )
        OutlinedTextField(
            value = settings.mzLocationName, onValueChange = { Prefs.update { st -> st.copy(mzLocationName = it) } },
            label = { Text("Location name shown on the card (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )

        Text("Card", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Where the card goes", color = Palette.TextDim, fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Placement.values().forEach { p ->
                FilterChip(selected = settings.mzPlacement == p, onClick = { Prefs.update { st -> st.copy(mzPlacement = p) } }, label = { Text(p.label) })
            }
        }
        OutlinedTextField(
            value = settings.mzTitle, onValueChange = { Prefs.update { st -> st.copy(mzTitle = it) } },
            label = { Text("Card title") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Show seconds", color = Palette.Text, modifier = Modifier.weight(1f))
            Switch(checked = settings.mzShowSeconds, onCheckedChange = { Prefs.update { st -> st.copy(mzShowSeconds = it) } })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Dim times that already passed; highlight the next one", color = Palette.Text, modifier = Modifier.weight(1f))
            Switch(checked = settings.mzDimPast, onCheckedChange = { Prefs.update { st -> st.copy(mzDimPast = it) } })
        }

        Text("Values to show", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Button(enabled = !busy && settings.mzConfigured, onClick = {
            busy = true; note = "Loading today's data\u2026"
            scope.launch {
                val ok = MyZmanimRepository.refresh(context, Prefs.current)
                note = if (ok) "Loaded. Tick the values you want below." else "Load failed: ${MyZmanimRepository.state.value.error}"
                busy = false
            }
        }) { Text(if (mz.day == null) "Load available values" else "Reload values") }
        if (note.isNotBlank()) Text(note, color = Palette.TextDim, fontSize = 13.sp)

        // Chosen values first, in display order, with label / spot / order controls.
        settings.mzFields.forEachIndexed { i, f ->
            val v = mz.day?.values?.get(f.path)
            Column(
                Modifier.fillMaxWidth()
                    .background(Palette.Card, RoundedCornerShape(12.dp))
                    .border(1.dp, Palette.Stroke, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = true, onCheckedChange = {
                        Prefs.update { st -> st.copy(mzFields = st.mzFields.filterIndexed { j, _ -> j != i }) }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(f.path, color = Palette.TextDim, fontSize = 12.sp)
                        Text(
                            if (v == null) "(not in today's data)" else MyZmanimRepository.format(v, settings.use24h, settings.mzShowSeconds).ifBlank { "(not today)" },
                            color = Palette.Text, fontSize = 14.sp
                        )
                    }
                    TextButton(enabled = i > 0, onClick = {
                        val l = settings.mzFields.toMutableList(); val x = l.removeAt(i); l.add(i - 1, x)
                        Prefs.update { st -> st.copy(mzFields = l) }
                    }) { Text("\u25B2") }
                    TextButton(enabled = i < settings.mzFields.size - 1, onClick = {
                        val l = settings.mzFields.toMutableList(); val x = l.removeAt(i); l.add(i + 1, x)
                        Prefs.update { st -> st.copy(mzFields = l) }
                    }) { Text("\u25BC") }
                }
                OutlinedTextField(
                    value = f.label, onValueChange = { nl ->
                        Prefs.update { st -> st.copy(mzFields = st.mzFields.mapIndexed { j, x -> if (j == i) x.copy(label = nl) else x }) }
                    },
                    label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MzSpot.values().forEach { sp ->
                        FilterChip(selected = f.spot == sp, onClick = {
                            Prefs.update { st -> st.copy(mzFields = st.mzFields.mapIndexed { j, x -> if (j == i) x.copy(spot = sp) else x }) }
                        }, label = { Text(sp.label) })
                    }
                }
            }
        }

        // Everything else MyZmanim returned today, to pick from.
        val day = mz.day
        if (day != null) {
            OutlinedTextField(
                value = filter, onValueChange = { filter = it }, label = { Text("Filter (e.g. Shema, Sunset, Candle)") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            val chosen = settings.mzFields.map { it.path }.toSet()
            day.values.entries
                .filter { it.key !in chosen }
                .filter { filter.isBlank() || it.key.contains(filter.trim(), ignoreCase = true) }
                .forEach { (path, v) ->
                    val shown = MyZmanimRepository.format(v, settings.use24h, settings.mzShowSeconds)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = false, onCheckedChange = {
                            Prefs.update { st -> st.copy(mzFields = st.mzFields + MzField(path, MyZmanimRepository.defaultLabel(path))) }
                        })
                        Text(path, color = Palette.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Box(Modifier.padding(start = 8.dp)) {
                            Text(shown.ifBlank { "(not today)" }, color = Palette.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
        }
    }
}
