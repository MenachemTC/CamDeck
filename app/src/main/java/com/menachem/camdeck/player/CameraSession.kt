package com.menachem.camdeck.player

import android.content.Context
import android.os.SystemClock
import com.menachem.camdeck.data.CameraConfig
import com.menachem.camdeck.data.PlayerEngine
import com.menachem.camdeck.util.EventLog
import com.menachem.camdeck.util.NetUtil
import com.menachem.camdeck.util.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

enum class StreamState { IDLE, CONNECTING, PLAYING, RECONNECTING, OFFLINE }

data class StreamStatus(
    val state: StreamState = StreamState.IDLE,
    val message: String = "",
    val reconnects: Int = 0,
)

/**
 * Keeps one camera stream alive. This is the Android version of stream_monitor.sh:
 *  - waits quietly while the network is down instead of restarting the player in a loop
 *  - checks the server port is reachable before opening the stream
 *  - watches a progress counter and restarts when no new data arrives (stall detection)
 *  - backs off 2s, 4s, 8s, 16s, 30s between attempts and resets after a stable stream
 *  - plays rtsps:// links as rtsp:// when the camera's auto-convert option is on
 */
class CameraSession(
    context: Context,
    val camera: CameraConfig,
    rawUrl: String,
    private val stallTimeoutMs: Long,
    private val periodicRestartMs: Long,
) : StreamPlayer.Listener {

    private val url: String = NetUtil.effectiveUrl(rawUrl, camera.autoRtsp)

    val player: StreamPlayer = when (camera.engine) {
        PlayerEngine.VLC -> VlcStreamPlayer(context, camera)
        PlayerEngine.EXO -> ExoStreamPlayer(context, camera)
    }

    private val _status = MutableStateFlow(StreamStatus())
    val status: StateFlow<StreamStatus> = _status

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tag = "Cam:${camera.name}"
    private var running = false
    private var released = false
    private var retryJob: Job? = null
    private var watchdogJob: Job? = null
    private var networkJob: Job? = null
    private var attempts = 0
    private var reconnects = 0
    private var lastMarker = Long.MIN_VALUE
    private var lastProgressAt = 0L
    private var connectStartedAt = 0L
    private var playingSince = 0L

    init {
        player.listener = this
        if (url != rawUrl.trim()) {
            EventLog.log(tag, "Converted ${NetUtil.redact(rawUrl)} to ${NetUtil.redact(url)}")
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun setStatus(state: StreamState, message: String) {
        _status.value = StreamStatus(state, message, reconnects)
    }

    fun start() {
        if (running || released) return
        running = true
        attempts = 0
        EventLog.log(tag, "Starting ${camera.engine} stream ${NetUtil.redact(url)}")
        connect()
        watchdogJob = scope.launch { watchdog() }
        networkJob = scope.launch { NetworkMonitor.online.collect { onNetwork(it) } }
    }

    fun stop() {
        if (!running) return
        running = false
        retryJob?.cancel()
        watchdogJob?.cancel()
        networkJob?.cancel()
        player.stop()
        setStatus(StreamState.IDLE, "")
    }

    fun release() {
        if (released) return
        stop()
        released = true
        scope.cancel()
        player.release()
    }

    private fun connect() {
        retryJob?.cancel()
        retryJob = scope.launch {
            connectStartedAt = now()
            playingSince = 0L
            setStatus(StreamState.CONNECTING, "Connecting…")
            val ep = NetUtil.endpoint(url)
            if (ep == null) {
                setStatus(StreamState.OFFLINE, "The stream address isn't valid. Check it in Settings.")
                return@launch
            }
            val err = NetUtil.tcpProbe(ep, 3000)
            if (!running) return@launch
            if (err != null) {
                scheduleRetry("Can't reach ${ep.host}:${ep.port} ($err)")
                return@launch
            }
            connectStartedAt = now()
            lastProgressAt = now()
            lastMarker = Long.MIN_VALUE
            player.play(url)
        }
    }

    private fun scheduleRetry(reason: String) {
        if (!running) return
        retryJob?.cancel()
        player.stop()
        if (!NetworkMonitor.online.value) {
            EventLog.log(tag, "$reason; network is down, waiting")
            setStatus(StreamState.OFFLINE, "Network is down. Waiting for Wi-Fi…")
            return
        }
        attempts++
        reconnects++
        val delayMs = min(30_000L, 2_000L shl min(attempts - 1, 4))
        EventLog.log(tag, "$reason. Retry #$attempts in ${delayMs / 1000}s")
        setStatus(StreamState.RECONNECTING, "$reason\nRetrying in ${delayMs / 1000}s")
        retryJob = scope.launch {
            delay(delayMs)
            if (running) connect()
        }
    }

    private suspend fun watchdog() {
        while (scope.isActive) {
            delay(3_000)
            if (!running) continue
            val t = now()
            val marker = player.progressMarker()
            if (marker != lastMarker) {
                lastMarker = marker
                lastProgressAt = t
            }
            when (_status.value.state) {
                StreamState.PLAYING -> {
                    if (playingSince > 0 && t - playingSince > 30_000 && attempts != 0) attempts = 0
                    if (t - lastProgressAt > stallTimeoutMs) {
                        scheduleRetry("No new video for ${(t - lastProgressAt) / 1000}s")
                    } else if (periodicRestartMs > 0 && playingSince > 0 && t - playingSince > periodicRestartMs) {
                        EventLog.log(tag, "Scheduled refresh")
                        attempts = 0
                        player.stop()
                        connect()
                    }
                }
                StreamState.CONNECTING -> {
                    if (connectStartedAt > 0 && t - connectStartedAt > max(stallTimeoutMs, 20_000L)) {
                        scheduleRetry("Timed out opening the stream")
                    }
                }
                else -> {}
            }
        }
    }

    private fun onNetwork(online: Boolean) {
        if (!running) return
        val state = _status.value.state
        if (online && state == StreamState.OFFLINE) {
            EventLog.log(tag, "Network is back, reconnecting")
            attempts = 0
            connect()
        } else if (!online && state != StreamState.PLAYING) {
            retryJob?.cancel()
            player.stop()
            setStatus(StreamState.OFFLINE, "Network is down. Waiting for Wi-Fi…")
        }
    }

    // ---- player callbacks (re-posted to the main thread) ----

    override fun onPlaying() {
        scope.launch {
            if (!running) return@launch
            playingSince = now()
            lastProgressAt = now()
            if (_status.value.state != StreamState.PLAYING) EventLog.log(tag, "Playing")
            setStatus(StreamState.PLAYING, "")
        }
    }

    override fun onFirstFrame() {
        scope.launch { lastProgressAt = now() }
    }

    override fun onError(message: String) {
        scope.launch { if (running) scheduleRetry(message) }
    }

    override fun onEnded() {
        scope.launch { if (running) scheduleRetry("Stream ended") }
    }
}
