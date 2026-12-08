package com.menachem.camdeck.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.menachem.camdeck.BuildConfig
import com.menachem.camdeck.info.EventStore
import com.menachem.camdeck.util.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * Two automatic safety nets, each with its own on/off switch (both on by default):
 *
 *  - FILE BACKUP: a copy of all settings and events is written to the tablet's own storage, in
 *    Download/CamDeck/CamDeck-backup-YYYY-MM-DD.json, separate from the app. It survives
 *    uninstalling or clearing CamDeck, can be copied to a PC over USB, and can be restored with
 *    Settings → Backup → Restore from a backup file. One file per day; the newest 7 are kept.
 *    Checked every 15 minutes and written only when something changed (or once a new day starts).
 *    API keys and the GitHub token are left out, exactly like the manual export.
 *
 *  - CALENDAR SYNC: CamDeck's own events are copied to the tablet calendar picked in
 *    Settings → Calendar & events (a Google calendar there means they also reach Google online).
 *    Every save already updates its copy; on top of that, once a day (and when the switch is
 *    turned on) every event is re-synced, which re-creates copies that were deleted elsewhere and
 *    catches events saved while calendar access was off. When the switch is off, nothing is
 *    written to the calendar.
 *
 * The switches live in CamDeck's private cache (not in AppSettings), so they're not part of the
 * exported settings.
 */
object AutoBackup {
    private const val FOLDER = "CamDeck"
    private const val PREFIX = "CamDeck-backup-"
    private const val KEEP = 7
    private const val CHECK_MS = 15 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var started = false

    private val _tick = MutableStateFlow(0)
    /** Changes whenever a switch or the last-backup line changes, so Settings can redraw. */
    val tick: StateFlow<Int> = _tick

    fun fileBackupOn(): Boolean = Prefs.getCache("autobackup_on") != "0"
    fun calendarSyncOn(): Boolean = Prefs.getCache("calsync_on") != "0"

    fun setFileBackup(context: Context, on: Boolean) {
        Prefs.putCache("autobackup_on", if (on) "1" else "0")
        _tick.value++
        if (on) scope.launch { backupNow(context.applicationContext, force = true) }
    }

    fun setCalendarSync(context: Context, on: Boolean) {
        Prefs.putCache("calsync_on", if (on) "1" else "0")
        _tick.value++
        EventLog.log("Backup", "Calendar sync turned ${if (on) "on" else "off"}")
        if (on) EventStore.syncAll(context.applicationContext)
    }

    /** "CamDeck-backup-2026-12-08.json · Dec 8, 4:31 AM", or "" when none was written yet. */
    fun lastLine(): String = Prefs.getCache("autobackup_last").orEmpty()
    fun lastError(): String = Prefs.getCache("autobackup_err").orEmpty()

