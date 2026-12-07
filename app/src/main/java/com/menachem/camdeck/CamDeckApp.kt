package com.menachem.camdeck

import android.app.Application
import android.util.Log
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.kiosk.Notifications
import com.menachem.camdeck.kiosk.Watchdog
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetworkMonitor

class CamDeckApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        Prefs.init(this)
        NetworkMonitor.init(this)
        Notifications.ensureChannel(this)
        installCrashHandler()
        Watchdog.schedulePeriodic(this)
        EventLog.log("App", "Process started (v${BuildConfig.VERSION_NAME})")
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                EventLog.log(
                    "CRASH",
                    "${error.javaClass.simpleName}: ${error.message}\n" +
                        Log.getStackTraceString(error).take(1500)
                )
                // Bring the display back a few seconds after the process dies.
                Watchdog.scheduleRelaunch(this, 3_000L)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
