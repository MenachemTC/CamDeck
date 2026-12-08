@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.menachem.camdeck.AppState
import com.menachem.camdeck.data.CustomEvent
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.data.Repeat
import com.menachem.camdeck.info.EventStore
import com.menachem.camdeck.info.HebrewDate
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Add or edit an event. Saved in CamDeck right away and backed up to the tablet calendar in the
 * background. [initial] = null for a new event on [day]. New events start as all-day; turn
 * "All day" off to pick times.
 */
@Composable
fun EventEditorDialog(initial: CustomEvent?, day: LocalDate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val s = Prefs.current
    var e by remember { mutableStateOf(initial ?: CustomEvent(date = day)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = initial == null
    val timeFmt = DateTimeFormatter.ofPattern(if (s.use24h) "HH:mm" else "h:mm a", Locale.US)

    ReturnWhenIdle(s.homeReturnSec, minSeconds = 120) { onDismiss() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .trackTouches()
                .width(520.dp)
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(18.dp)
        ) {
            Text(if (isNew) "Add event" else "Edit event", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    e.title, { e = e.copy(title = it); AppState.touch() },
                    label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        DatePickerDialog(context, { _, y, m, d -> e = e.copy(date = LocalDate.of(y, m + 1, d)) },
                            e.date.year, e.date.monthValue - 1, e.date.dayOfMonth).show()
                    }) { Text(e.date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault()))) }
                    val p = HebrewDate.partsOf(e.date)
                    Text(
                        if (s.hebrewDateHebrew) "${HebrewDate.letters(p.day)} ${p.monthHe}" else "${p.day} ${p.monthName}",
                        color = Palette.Accent, fontSize = 14.sp
                    )
                }
                SwitchRow("All day", null, e.start == null) { allDay ->
                    e = if (allDay) e.copy(start = null, end = null) else e.copy(start = LocalTime.of(9, 0), end = LocalTime.of(10, 0))
                }
                val st = e.start
                if (st != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("From", color = Palette.TextDim)
                        OutlinedButton(onClick = {
                            TimePickerDialog(context, { _, h, m ->
                                val ns = LocalTime.of(h, m)
                                // keep the same length when the start moves
                                val len = e.end?.let { Duration.between(st, it) } ?: Duration.ofHours(1)
                                e = e.copy(start = ns, end = ns.plus(if (len.isNegative || len.isZero) Duration.ofHours(1) else len))
                            }, st.hour, st.minute, s.use24h).show()
                        }) { Text(st.format(timeFmt)) }
                        Text("to", color = Palette.TextDim)
                        val en = e.end ?: st.plusHours(1)
                        OutlinedButton(onClick = {
                            TimePickerDialog(context, { _, h, m -> e = e.copy(end = LocalTime.of(h, m)) }, en.hour, en.minute, s.use24h).show()
                        }) { Text(en.format(timeFmt)) }
                    }
                }
                ChoiceRow("Repeats", Repeat.entries.map { it to it.label }, e.repeat) { v -> e = e.copy(repeat = v) }
                SwitchRow(
                    "Show in red next to the time",
                    "On the clock bar, beside the date. It never covers the zmanim; they share the space.",
                    e.showInClock
                ) { v -> e = e.copy(showInClock = v) }
                if (e.showInClock) {
                    SliderRow("Start showing it", e.daysBefore, 0..14, 1, { if (it == 0) "On the day" else "$it day${if (it == 1) "" else "s"} before" }) { v ->
                        e = e.copy(daysBefore = v)
                    }
                }
                OutlinedTextField(
                    e.notes, { e = e.copy(notes = it); AppState.touch() },
                    label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)
                )
                if (!EventStore.canWrite(context)) {
                    Hint("Saved in CamDeck. To also keep a backup copy in the tablet's calendar, allow calendar access in Settings \u2192 Calendar & events.")
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Palette.Bad) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(6.dp))
                Button(enabled = e.title.isNotBlank(), onClick = {
                    EventStore.save(context, e)
                    onDismiss()
                }) { Text("Save") }
            }
            if (confirmDelete) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Card).padding(10.dp)
                ) {
                    Text(
                        "Delete \"${e.title}\"" + if (e.repeat != Repeat.NONE) " and all its repeats?" else "?",
                        color = Palette.Text, fontSize = 15.sp
                    )
                    Text("The backup copy in the tablet calendar is removed too.", color = Palette.TextDim, fontSize = 12.sp)
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                        TextButton(onClick = {
                            initial?.let { EventStore.delete(context, it) }
                            onDismiss()
                        }) { Text("Delete", color = Palette.Bad) }
                    }
                }
            }
        }
    }
}