    /** Starts the background checks; safe to call more than once. */
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            delay(60_000) // let the app settle after start-up
            while (true) {
                try {
                    if (fileBackupOn()) backupNow(app, force = false)
                    val today = LocalDate.now().toString()
                    if (calendarSyncOn() && EventStore.canWrite(app) && Prefs.getCache("calsync_day") != today) {
                        Prefs.putCache("calsync_day", today)
                        EventStore.syncAll(app)
                    }
                } catch (e: Exception) {
                    EventLog.log("Backup", "Background check failed: ${e.message ?: e.javaClass.simpleName}")
                }
                delay(CHECK_MS)
            }
        }
    }

    // ------------------------------------------------------------ file backup

    private fun backupJson(): String {
        val s = Prefs.current.copy(widgets = emptyList(), updateToken = "", googleWeatherKey = "", visionKey = "")
        return JSONObject()
            .put("app", "CamDeck")
            .put("version", BuildConfig.VERSION_NAME)
            .put("createdAt", System.currentTimeMillis())
            .put("settings", s.toJson())
            .toString(2)
    }

    /**
     * Writes today's backup file. With [force] = false it skips when nothing changed since the last
     * backup today. Returns the file name, or throws with a readable message.
     */
    suspend fun backupNow(context: Context, force: Boolean = true): String = lock.withLock {
        val settingsOnly = Prefs.current.copy(widgets = emptyList(), updateToken = "", googleWeatherKey = "", visionKey = "")
            .toJson().toString()
        val hash = settingsOnly.hashCode().toString()
        val today = LocalDate.now().toString()
        val name = "$PREFIX$today.json"
        if (!force && Prefs.getCache("autobackup_hash") == hash && Prefs.getCache("autobackup_day") == today) return@withLock name
        try {
            val bytes = backupJson().toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= 29) writeDownloads(context, name, bytes) else writeAppFolder(context, name, bytes)
            Prefs.putCache("autobackup_hash", hash)
            Prefs.putCache("autobackup_day", today)
            val at = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US).format(java.util.Date())
            Prefs.putCache("autobackup_last", "Download/$FOLDER/$name \u00B7 $at")
            Prefs.putCache("autobackup_err", "")
            EventLog.log("Backup", "Saved $name (${bytes.size / 1024} KB)")
            _tick.value++
            name
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Prefs.putCache("autobackup_err", msg)
            EventLog.log("Backup", "Backup file failed: $msg")
            _tick.value++
            throw IOException(msg)
        }
    }

    /** Android 10+: Download/CamDeck via MediaStore. No storage permission needed for the app's own files. */
    @RequiresApi(29)
    private fun writeDownloads(context: Context, name: String, bytes: ByteArray) {
        val resolver = context.contentResolver
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val rel = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "/"
        val existing: Uri? = resolver.query(
            coll, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
            arrayOf(rel, name), null
        )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(coll, c.getLong(0)) else null }
        if (existing != null) {
            resolver.openOutputStream(existing, "wt")?.use { it.write(bytes) } ?: throw IOException("Couldn't open $name")
        } else {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(coll, v) ?: throw IOException("Couldn't create $name in Download/$FOLDER")
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("Couldn't open $name")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        // Keep the newest few.
        val old = mutableListOf<Uri>()
        resolver.query(
            coll, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(rel),
            "${MediaStore.MediaColumns.DISPLAY_NAME} DESC"
        )?.use { c ->
            var n = 0
            while (c.moveToNext()) {
                if (!(c.getString(1) ?: "").startsWith(PREFIX)) continue
                n++
                if (n > KEEP) old += ContentUris.withAppendedId(coll, c.getLong(0))
            }
        }
        old.forEach { try { resolver.delete(it, null, null) } catch (_: Exception) {} }
    }

    /** Older Android: the app's folder on shared storage (Android/data/…/files/CamDeck). */
    private fun writeAppFolder(context: Context, name: String, bytes: ByteArray) {
        val dir = File(context.getExternalFilesDir(null), FOLDER).apply { mkdirs() }
        File(dir, name).writeBytes(bytes)
        dir.listFiles { f -> f.name.startsWith(PREFIX) }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
    }

    // ------------------------------------------------------------ restore

    /**
     * Restores settings and events from a backup file (or a manual export). API keys, the GitHub
     * token and widgets on this tablet are kept. Returns a short summary.
     */
    fun restore(context: Context, uri: Uri): String {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IOException("Couldn't open the file")
        val root = JSONObject(text)
        val obj = root.optJSONObject("settings") ?: root
        val parsed = AppSettings.fromJson(obj)
        Prefs.update { cur ->
            parsed.copy(
                widgets = cur.widgets, updateToken = cur.updateToken,
                googleWeatherKey = cur.googleWeatherKey, visionKey = cur.visionKey
            )
        }
        EventLog.log("Backup", "Restored from a backup file: ${parsed.cameras.size} camera(s), ${parsed.customEvents.size} event(s)")
        if (calendarSyncOn()) EventStore.backupAll(context.applicationContext, force = true)
        return "Restored ${parsed.cameras.size} camera(s) and ${parsed.customEvents.size} event(s)."
    }
}
