package com.menachem.camdeck.info

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.AutoBackup
import com.menachem.camdeck.data.CustomEvent
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.data.Repeat
import com.menachem.camdeck.util.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * Events added in CamDeck (by hand or from a scanned invitation).
 *
 * The list in CamDeck's settings is the master copy, so events show even if calendar access is
 * off. Each event is also written to a calendar on the tablet as a backup: by default a calendar
 * called "CamDeck" that lives only on this tablet, or any writable calendar picked in Settings.
 * A scanned invitation photo stays only in CamDeck's private files and is never copied there.
 *
 * Calendar writes run one at a time on a background thread, so the screen never waits for them and
 * two quick edits can't create two copies.
 */
object EventStore {
    const val RED = 0xFFE53935.toInt()
    private const val ACCOUNT = "CamDeck"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _status = MutableStateFlow("")
    /** Last backup result, shown in Settings. */
    val status: StateFlow<String> = _status

    fun canWrite(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Tablet-calendar event ids that are copies of CamDeck events (hidden from the phone list to avoid doubles). */
    fun mirroredIds(s: AppSettings = Prefs.current): Set<Long> = s.customEvents.map { it.phoneEventId }.filter { it > 0 }.toSet()

    // ------------------------------------------------------------ reading

    /** Every (day, event) between [from] and [to] inclusive, repeats expanded. */
    fun occurrences(s: AppSettings, from: LocalDate, to: LocalDate): List<Pair<LocalDate, CustomEvent>> {
        val out = mutableListOf<Pair<LocalDate, CustomEvent>>()
        var d = from
        var guard = 0
        while (!d.isAfter(to) && guard < 800) {
            s.customEvents.forEach { if (it.occursOn(d)) out += d to it }
            d = d.plusDays(1)
            guard++
        }
        return out
    }

    /** Same shape as tablet-calendar events, so every list can show both. All-day = UTC midnight, like Android. */
    fun toCalEvent(ev: CustomEvent, day: LocalDate): CalEvent {
        val zone = ZoneId.systemDefault()
        val st = ev.start
        return if (st == null) {
            val b = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            CalEvent(ev.title.ifBlank { "(No title)" }, b, b + 86_400_000L, true, RED, "CamDeck", ev.id)
        } else {
            val b = day.atTime(st).atZone(zone).toInstant().toEpochMilli()
            var e = ev.end?.let { day.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: (b + 3600_000L)
            if (e <= b) e = b + 3600_000L
            CalEvent(ev.title.ifBlank { "(No title)" }, b, e, false, RED, "CamDeck", ev.id)
        }
    }

    /**
     * Events to show in red next to the clock: the event's own day, plus [CustomEvent.daysBefore]
     * days ahead of it. Today's events stay up for the whole day; events that are over sort last.
     */
    fun clockItems(s: AppSettings, now: LocalDateTime = LocalDateTime.now()): List<Pair<LocalDate, CustomEvent>> {
        if (!s.eventsInClock) return emptyList()
        val today = now.toLocalDate()
        val maxAhead = (s.customEvents.filter { it.showInClock }.maxOfOrNull { it.daysBefore } ?: 0).coerceIn(0, 30)
        return occurrences(s, today, today.plusDays(maxAhead.toLong()))
            .filter { (day, ev) -> ev.showInClock && !day.isAfter(today.plusDays(ev.daysBefore.toLong())) }
            .sortedWith(compareBy({ isOver(it.first, it.second, now) }, { it.first }, { it.second.start }))
    }

    /** True once an event has ended (all-day events: once the day is over). */
    fun isOver(day: LocalDate, ev: CustomEvent, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val st = ev.start ?: return day.isBefore(now.toLocalDate())
        if (day.isBefore(now.toLocalDate())) return true
        if (day.isAfter(now.toLocalDate())) return false
        return now.toLocalTime().isAfter(ev.end ?: st.plusHours(1))
    }

    // ------------------------------------------------------------ writing

    /** Saves [ev] in CamDeck at once, then backs it up to the tablet calendar in the background. */
    fun save(context: Context, ev: CustomEvent) {
        Prefs.update { st ->
            val list = if (st.customEvents.any { it.id == ev.id }) st.customEvents.map { if (it.id == ev.id) ev else it }
            else st.customEvents + ev
            st.copy(customEvents = list)
        }
        val app = context.applicationContext
        scope.launch { mutex.withLock { mirror(app, ev.id) } }
    }

    fun delete(context: Context, ev: CustomEvent) {
        Prefs.update { st -> st.copy(customEvents = st.customEvents.filterNot { it.id == ev.id }) }
        // The scanned invitation photo lives only in the app's private files: remove it with the event.
        if (ev.imagePath.isNotBlank()) {
            try { java.io.File(ev.imagePath).delete() } catch (_: Exception) {}
        }
        val app = context.applicationContext
        val phoneId = ev.phoneEventId
        if (phoneId > 0) scope.launch {
            mutex.withLock {
                if (canWrite(app)) try {
                    app.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, phoneId), null, null)
                } catch (e: Exception) {
                    EventLog.log("Events", "Could not remove backup copy: ${e.message}")
                }
            }
        }
    }

