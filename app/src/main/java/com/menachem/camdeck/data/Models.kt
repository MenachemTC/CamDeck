package com.menachem.camdeck.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class PlayerEngine(val label: String) {
    VLC("VLC (recommended)"),
    EXO("ExoPlayer (alternative)")
}

enum class ScaleMode(val label: String) { FIT("Fit whole image"), FILL("Fill & crop") }

enum class LayoutMode(val label: String) { SIDE_PANEL("Camera + info panel"), FULLSCREEN("Camera only") }

enum class PanelSide(val label: String) { RIGHT("Right"), LEFT("Left") }

enum class OrientationMode(val label: String) {
    LANDSCAPE("Landscape (auto-flip)"),
    LANDSCAPE_LOCKED("Landscape (locked)"),
    PORTRAIT("Portrait (auto-flip)"),
    AUTO("Follow rotation")
}

internal inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    try { if (name == null) default else enumValueOf<T>(name) } catch (_: Exception) { default }

data class CameraConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Camera",
    val url: String = "",
    val subUrl: String = "",          // optional lower-resolution stream used in the multi-camera grid
    val engine: PlayerEngine = PlayerEngine.VLC,
    val tcp: Boolean = true,          // RTP over TCP, same as cvlc --rtsp-tcp
    val latencyMs: Int = 500,         // network caching
    val scale: ScaleMode = ScaleMode.FIT,
    val audio: Boolean = false,
    val enabled: Boolean = true,
    val autoRtsp: Boolean = true,     // play rtsps:// links as rtsp:// (UniFi 7441 -> 7447)
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("subUrl", subUrl)
        .put("engine", engine.name).put("tcp", tcp).put("latencyMs", latencyMs)
        .put("scale", scale.name).put("audio", audio).put("enabled", enabled)
        .put("autoRtsp", autoRtsp)

    companion object {
        fun fromJson(o: JSONObject): CameraConfig {
            val d = CameraConfig()
            return CameraConfig(
                id = o.optString("id", d.id).ifBlank { d.id },
                name = o.optString("name", d.name),
                url = o.optString("url", ""),
                subUrl = o.optString("subUrl", ""),
                engine = enumOr(o.optString("engine"), d.engine),
                tcp = o.optBoolean("tcp", d.tcp),
                latencyMs = o.optInt("latencyMs", d.latencyMs),
                scale = enumOr(o.optString("scale"), d.scale),
                audio = o.optBoolean("audio", d.audio),
                enabled = o.optBoolean("enabled", d.enabled),
                autoRtsp = o.optBoolean("autoRtsp", d.autoRtsp),
            )
        }
    }
}

data class WidgetSlot(val id: Int, val heightDp: Int)

