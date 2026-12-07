package com.menachem.camdeck.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class PlayerEngine(val label: String) {
    VLC("VLC (recommended)"),
    EXO("ExoPlayer (alternative)")
}

enum class ScaleMode(val label: String) { FIT("Fit whole image"), FILL("Fill & crop") }

/** Which video decoder a camera uses. */
enum class DecoderMode(val label: String) {
    AUTO("Auto (hardware; software if it keeps freezing)"),
    HARDWARE("Hardware only"),
    SOFTWARE("Software only")
}

enum class LayoutMode(val label: String) { SIDE_PANEL("Camera + cards"), FULLSCREEN("Camera only") }

enum class PanelSide(val label: String) { RIGHT("Right"), LEFT("Left") }

/** Where a card (weather, calendar, widget...) is shown. */
enum class Placement(val label: String) {
    SIDE("Side panel"),
    TOP("Above camera"),
    BOTTOM("Below camera"),
    OFF("Hidden")
}

enum class ClockPlacement(val label: String) {
    TOP("Above camera"),
    BOTTOM("Below camera"),
    OFF("Hidden")
}

enum class OrientationMode(val label: String) {
    LANDSCAPE("Landscape (auto-flip)"),
    LANDSCAPE_LOCKED("Landscape (locked)"),
    PORTRAIT("Portrait (auto-flip)"),
    AUTO("Follow rotation")
}

/** Where one MyZmanim value is shown. */
enum class MzSpot(val label: String) {
    CARD("MyZmanim card"),
    CLOCK("Clock bar"),
    BOTH("Card + clock bar")
}

internal inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    try { if (name.isNullOrBlank()) default else enumValueOf<T>(name) } catch (_: Exception) { default }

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
    val decoder: DecoderMode = DecoderMode.AUTO,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("subUrl", subUrl)
        .put("engine", engine.name).put("tcp", tcp).put("latencyMs", latencyMs)
        .put("scale", scale.name).put("audio", audio).put("enabled", enabled)
        .put("autoRtsp", autoRtsp).put("decoder", decoder.name)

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
                decoder = enumOr(o.optString("decoder"), d.decoder),
            )
        }
    }
}

data class WidgetSlot(val id: Int, val heightDp: Int, val placement: Placement = Placement.SIDE)

/**
 * One value picked from the MyZmanim getDay response.
 * [path] is the dotted JSON path, e.g. "Zman.ShemaGra" or "Time.Parsha".
 */
data class MzField(
    val path: String,
    val label: String,
    val spot: MzSpot = MzSpot.CARD,
) {
    fun toJson(): JSONObject = JSONObject().put("path", path).put("label", label).put("spot", spot.name)

    companion object {
        fun fromJson(o: JSONObject): MzField? {
            val p = o.optString("path", "")
            if (p.isBlank()) return null
            return MzField(p, o.optString("label", "").ifBlank { p.substringAfterLast('.') }, enumOr(o.optString("spot"), MzSpot.CARD))
        }
    }
}