    /** Backs up every event that has no copy yet (after calendar access is granted or the target changes). */
    fun backupAll(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                if (force) Prefs.update { st -> st.copy(customEvents = st.customEvents.map { it.copy(phoneEventId = -1L) }) }
                Prefs.current.customEvents.forEach { if (it.phoneEventId <= 0) mirror(app, it.id) }
            }
        }
    }

    /**
     * Re-syncs every event to the calendar: updates existing copies, re-creates copies that were
     * deleted in the calendar app, and adds events saved while calendar access was off. Run once a
     * day by [AutoBackup], when the sync switch is turned on, and from "Sync now".
     */
    fun syncAll(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val ids = Prefs.current.customEvents.map { it.id }
                ids.forEach { mirror(app, it) }
                if (ids.isNotEmpty()) EventLog.log("Events", "Synced ${ids.size} event(s) to the calendar")
            }
        }
    }

    /** Calendars on the tablet that CamDeck may write to. */
    fun writableCalendars(context: Context): List<CalInfo> {
        if (!canWrite(context)) return emptyList()
        val out = mutableListOf<CalInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf("_id", "calendar_displayName", "account_name", "calendar_color", "calendar_access_level"),
                null, null, "calendar_displayName ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(4) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        out += CalInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: "", c.getInt(3))
                    }
                }
            }
        } catch (e: Exception) {
            EventLog.log("Events", "Could not list calendars: ${e.message}")
        }
        return out
    }

    private fun mirror(context: Context, id: String) {
        val ev = Prefs.current.customEvents.firstOrNull { it.id == id } ?: return
        if (!AutoBackup.calendarSyncOn()) {
            _status.value = "Calendar sync is off (switch below)."
            return
        }
        if (!canWrite(context)) {
            _status.value = "Not backed up yet: allow calendar access in Settings \u2192 Calendar & events."
            return
        }
        try {
            val calId = targetCalendar(context)
            if (calId == null) {
                _status.value = "Backup failed: no calendar to write to."
                return
            }
            val v = values(ev, calId)
            var phoneId = ev.phoneEventId
            var updated = 0
            if (phoneId > 0) {
                // A copy deleted in the calendar app makes update() return 0, so it's re-created below.
                updated = context.contentResolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, phoneId), v, null, null)
            }
            if (updated == 0) {
                val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)
                phoneId = if (uri != null) ContentUris.parseId(uri) else -1L
            }
            if (phoneId != ev.phoneEventId) {
                Prefs.update { st -> st.copy(customEvents = st.customEvents.map { if (it.id == id) it.copy(phoneEventId = phoneId) else it }) }
            }
            _status.value = if (phoneId > 0) "Backed up to the tablet calendar." else "Backup failed."
        } catch (e: Exception) {
            _status.value = "Backup failed: ${e.message}"
            EventLog.log("Events", "Backup of \"${ev.title}\" failed: ${e.message}")
        }
    }

    private fun values(ev: CustomEvent, calId: Long): ContentValues {
        val v = ContentValues()
        v.put(CalendarContract.Events.CALENDAR_ID, calId)
        v.put(CalendarContract.Events.TITLE, ev.title.ifBlank { "(No title)" })
        v.put(CalendarContract.Events.DESCRIPTION, ev.notes)
        v.put(CalendarContract.Events.EVENT_LOCATION, ev.location)
        val rrule = when (ev.repeat) {
            Repeat.NONE -> null
            Repeat.WEEKLY -> "FREQ=WEEKLY"
            Repeat.YEARLY -> "FREQ=YEARLY"
        }
        val start: Long
        val lengthMs: Long
        val st = ev.start
        if (st == null) {
            start = ev.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            lengthMs = 86_400_000L
            v.put(CalendarContract.Events.ALL_DAY, 1)
            v.put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
        } else {
            val zone = ZoneId.systemDefault()
            start = ev.date.atTime(st).atZone(zone).toInstant().toEpochMilli()
            val end = ev.end?.let { ev.date.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: (start + 3600_000L)
            lengthMs = if (end > start) end - start else 3600_000L
            v.put(CalendarContract.Events.ALL_DAY, 0)
            v.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        v.put(CalendarContract.Events.DTSTART, start)
        if (rrule == null) {
            v.put(CalendarContract.Events.DTEND, start + lengthMs)
            v.putNull(CalendarContract.Events.RRULE)
            v.putNull(CalendarContract.Events.DURATION)
        } else {
            // Repeating events use a duration instead of an end time.
            v.put(CalendarContract.Events.RRULE, rrule)
            v.put(CalendarContract.Events.DURATION, if (st == null) "P1D" else "P${lengthMs / 1000}S")
            v.putNull(CalendarContract.Events.DTEND)
        }
        return v
    }

    /** The chosen calendar if it still exists, else CamDeck's own calendar (created on first use). */
    private fun targetCalendar(context: Context): Long? {
        val chosen = Prefs.current.eventsCalendarId
        if (chosen > 0 && writableCalendars(context).any { it.id == chosen }) return chosen
        var existing: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, arrayOf("_id"),
            "account_name = ? AND account_type = ?", arrayOf(ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL), null
        )?.use { c -> if (c.moveToFirst()) existing = c.getLong(0) }
        if (existing != null) return existing
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val v = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, "camdeck")
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "CamDeck")
            put(CalendarContract.Calendars.CALENDAR_COLOR, RED)
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
        }
        val created = context.contentResolver.insert(uri, v) ?: return null
        EventLog.log("Events", "Created the CamDeck calendar on this tablet")
        return ContentUris.parseId(created)
    }
}