data class AppSettings(
    val cameras: List<CameraConfig> = emptyList(),
    val stallTimeoutSec: Int = 15,
    val periodicRestartHours: Int = 0,
    val showCameraLabels: Boolean = true,

    val layout: LayoutMode = LayoutMode.SIDE_PANEL,
    val panelSide: PanelSide = PanelSide.RIGHT,
    val panelWidthPct: Int = 30,
    val orientation: OrientationMode = OrientationMode.LANDSCAPE,
    val showClock: Boolean = true,
    val use24h: Boolean = false,
    val showSeconds: Boolean = false,
    val showHebrewDate: Boolean = false,

    val nightDim: Boolean = false,
    val nightStartHour: Int = 23,
    val nightEndHour: Int = 6,
    val nightBrightnessPct: Int = 5,
    val dayBrightnessPct: Int = 0,      // 0 = follow system brightness

    val showWeather: Boolean = true,
    val weatherPlace: String = "",
    val weatherLat: Double? = null,
    val weatherLon: Double? = null,
    val fahrenheit: Boolean = true,

    val showCalendar: Boolean = false,
    val calendarIds: Set<Long> = emptySet(),   // empty = all visible calendars
    val calendarDays: Int = 7,

    val showZmanim: Boolean = false,
    val candleMinutes: Int = 18,

    val showWidgets: Boolean = true,
    val widgets: List<WidgetSlot> = emptyList(),

    val pin: String = "",
    val startOnBoot: Boolean = true,
    val autoReturn: Boolean = true,
    val autoReturnSeconds: Int = 30,
    val autoLockTask: Boolean = true,
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("cameras", JSONArray().also { a -> cameras.forEach { a.put(it.toJson()) } })
        o.put("stallTimeoutSec", stallTimeoutSec).put("periodicRestartHours", periodicRestartHours)
        o.put("showCameraLabels", showCameraLabels)
        o.put("layout", layout.name).put("panelSide", panelSide.name).put("panelWidthPct", panelWidthPct)
        o.put("orientation", orientation.name).put("showClock", showClock).put("use24h", use24h)
        o.put("showSeconds", showSeconds).put("showHebrewDate", showHebrewDate)
        o.put("nightDim", nightDim).put("nightStartHour", nightStartHour).put("nightEndHour", nightEndHour)
        o.put("nightBrightnessPct", nightBrightnessPct).put("dayBrightnessPct", dayBrightnessPct)
        o.put("showWeather", showWeather).put("weatherPlace", weatherPlace)
        weatherLat?.let { o.put("weatherLat", it) }
        weatherLon?.let { o.put("weatherLon", it) }
        o.put("fahrenheit", fahrenheit)
        o.put("showCalendar", showCalendar)
        o.put("calendarIds", JSONArray().also { a -> calendarIds.forEach { a.put(it) } })
        o.put("calendarDays", calendarDays)
        o.put("showZmanim", showZmanim).put("candleMinutes", candleMinutes)
        o.put("showWidgets", showWidgets)
        o.put("widgets", JSONArray().also { a ->
            widgets.forEach { a.put(JSONObject().put("id", it.id).put("heightDp", it.heightDp)) }
        })
        o.put("pin", pin).put("startOnBoot", startOnBoot).put("autoReturn", autoReturn)
        o.put("autoReturnSeconds", autoReturnSeconds).put("autoLockTask", autoLockTask)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): AppSettings {
            val d = AppSettings()
            val cams = mutableListOf<CameraConfig>()
            o.optJSONArray("cameras")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { cams += CameraConfig.fromJson(it) }
            }
            val calIds = mutableSetOf<Long>()
            o.optJSONArray("calendarIds")?.let { a -> for (i in 0 until a.length()) calIds += a.optLong(i) }
            val widgets = mutableListOf<WidgetSlot>()
            o.optJSONArray("widgets")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let {
                    widgets += WidgetSlot(it.optInt("id"), it.optInt("heightDp", 160))
                }
            }
            return AppSettings(
                cameras = cams,
                stallTimeoutSec = o.optInt("stallTimeoutSec", d.stallTimeoutSec),
                periodicRestartHours = o.optInt("periodicRestartHours", d.periodicRestartHours),
                showCameraLabels = o.optBoolean("showCameraLabels", d.showCameraLabels),
                layout = enumOr(o.optString("layout"), d.layout),
                panelSide = enumOr(o.optString("panelSide"), d.panelSide),
                panelWidthPct = o.optInt("panelWidthPct", d.panelWidthPct),
                orientation = enumOr(o.optString("orientation"), d.orientation),
                showClock = o.optBoolean("showClock", d.showClock),
                use24h = o.optBoolean("use24h", d.use24h),
                showSeconds = o.optBoolean("showSeconds", d.showSeconds),
                showHebrewDate = o.optBoolean("showHebrewDate", d.showHebrewDate),
                nightDim = o.optBoolean("nightDim", d.nightDim),
                nightStartHour = o.optInt("nightStartHour", d.nightStartHour),
                nightEndHour = o.optInt("nightEndHour", d.nightEndHour),
                nightBrightnessPct = o.optInt("nightBrightnessPct", d.nightBrightnessPct),
                dayBrightnessPct = o.optInt("dayBrightnessPct", d.dayBrightnessPct),
                showWeather = o.optBoolean("showWeather", d.showWeather),
                weatherPlace = o.optString("weatherPlace", d.weatherPlace),
                weatherLat = if (o.has("weatherLat")) o.optDouble("weatherLat") else null,
                weatherLon = if (o.has("weatherLon")) o.optDouble("weatherLon") else null,
                fahrenheit = o.optBoolean("fahrenheit", d.fahrenheit),
                showCalendar = o.optBoolean("showCalendar", d.showCalendar),
                calendarIds = calIds,
                calendarDays = o.optInt("calendarDays", d.calendarDays),
                showZmanim = o.optBoolean("showZmanim", d.showZmanim),
                candleMinutes = o.optInt("candleMinutes", d.candleMinutes),
                showWidgets = o.optBoolean("showWidgets", d.showWidgets),
                widgets = widgets,
                pin = o.optString("pin", d.pin),
                startOnBoot = o.optBoolean("startOnBoot", d.startOnBoot),
                autoReturn = o.optBoolean("autoReturn", d.autoReturn),
                autoReturnSeconds = o.optInt("autoReturnSeconds", d.autoReturnSeconds),
                autoLockTask = o.optBoolean("autoLockTask", d.autoLockTask),
            )
        }
    }
}
