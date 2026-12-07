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

data class CalEvent(
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int,
    val calendarName: String,
)

data class CalInfo(val id: Long, val name: String, val account: String, val color: Int)

/** Reads upcoming events from the tablet's calendar provider (Samsung Calendar, Google, etc.). Read-only. */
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
                    // Hide events that already finished (all-day events end at UTC midnight).
                    if (ev.allDay || ev.end > now) out += ev
                }
            }
        } catch (e: Exception) {
            EventLog.log("Calendar", "Query failed: ${e.message}")
        }
        _events.value = out.take(40)
    }
}
