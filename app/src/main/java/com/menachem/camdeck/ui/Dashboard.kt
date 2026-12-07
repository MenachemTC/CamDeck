@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.menachem.camdeck.AppState
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.CameraConfig
import com.menachem.camdeck.data.LayoutMode
import com.menachem.camdeck.data.PanelSide
import com.menachem.camdeck.info.CalendarRepository
import com.menachem.camdeck.info.WeatherRepository
import com.menachem.camdeck.info.ZmanimRepository
import com.menachem.camdeck.kiosk.KioskHelper
import com.menachem.camdeck.player.CameraSession
import com.menachem.camdeck.player.StreamState
import com.menachem.camdeck.player.StreamStatus
import com.menachem.camdeck.util.NetworkMonitor
import kotlinx.coroutines.delay
import kotlin.math.ceil

@Composable
fun Dashboard(activity: MainActivity, settings: AppSettings, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val cams = settings.cameras.filter { it.enabled && it.url.isNotBlank() }
    var focusedId by remember { mutableStateOf<String?>(null) }
    val online by NetworkMonitor.online.collectAsState()

    // Background refresh loops for the info panel (one place, regardless of layout).
    LaunchedEffect(settings.weatherLat, settings.weatherLon, settings.fahrenheit, settings.showWeather, online) {
        while (true) {
            if (settings.showWeather || settings.showHebrewDate) WeatherRepository.refresh(settings)
            delay(30 * 60_000L)
        }
    }
    LaunchedEffect(settings.weatherLat, settings.weatherLon, settings.candleMinutes, settings.showZmanim, online) {
        while (true) {
            if (settings.showZmanim) ZmanimRepository.refresh(settings)
            delay(6 * 3600_000L)
        }
    }
    LaunchedEffect(settings.showCalendar, settings.calendarIds, settings.calendarDays) {
        while (true) {
            if (settings.showCalendar) CalendarRepository.refresh(context, settings)
            delay(5 * 60_000L)
        }
    }

    // Small dot on the gear when setup is incomplete.
    val tick by AppState.resumeTick.collectAsState()
    val setupIncomplete = remember(tick) {
        !(KioskHelper.isDefaultHome(context) || KioskHelper.canDrawOverlays(context)) ||
            !KioskHelper.ignoresBatteryOptimizations(context)
    }

    val showPanel = settings.layout == LayoutMode.SIDE_PANEL &&
        (settings.showClock || settings.showWeather || settings.showCalendar || settings.showZmanim ||
            (settings.showWidgets && settings.widgets.isNotEmpty()))

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Bg)) {
        // Read the constraints here; nested Row/Column scopes can't see BoxWithConstraints' receiver.
        val boxWidth = maxWidth
        val landscape = maxWidth >= maxHeight
        val panelWidth = boxWidth * (settings.panelWidthPct.coerceIn(20, 50) / 100f)
        val portraitCameraHeight = boxWidth * 0.66f
        if (!showPanel) {
            CameraArea(
                cams, focusedId, { focusedId = it }, settings, landscape, onOpenSettings,
                Modifier.fillMaxSize().padding(if (settings.layout == LayoutMode.FULLSCREEN) 0.dp else 8.dp)
            )
            if (settings.layout == LayoutMode.FULLSCREEN && settings.showClock) {
                MiniClockOverlay(settings, Modifier.align(Alignment.BottomEnd).padding(16.dp))
            }
            GearButton(setupIncomplete, onOpenSettings, Modifier.align(Alignment.TopEnd).padding(8.dp).alpha(0.35f))
        } else if (landscape) {
            Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (settings.panelSide == PanelSide.LEFT) {
                    SidePanel(activity, settings, setupIncomplete, onOpenSettings, Modifier.width(panelWidth).fillMaxHeight())
                }
                CameraArea(cams, focusedId, { focusedId = it }, settings, true, onOpenSettings, Modifier.weight(1f).fillMaxHeight())
                if (settings.panelSide == PanelSide.RIGHT) {
                    SidePanel(activity, settings, setupIncomplete, onOpenSettings, Modifier.width(panelWidth).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CameraArea(
                    cams, focusedId, { focusedId = it }, settings, false, onOpenSettings,
                    Modifier.fillMaxWidth().height(portraitCameraHeight)
                )
                SidePanel(activity, settings, setupIncomplete, onOpenSettings, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
fun GearButton(attention: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        IconButton(onClick = onClick) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Palette.TextDim)
        }
        if (attention) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(9.dp)
                    .background(Palette.Warn, CircleShape)
            )
        }
    }
}

