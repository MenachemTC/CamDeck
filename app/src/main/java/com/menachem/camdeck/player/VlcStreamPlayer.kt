package com.menachem.camdeck.player

import android.content.Context
import android.net.Uri
import android.view.View
import com.menachem.camdeck.data.CameraConfig
import com.menachem.camdeck.data.ScaleMode
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** libVLC engine: the same decoder the Raspberry Pi script used through cvlc. */
class VlcStreamPlayer(context: Context, private val cfg: CameraConfig) : StreamPlayer {
    private val libVlc: LibVLC
    private val mediaPlayer: MediaPlayer
    private val layout = VLCVideoLayout(context)
    private var currentMedia: Media? = null
    private var eventCounter = 0L
    private var viewsAttached = false
    private var released = false

    override var listener: StreamPlayer.Listener? = null
    override val view: View get() = layout

    init {
        val options = arrayListOf(
            "--drop-late-frames",
            "--skip-frames",
            // UniFi/4K keyframes are bigger than live555's default buffer ("frame too large" stalls)
            "--rtsp-frame-buffer-size=1000000",
        )
        if (cfg.tcp) options += "--rtsp-tcp"
        if (!cfg.audio) options += "--no-audio"
        libVlc = LibVLC(context.applicationContext, options)
        mediaPlayer = MediaPlayer(libVlc)
        mediaPlayer.setEventListener(object : MediaPlayer.EventListener {
            override fun onEvent(event: MediaPlayer.Event) {
                handleEvent(event)
            }
        })
    }

    private fun handleEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Playing -> listener?.onPlaying()
            MediaPlayer.Event.TimeChanged, MediaPlayer.Event.PositionChanged -> eventCounter++
            MediaPlayer.Event.Vout -> if (event.voutCount > 0) {
                eventCounter++
                listener?.onFirstFrame()
            }
            MediaPlayer.Event.EncounteredError -> listener?.onError("VLC could not open or decode the stream")
            MediaPlayer.Event.EndReached -> listener?.onEnded()
            else -> {}
        }
    }

    override fun play(url: String) {
        layout.whenAttached {
            if (released) return@whenAttached
            if (!viewsAttached) {
                mediaPlayer.attachViews(layout, null, false, false)
                viewsAttached = true
            }
            mediaPlayer.setVideoScale(
                if (cfg.scale == ScaleMode.FILL) MediaPlayer.ScaleType.SURFACE_FILL
                else MediaPlayer.ScaleType.SURFACE_BEST_FIT
            )
            val media = Media(libVlc, Uri.parse(url))
            media.setHWDecoderEnabled(true, false)
            media.addOption(":network-caching=${cfg.latencyMs}")
            if (cfg.tcp) media.addOption(":rtsp-tcp")
            if (!cfg.audio) media.addOption(":no-audio")
            mediaPlayer.setMedia(media)
            currentMedia?.release()
            currentMedia = media
            mediaPlayer.play()
        }
    }

    override fun stop() {
        if (released) return
        try { mediaPlayer.stop() } catch (_: Exception) {}
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        try {
            mediaPlayer.setEventListener(null)
            mediaPlayer.stop()
            if (viewsAttached) mediaPlayer.detachViews()
            mediaPlayer.release()
        } catch (_: Exception) {
        }
        try { currentMedia?.release() } catch (_: Exception) {}
        currentMedia = null
        try { libVlc.release() } catch (_: Exception) {}
    }

    override fun progressMarker(): Long {
        var marker = eventCounter
        try {
            val stats = currentMedia?.stats
            if (stats != null) marker += stats.readBytes.toLong() + stats.displayedPictures.toLong()
        } catch (_: Throwable) {
        }
        try { marker += mediaPlayer.time } catch (_: Throwable) {}
        return marker
    }
}
