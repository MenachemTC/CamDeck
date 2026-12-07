package com.menachem.camdeck.player

import android.view.View

/** Thin wrapper so the reconnect logic does not care which open-source engine draws the video. */
interface StreamPlayer {
    val view: View
    var listener: Listener?

    fun play(url: String)
    fun stop()
    fun release()

    /**
     * A number that changes whenever new data or frames arrive. The watchdog compares it between
     * checks, like the Pi script compared bytes_received.
     */
    fun progressMarker(): Long

    interface Listener {
        fun onPlaying()
        fun onFirstFrame()
        fun onError(message: String)
        fun onEnded()
    }
}

/** Runs [block] once the view is attached to a window (the video surface needs a window). */
internal fun View.whenAttached(block: () -> Unit) {
    if (isAttachedToWindow) {
        block()
        return
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            block()
        }

        override fun onViewDetachedFromWindow(v: View) {}
    })
}