data class AppSettings(
    val cameras: List<CameraConfig> = emptyList(),
    val stallTimeoutSec: Int = 15,
    val periodicRestartHours: Int = 0,
    val showCameraLabels: Boolean = true,
    val freezeWarnSec: Int = 3,           // picture older than this = NOT LIVE

    val layout: LayoutMode = LayoutMode.SIDE_PANEL,
    val panelSide: PanelSide = PanelSide.RIGHT,
    val panelWidthPct: Int = 32,
    val stripHeightDp: Int = 200,        // height of cards placed above/below the camera
    val orientation: OrientationMode = OrientationMode.LANDSCAPE,

    val clockPlacement: ClockPlacement = ClockPlacement.TOP,
    val use24h: Boolean = false,
    val showSeconds: Boolean = false,
    val showHebrewDate: Boolean = true,

    val nightDim: Boolean = false,
    val nightStartHour: Int = 23,
    val nightEndHour: Int = 6,
    val nightBrightnessPct: Int = 5,
    val dayBrightnessPct: Int = 0,      // 0 = follow system brightness

    val weatherPlacement: Placement = Placement.SIDE,
    val weatherPlace: String = "Brooklyn, New York, United States",
    val weatherLat: Double? = 40.6782,
    val weatherLon: Double? = -73.9442,
    val fahrenheit: Boolean = true,

    val monthPlacement: Placement = Placement.SIDE,
    val hebrewLetters: Boolean = true,   // Hebrew day numbers as letters

    val agendaPlacement: Placement = Placement.OFF,
    val calendarIds: Set<Long> = emptySet(),   // empty = all visible calendars
    val calendarDays: Int = 7,

    val zmanimPlacement: Placement = Placement.OFF,
    val candleMinutes: Int = 18,

    // MyZmanim (paid API account from myzmanim.com; values chosen by the user)
    val mzUser: String = "",
    val mzKey: String = "",
    val mzLocationId: String = "",
    val mzLocationName: String = "",
    val mzPlacement: Placement = Placement.OFF,
    val mzTitle: String = "Zmanim",
    val mzFields: List<MzField> = emptyList(),
    val mzShowSeconds: Boolean = false,
    val mzDimPast: Boolean = true,

    val widgets: List<WidgetSlot> = emptyList(),
    val widgetsInteractive: Boolean = false,   // locked: widgets are display-only

    val pin: String = "",
    val startOnBoot: Boolean = true,
    val autoReturn: Boolean = true,
    val autoReturnSeconds: Int = 30,
    val autoLockTask: Boolean = true,

    val updateRepo: String = "MenachemTC/CamDeck",
    val updateToken: String = "",
    val autoUpdate: Boolean = false,
) {
    val mzConfigured: Boolean get() = mzUser.isNotBlank() && mzKey.isNotBlank() && mzLocationId.isNotBlank()

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("cameras", JSONArray().also { a -> cameras.forEach { a.put(it.toJson()) } })
        o.put("stallTimeoutSec", stallTimeoutSec).put("periodicRestartHours", periodicRestartHours)
        o.put("showCameraLabels", showCameraLabels).put("freezeWarnSec", freezeWarnSec)
        o.put("layout", layout.name).put("panelSide", panelSide.name).put("panelWidthPct", panelWidthPct)
        o.put("stripHeightDp", stripHeightDp).put("orientation", orientation.name)
        o.put("clockPlacement", clockPlacement.name).put("use24h", use24h)
        o.put("showSeconds", showSeconds).put("showHebrewDate", showHebrewDate)
        o.put("nightDim", nightDim).put("nightStartHour", nightStartHour).put("nightEndHour", nightEndHour)
        o.put("nightBrightnessPct", nightBrightnessPct).put("dayBrightnessPct", dayBrightnessPct)
        o.put("weatherPlacement", weatherPlacement.name).put("weatherPlace", weatherPlace)
        weatherLat?.let { o.put("weatherLat", it) }
        weatherLon?.let { o.put("weatherLon", it) }
        o.put("fahrenheit", fahrenheit)
        o.put("monthPlacement", monthPlacement.name).put("hebrewLetters", hebrewLetters)
        o.put("agendaPlacement", agendaPlacement.name)
        o.put("calendarIds", JSONArray().also { a -> calendarIds.forEach { a.put(it) } })
        o.put("calendarDays", calendarDays)
        o.put("zmanimPlacement", zmanimPlacement.name).put("candleMinutes", candleMinutes)
        o.put("mzUser", mzUser).put("mzKey", mzKey).put("mzLocationId", mzLocationId)
        o.put("mzLocationName", mzLocationName).put("mzPlacement", mzPlacement.name).put("mzTitle", mzTitle)
        o.put("mzFields", JSONArray().also { a -> mzFields.forEach { a.put(it.toJson()) } })
        o.put("mzShowSeconds", mzShowSeconds).put("mzDimPast", mzDimPast)
        o.put("widgets", JSONArray().also { a ->
            widgets.forEach {
                a.put(JSONObject().put("id", it.id).put("heightDp", it.heightDp).put("placement", it.placement.name))
            }
        })
        o.put("widgetsInteractive", widgetsInteractive)
        o.put("pin", pin).put("startOnBoot", startOnBoot).put("autoReturn", autoReturn)
        o.put("autoReturnSeconds", autoReturnSeconds).put("autoLockTask", autoLockTask)
        o.put("updateRepo", updateRepo).put("updateToken", updateToken).put("autoUpdate", autoUpdate)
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
                    widgets += WidgetSlot(
                        it.optInt("id"),
                        it.optInt("heightDp", 160),
                        enumOr(it.optString("placement"), Placement.SIDE)
                    )
                }
            }
            val mzFields = mutableListOf<MzField>()
            o.optJSONArray("mzFields")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { j -> MzField.fromJson(j)?.let { mzFields += it } }
            }
            return AppSettings(
                cameras = cams,
                stallTimeoutSec = o.optInt("stallTimeoutSec", d.stallTimeoutSec),
                periodicRestartHours = o.optInt("periodicRestartHours", d.periodicRestartHours),
                showCameraLabels = o.optBoolean("showCameraLabels", d.showCameraLabels),
                freezeWarnSec = o.optInt("freezeWarnSec", d.freezeWarnSec),
                layout = enumOr(o.optString("layout"), d.layout),
                panelSide = enumOr(o.optString("panelSide"), d.panelSide),
                panelWidthPct = o.optInt("panelWidthPct", d.panelWidthPct),
                stripHeightDp = o.optInt("stripHeightDp", d.stripHeightDp),
                orientation = enumOr(o.optString("orientation"), d.orientation),
                clockPlacement = enumOr(o.optString("clockPlacement"), d.clockPlacement),
                use24h = o.optBoolean("use24h", d.use24h),
                showSeconds = o.optBoolean("showSeconds", d.showSeconds),
                showHebrewDate = o.optBoolean("showHebrewDate", d.showHebrewDate),
                nightDim = o.optBoolean("nightDim", d.nightDim),
                nightStartHour = o.optInt("nightStartHour", d.nightStartHour),
                nightEndHour = o.optInt("nightEndHour", d.nightEndHour),
                nightBrightnessPct = o.optInt("nightBrightnessPct", d.nightBrightnessPct),
                dayBrightnessPct = o.optInt("dayBrightnessPct", d.dayBrightnessPct),
                weatherPlacement = enumOr(o.optString("weatherPlacement"), d.weatherPlacement),
                weatherPlace = o.optString("weatherPlace", "").ifBlank { d.weatherPlace },
                weatherLat = if (o.has("weatherLat")) o.optDouble("weatherLat") else d.weatherLat,
                weatherLon = if (o.has("weatherLon")) o.optDouble("weatherLon") else d.weatherLon,
                fahrenheit = o.optBoolean("fahrenheit", d.fahrenheit),
                monthPlacement = enumOr(o.optString("monthPlacement"), d.monthPlacement),
                hebrewLetters = o.optBoolean("hebrewLetters", d.hebrewLetters),
                agendaPlacement = enumOr(o.optString("agendaPlacement"), d.agendaPlacement),
                calendarIds = calIds,
                calendarDays = o.optInt("calendarDays", d.calendarDays),
                zmanimPlacement = enumOr(o.optString("zmanimPlacement"), d.zmanimPlacement),
                candleMinutes = o.optInt("candleMinutes", d.candleMinutes),
                mzUser = o.optString("mzUser", d.mzUser),
                mzKey = o.optString("mzKey", d.mzKey),
                mzLocationId = o.optString("mzLocationId", d.mzLocationId),
                mzLocationName = o.optString("mzLocationName", d.mzLocationName),
                mzPlacement = enumOr(o.optString("mzPlacement"), d.mzPlacement),
                mzTitle = o.optString("mzTitle", "").ifBlank { d.mzTitle },
                mzFields = mzFields,
                mzShowSeconds = o.optBoolean("mzShowSeconds", d.mzShowSeconds),
                mzDimPast = o.optBoolean("mzDimPast", d.mzDimPast),
                widgets = widgets,
                widgetsInteractive = o.optBoolean("widgetsInteractive", d.widgetsInteractive),
                pin = o.optString("pin", d.pin),
                startOnBoot = o.optBoolean("startOnBoot", d.startOnBoot),
                autoReturn = o.optBoolean("autoReturn", d.autoReturn),
                autoReturnSeconds = o.optInt("autoReturnSeconds", d.autoReturnSeconds),
                autoLockTask = o.optBoolean("autoLockTask", d.autoLockTask),
                updateRepo = o.optString("updateRepo", "").ifBlank { d.updateRepo },
                updateToken = o.optString("updateToken", d.updateToken),
                autoUpdate = o.optBoolean("autoUpdate", d.autoUpdate),
            )
        }
    }
}
