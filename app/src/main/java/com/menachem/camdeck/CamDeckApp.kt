package com.menachem.camdeck

import android.app.Application
import android.util.Log
import com.menachem.camdeck.data.AutoBackup
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.kiosk.CrashGuard
import com.menachem.camdeck.kiosk.Notifications
import com.menachem.camdeck.kiosk.Watchdog
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetworkMonitor

class CamDeckApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        CrashGuard.init(this)
        installCrashHandler()
        Prefs.init(this)
        NetworkMonitor.init(this)
        Notifications.ensureChannel(this)
        Watchdog.schedulePeriodic(this)
        // Backup file in Download/CamDeck and daily calendar re-sync (each has a switch in Settings).
        AutoBackup.start(this)
        EventLog.log("App", "Process started (v${BuildConfig.VERSION_NAME})")
    }

    /**
     * Logs the crash, then reopens the display after a delay chosen by [CrashGuard]: 3 s normally,
     * longer (and in safe mode) when crashes keep repeating. Installed before settings are loaded,
     * so a crash caused by a bad stored setting is caught and counted too.
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val delay = CrashGuard.onCrash(error)
                EventLog.log(
                    "CRASH",
                    "${error.javaClass.simpleName}: ${error.message}\n" +
                        Log.getStackTraceString(error).take(1500)
                )
                EventLog.log("CRASH", "Reopening the display in ${delay / 1000}s" + if (delay > 3_000L) " (repeated crashes: safe mode)" else "")
                Watchdog.scheduleRelaunch(this, delay)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