@Composable
fun CameraArea(
    cams: List<CameraConfig>,
    focusedId: String?,
    onFocus: (String?) -> Unit,
    settings: AppSettings,
    landscape: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    if (cams.isEmpty()) {
        EmptyCameraCard(onOpenSettings, modifier)
        return
    }
    val focused = cams.firstOrNull { it.id == focusedId }
    if (focused != null || cams.size == 1) {
        val cam = focused ?: cams[0]
        CameraTile(
            camera = cam,
            url = cam.url,
            settings = settings,
            onTap = { if (cams.size > 1) onFocus(null) },
            onLongPress = onOpenSettings,
            modifier = modifier,
        )
        return
    }
    val cols = if (landscape) (if (cams.size <= 2) cams.size else ceil(Math.sqrt(cams.size.toDouble())).toInt()) else 1
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cams.chunked(cols.coerceAtLeast(1)).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { cam ->
                    CameraTile(
                        camera = cam,
                        url = cam.subUrl.ifBlank { cam.url },
                        settings = settings,
                        onTap = { onFocus(cam.id) },
                        onLongPress = onOpenSettings,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun CameraTile(
    camera: CameraConfig,
    url: String,
    settings: AppSettings,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val session = remember(camera, url, settings.stallTimeoutSec, settings.periodicRestartHours) {
        CameraSession(
            context, camera, url,
            stallTimeoutMs = settings.stallTimeoutSec.coerceIn(5, 300) * 1000L,
            periodicRestartMs = settings.periodicRestartHours.coerceIn(0, 48) * 3600_000L,
        )
    }
    DisposableEffect(session) {
        onDispose { session.release() }
    }
    val started by AppState.activityStarted.collectAsState()
    LaunchedEffect(session, started) {
        if (started) session.start() else session.stop()
    }
    val status by session.status.collectAsState()
    val fullBleed = settings.layout == LayoutMode.FULLSCREEN
    val shape = RoundedCornerShape(if (fullBleed) 0.dp else 18.dp)

    Box(modifier.clip(shape).background(Color.Black)) {
        AndroidView(
            factory = { _ ->
                val v = session.player.view
                (v.parent as? ViewGroup)?.removeView(v)
                v
            },
            modifier = Modifier.fillMaxSize()
        )
        if (status.state != StreamState.PLAYING) {
            StatusOverlay(camera.name, status, Modifier.fillMaxSize())
        }
        if (settings.showCameraLabels) {
            CameraLabel(camera.name, status, Modifier.align(Alignment.TopStart).padding(12.dp))
        }
        // Transparent touch layer above the video surface.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(onTap, onLongPress) {
                    detectTapGestures(onTap = { onTap() }, onLongPress = { onLongPress() })
                }
        )
    }
}

@Composable
private fun CameraLabel(name: String, status: StreamStatus, modifier: Modifier) {
    val (dot, text) = when (status.state) {
        StreamState.PLAYING -> Palette.Good to "LIVE"
        StreamState.CONNECTING -> Palette.Warn to "CONNECTING"
        StreamState.RECONNECTING -> Palette.Warn to "RECONNECTING"
        StreamState.OFFLINE -> Palette.Bad to "OFFLINE"
        StreamState.IDLE -> Palette.TextDim to "PAUSED"
    }
    Row(
        modifier
            .background(Color(0x99000000), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(text, color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatusOverlay(name: String, status: StreamStatus, modifier: Modifier) {
    Box(modifier.background(Color(0xCC0A0E13)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (status.state == StreamState.CONNECTING || status.state == StreamState.RECONNECTING) {
                CircularProgressIndicator(color = Palette.Accent, strokeWidth = 3.dp, modifier = Modifier.size(42.dp))
            } else {
                Text("📷", fontSize = 40.sp)
            }
            Text(
                when (status.state) {
                    StreamState.CONNECTING -> "Connecting to $name"
                    StreamState.RECONNECTING -> "Reconnecting to $name"
                    StreamState.OFFLINE -> "$name is offline"
                    else -> name
                },
                color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium
            )
            if (status.message.isNotBlank()) {
                Text(
                    status.message, color = Palette.TextDim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
            if (status.reconnects > 0) {
                Text("Reconnects this session: ${status.reconnects}", color = Palette.TextDim, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun EmptyCameraCard(onOpenSettings: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Card)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("📹", fontSize = 56.sp)
            Text("No camera yet", color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Add your RTSP stream (for example rtsp://10.0.0.1:7447/…) in Settings.",
                color = Palette.TextDim, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 40.dp)
            )
            Button(onClick = onOpenSettings) { Text("Open settings") }
        }
    }
}
