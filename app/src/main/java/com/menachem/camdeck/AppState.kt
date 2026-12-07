package com.menachem.camdeck

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-wide runtime state shared by the activity, the keep-alive service and receivers. */
object AppState {
    /** True between Activity.onStart and onStop. Camera sessions only stream while this is true. */
    val activityStarted = MutableStateFlow(false)

    /** Incremented on every onResume so settings screens can re-check permissions. */
    val resumeTick = MutableStateFlow(0)

    @Volatile var resumed = false
    @Volatile var lastLeftAt = 0L          // elapsedRealtime when the activity last paused
    @Volatile var suppressUntil = 0L       // auto-return and auto-pin are paused until this time

    fun suppressAutoReturn(ms: Long) {
        suppressUntil = SystemClock.elapsedRealtime() + ms
    }

    fun isSuppressed(): Boolean = SystemClock.elapsedRealtime() < suppressUntil
}
