@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.menachem.camdeck.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.menachem.camdeck.AppState
import com.menachem.camdeck.data.AppSettings
import com.menachem.camdeck.data.Prefs
import com.menachem.camdeck.data.VisionProvider
import com.menachem.camdeck.info.InviteScanner
import com.menachem.camdeck.kiosk.KioskHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.max

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Decodes a stored invitation photo, shrunk to about [maxSide] pixels, off the main thread. */
@Composable
private fun rememberImage(path: String, maxSide: Int): ImageBitmap? {
    val img by produceState<ImageBitmap?>(null, path, maxSide) {
        value = withContext(Dispatchers.IO) {
            try {
                if (!File(path).exists()) return@withContext null
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, b)
                var sample = 1
                while (max(b.outWidth, b.outHeight) / (sample * 2) >= maxSide) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    return img
}

/** Thumbnail of a scanned invitation. */
@Composable
fun InviteImage(path: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val img = rememberImage(path, 700)
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Palette.Card).border(1.dp, Palette.Stroke, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (img != null) {
            Image(img, contentDescription = "Invitation photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
        } else {
            Text("Photo not found", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
        }
    }
}

/** Full-screen view of an invitation photo. Tap anywhere to close. */
@Composable
fun InviteImageViewer(path: String, onDismiss: () -> Unit) {
    val img = rememberImage(path, 2048)
    ReturnWhenIdle(Prefs.current.homeReturnSec) { onDismiss() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.trackTouches().fillMaxSize().background(Color(0xF0000000)).clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            if (img != null) Image(img, contentDescription = "Invitation photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(12.dp))
            else CircularProgressIndicator(color = Palette.Accent)
        }
    }
}

private sealed class ScanStage {
    data object Pick : ScanStage()
    data class Working(val message: String) : ScanStage()
    data class Failed(val message: String) : ScanStage()
    data class Review(val result: InviteScanner.ScanResult) : ScanStage()
}

/**
 * Snap or pick an invitation, read it, then open the filled-in event editor so the user can check
 * and fix everything before saving. Nothing is saved until "Save" in the editor.
 */
@Composable
fun InviteScanDialog(day: LocalDate?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf<ScanStage>(ScanStage.Pick) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    val settings = Prefs.current
    val hasKey = settings.visionKey.isNotBlank()

    fun captureFile(): File = File(File(context.cacheDir, "capture").apply { mkdirs() }, "invite.jpg")

    /**
     * Leaving CamDeck for the camera or photo picker: pause auto-return and the idle timers (they
     * would close this screen and lose the photo), and unpin if CamDeck is pinned in kiosk mode,
     * since a pinned app can't open another app. Coming back re-pins (MainActivity.onResume).
     */
    fun leaveApp() {
        AppState.suppressAutoReturn(10 * 60_000L)
        val a = activity
        if (a != null && KioskHelper.isInLockTask(a)) {
            try { a.stopLockTask() } catch (_: Exception) {}
        }
    }

    fun backInApp() {
        AppState.suppressUntil = 0L
        AppState.touch()
    }

    fun process(uri: Uri) {
        stage = ScanStage.Working("Reading the invitation\u2026")
        scope.launch {
            stage = try {
                ScanStage.Review(InviteScanner.scan(context, uri, Prefs.current, day))
            } catch (e: Exception) {
                ScanStage.Failed(e.message ?: "The scan failed.")
            } finally {
                withContext(Dispatchers.IO) { captureFile().delete() }
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        backInApp()
        val u = captureUri
        if (ok && u != null) process(u) else stage = ScanStage.Pick
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        backInApp()
        if (uri != null) process(uri)
    }

    val st = stage
    if (st is ScanStage.Review) {
        val draft = st.result.draft
        EventEditorDialog(
            initial = null,
            day = draft.date,
            draft = draft,
            review = st.result.review,
            onDismiss = {
                // Discarded (not saved): remove the stored photo too.
                if (Prefs.current.customEvents.none { it.id == draft.id } && draft.imagePath.isNotBlank()) {
                    try { File(draft.imagePath).delete() } catch (_: Exception) {}
                }
                onDismiss()
            }
        )
        return
    }

    ReturnWhenIdle(settings.homeReturnSec, minSeconds = 120) { if (stage !is ScanStage.Working) onDismiss() }
    Dialog(onDismissRequest = { if (stage !is ScanStage.Working) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .trackTouches()
                .width(480.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Scan an invitation", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            when (st) {
                is ScanStage.Working -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.size(32.dp))
                    Column {
                        Text(st.message, color = Palette.Text, fontSize = 16.sp)
                        Text("Usually 5\u201320 seconds.", color = Palette.TextDim, fontSize = 13.sp)
                    }
                }
                is ScanStage.Failed -> {
                    Text(st.message, color = Palette.Bad, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { stage = ScanStage.Pick }) { Text("Try again") }
                        TextButton(onClick = onDismiss) { Text("Close") }
                    }
                }
                else -> {
                    if (!hasKey) {
                        Text(
                            "Add an API key first: Settings \u2192 Calendar & events \u2192 Invitation scanner.",
                            color = Palette.Warn, fontSize = 15.sp
                        )
                    } else {
                        Text(
                            "Hebrew, English or both. Hold the card flat, fill the frame, and avoid glare. " +
                                "You'll check everything before it's saved.",
                            color = Palette.TextDim, fontSize = 14.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(enabled = hasKey, onClick = {
                            val f = captureFile()
                            f.delete()
                            val u = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                            captureUri = u
                            leaveApp()
                            try {
                                takePicture.launch(u)
                            } catch (_: ActivityNotFoundException) {
                                backInApp()
                                stage = ScanStage.Failed("No camera app found. Use \u201CChoose photo\u201D instead.")
                            }
                        }) { Text("\uD83D\uDCF7  Take photo") }
                        OutlinedButton(enabled = hasKey, onClick = {
                            leaveApp()
                            try {
                                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (_: ActivityNotFoundException) {
                                backInApp()
                                stage = ScanStage.Failed("No photo picker found on this tablet.")
                            }
                        }) { Text("\uD83D\uDDBC\uFE0F  Choose photo") }
                    }
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

/** Settings -> Calendar & events: which vision service reads invitations, and its key. */
@Composable
fun InviteScannerSettings(s: AppSettings) {
    var keyDraft by remember { mutableStateOf("") }
    var modelDraft by remember(s.visionModel, s.visionProvider) { mutableStateOf(s.visionModel) }
    var scanning by remember { mutableStateOf(false) }

    SectionHeader("Invitation scanner", "Photograph a wedding, bar mitzvah or any invitation; CamDeck fills in the event and you check it before saving.")
    SettingsCard {
        ChoiceRow("Service", VisionProvider.entries.map { it to it.label }, s.visionProvider) { v ->
            if (v != s.visionProvider) Prefs.update { it.copy(visionProvider = v, visionModel = "", visionKey = "") }
        }
        Hint("Changing the service clears the saved key, since each service has its own.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                modelDraft, { modelDraft = it.trim(); AppState.touch() },
                label = { Text("Model (empty = ${s.visionProvider.defaultModel})") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = { Prefs.update { it.copy(visionModel = modelDraft) } }, enabled = modelDraft != s.visionModel) { Text("Save") }
        }
        Hint("Model names change over time; if a scan says the model wasn't found, enter a current one from the provider's site.")
        Text(
            if (s.visionKey.isBlank()) "API key: not set" else "API key: saved",
            color = Palette.Text, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                keyDraft, { keyDraft = it.trim(); AppState.touch() },
                label = { Text("API key") }, singleLine = true, modifier = Modifier.weight(1f),
                visualTransformation = PasswordVisualTransformation()
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = { Prefs.update { it.copy(visionKey = keyDraft) }; keyDraft = "" }, enabled = keyDraft.isNotBlank()) { Text("Save") }
            if (s.visionKey.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = { Prefs.update { it.copy(visionKey = "") } }) { Text("Remove") }
            }
        }
        Hint(
            "Privacy: the photo goes only to the service picked above, once per scan. The photo and the event stay in " +
                "CamDeck's private storage on this tablet (plus the tablet-calendar backup of the event text). " +
                "The key is never shown again, never written to the log, and left out of settings exports. Each scan is one paid request on your account."
        )
        Button(onClick = { scanning = true }, enabled = s.visionKey.isNotBlank(), modifier = Modifier.padding(top = 4.dp)) {
            Text("\uD83D\uDCF7  Scan an invitation")
        }
    }
    if (scanning) InviteScanDialog(null) { scanning = false }
}
