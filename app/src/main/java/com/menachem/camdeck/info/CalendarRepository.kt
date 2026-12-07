package com.menachem.camdeck.info

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.util.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

data class CalEvent(
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int,
    val calendarName: String,
)

data class CalInfo(val id: Long, val name: String, val account: String, val color: Int)

/** Reads events from the tablet's calendar provider (Samsung Calendar, Google, etc.). Read-only. */
object CalendarRepository {
    private val _events = MutableStateFlow<List<CalEvent>>(emptyList())
    val events: StateFlow<List<CalEvent>> = _events

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun calendars(context: Context): List<CalInfo> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext emptyList()
        val out = mutableListOf<CalInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf("_id", "calendar_displayName", "account_name", "calendar_color"),
                null, null, "calendar_displayName ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out += CalInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: "", c.getInt(3))
                }
            }
        } catch (e: Exception) {
            EventLog.log("Calendar", "Could not list calendars: ${e.message}")
        }
        out
    }

    suspend fun refresh(context: Context, s: AppSettings) = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) {
            _events.value = emptyList()
            return@withContext
        }
        val now = System.currentTimeMillis()
        val start = now - 12L * 3600_000L
        val end = now + s.calendarDays.coerceIn(1, 31) * 86_400_000L
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, start)
        ContentUris.appendId(builder, end)
        val out = mutableListOf<CalEvent>()
        try {
            context.contentResolver.query(
                builder.build(),
                arrayOf("title", "begin", "end", "allDay", "displayColor", "calendar_id", "calendar_displayName"),
                null, null, "begin ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val calId = c.getLong(5)
                    if (s.calendarIds.isNotEmpty() && calId !in s.calendarIds) continue
                    val ev = CalEvent(
                        title = c.getString(0)?.takeIf { it.isNotBlank() } ?: "(No title)",
                        begin = c.getLong(1),
                        end = c.getLong(2),
                        allDay = c.getInt(3) == 1,
                        color = c.getInt(4),
                        calendarName = c.getString(6) ?: "",
                    )
                    if (ev.allDay || ev.end > now) out += ev
                }
            }
        } catch (e: Exception) {
            EventLog.log("Calendar", "Query failed: ${e.message}")
        }
        _events.value = out.take(40)
    }

    /** Days in a month that have at least one event (for dots on the month grid). */
    suspend fun eventDays(context: Context, ym: YearMonth, ids: Set<Long>): Set<LocalDate> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext emptySet<LocalDate>()
        val zone = ZoneId.systemDefault()
        val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = ym.atEndOfMonth().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, start)
        ContentUris.appendId(builder, end)
        val out = mutableSetOf<LocalDate>()
        try {
            context.contentResolver.query(
                builder.build(), arrayOf("begin", "allDay", "calendar_id"), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (ids.isNotEmpty() && c.getLong(2) !in ids) continue
                    val instant = Instant.ofEpochMilli(c.getLong(0))
                    out += if (c.getInt(1) == 1) instant.atZone(ZoneOffset.UTC).toLocalDate() else instant.atZone(zone).toLocalDate()
                }
            }
        } catch (e: Exception) {
            EventLog.log("Calendar", "Month query failed: ${e.message}")
        }
        out
    }

    /**
     * Every event in a month, grouped by day, for the big calendar view. Multi-day events are
     * listed on each day they cover. All-day events are stored in UTC by Android, so their dates
     * are read in UTC (otherwise they can land on the previous day in New York).
     */
    suspend fun monthEvents(context: Context, ym: YearMonth, ids: Set<Long>): Map<LocalDate, List<CalEvent>> = withContext(Dispatchers.IO) {
        val out = mutableMapOf<LocalDate, MutableList<CalEvent>>()
        if (!hasPermission(context)) return@withContext emptyMap<LocalDate, List<CalEvent>>()
        val zone = ZoneId.systemDefault()
        val first = ym.atDay(1)
        val last = ym.atEndOfMonth()
        val start = first.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = last.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, start)
        ContentUris.appendId(builder, end)
        try {
            context.contentResolver.query(
                builder.build(),
                arrayOf("title", "begin", "end", "allDay", "displayColor", "calendar_id", "calendar_displayName"),
                null, null, "begin ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    if (ids.isNotEmpty() && c.getLong(5) !in ids) continue
                    val ev = CalEvent(
                        title = c.getString(0)?.takeIf { it.isNotBlank() } ?: "(No title)",
                        begin = c.getLong(1),
                        end = c.getLong(2),
                        allDay = c.getInt(3) == 1,
                        color = c.getInt(4),
                        calendarName = c.getString(6) ?: "",
                    )
                    val z = if (ev.allDay) ZoneOffset.UTC else zone
                    val d0 = Instant.ofEpochMilli(ev.begin).atZone(z).toLocalDate()
                    var d1 = Instant.ofEpochMilli((ev.end - 1).coerceAtLeast(ev.begin)).atZone(z).toLocalDate()
                    if (d1.isBefore(d0)) d1 = d0
                    var d = d0
                    var guard = 0
                    while (!d.isAfter(d1) && guard < 40) {
                        if (!d.isBefore(first) && !d.isAfter(last)) out.getOrPut(d) { mutableListOf() }.add(ev)
                        d = d.plusDays(1)
                        guard++
                    }
                }
            }
        } catch (e: Exception) {
            EventLog.log("Calendar", "Month events query failed: ${e.message}")
        }
        out.mapValues { it.value.toList() }
    }
}
