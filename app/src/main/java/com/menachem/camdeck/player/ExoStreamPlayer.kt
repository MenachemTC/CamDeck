package com.menachem.camdeck.player

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.View
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.menachem.camdeck.data.CameraConfig
import com.menachem.camdeck.data.ScaleMode

/** Media3 ExoPlayer engine (Google's open-source player) as an alternative to VLC. */
class ExoStreamPlayer(context: Context, private val cfg: CameraConfig) : StreamPlayer {
    private val playerView = PlayerView(context)
    private val player: ExoPlayer
    private var frames = 0L
    private var released = false

    override var listener: StreamPlayer.Listener? = null
    override val view: View get() = playerView

    init {
        val minBuffer = cfg.latencyMs.coerceAtLeast(500)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBuffer, (minBuffer * 4).coerceAtLeast(2000), 250, 500)
            .build()
        player = ExoPlayer.Builder(context).setLoadControl(loadControl).build()
        player.volume = if (cfg.audio) 1f else 0f
        playerView.useController = false
        playerView.resizeMode = if (cfg.scale == ScaleMode.FILL) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView.setShutterBackgroundColor(Color.BLACK)
        playerView.setKeepContentOnPlayerReset(true)
        playerView.player = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> listener?.onPlaying()
                    Player.STATE_ENDED -> listener?.onEnded()
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                listener?.onError("${error.errorCodeName}: ${error.message ?: "playback error"}")
            }

            override fun onRenderedFirstFrame() {
                frames++
                listener?.onFirstFrame()
            }
        })
    }

    override fun play(url: String) {
        if (released) return
        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(cfg.tcp)
            .setTimeoutMs(8_000)
            .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
    }

    override fun stop() {
        if (released) return
        try { player.stop() } catch (_: Exception) {}
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        try {
            playerView.player = null
            player.release()
        } catch (_: Exception) {
        }
    }

    override fun progressMarker(): Long {
        if (released) return frames
        var marker = frames
        try {
            marker += player.currentPosition
            val counters = player.videoDecoderCounters
            if (counters != null) {
                counters.ensureUpdated()
                marker += counters.renderedOutputBufferCount.toLong()
            }
        } catch (_: Throwable) {
        }
        return marker
    }
}
