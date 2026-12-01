package io.github.hipotures.subdicta

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.hipotures.subdicta.capture.CaptureTileService
import io.github.hipotures.subdicta.capture.Shortcuts
import io.github.hipotures.subdicta.ffi.coreVersion
import io.github.hipotures.subdicta.ffi.readCapture
import io.github.hipotures.subdicta.ffi.readDescription
import io.github.hipotures.subdicta.ffi.readPatch
import io.github.hipotures.subdicta.ui.CheckRow
import io.github.hipotures.subdicta.ui.Group
import io.github.hipotures.subdicta.ui.InfoLine
import io.github.hipotures.subdicta.ui.Panel
import io.github.hipotures.subdicta.ui.PlateMark
import io.github.hipotures.subdicta.ui.RowDivider
import io.github.hipotures.subdicta.ui.Segmented
import io.github.hipotures.subdicta.ui.SharpButton
import io.github.hipotures.subdicta.ui.StatusPlate
import io.github.hipotures.subdicta.ui.SubdictaTheme
import io.github.hipotures.subdicta.ui.SwitchRow
import io.github.hipotures.subdicta.ui.tmFieldColors
import io.github.hipotures.subdicta.watch.ScreenshotService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import themechanics.compose.Tm
import themechanics.compose.TmDimens
import java.io.File

/** Setup and settings: permissions, how captures are made and saved, the last screenshots. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = subdicta.prefs
        setContent {
            var theme by remember { mutableStateOf(prefs.theme) }
            SubdictaTheme(theme) {
                val c = Tm.colors
                LaunchedEffect(c) {
                    enableEdgeToEdge(
                        statusBarStyle = if (c.isDark) SystemBarStyle.dark(c.chrome.toArgb())
                        else SystemBarStyle.light(c.chrome.toArgb(), c.text.toArgb()),
                    )
                }
                Column(Modifier.fillMaxSize().background(c.canvas)) {
                    Screen(theme) { theme = it; prefs.theme = it }
                }
            }
        }
    }
}

@Composable
private fun Screen(theme: ThemeChoice, onTheme: (ThemeChoice) -> Unit) {
    val context = LocalContext.current
    val app = context.subdicta
    val prefs = app.prefs
    // Bumped on resume (back from a settings screen) to re-read everything.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        Shortcuts.apply(context)
        if (prefs.listening) ScreenshotService.start(context)
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Denied for good: the system no longer shows the dialog; go to app settings.
        if (result.values.none { it }) context.startActivity(Perms.appDetails(context))
        tick++
    }
    var location by remember { mutableStateOf(prefs.location) }
    var clipboard by remember { mutableStateOf(prefs.clipboard) }
    var listening by remember { mutableStateOf(prefs.listening) }
    val perms = remember(tick, location, listening) { Perms.all(context, prefs) }
    val missing = perms.filter { it.required && !it.granted }
    val c = Tm.colors

    // Top bar (level 1 region), closed by a level 1 line so the content scrolls under an edge.
    Row(
        Modifier.fillMaxWidth().background(c.chrome)
            .drawBehind {
                val w = TmDimens.bw1.toPx()
                drawRect(c.line1, Offset(0f, size.height - w), Size(size.width, w))
            }
            .statusBarsPadding().heightIn(min = TmDimens.topbarH)
            .padding(horizontal = TmDimens.regionPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Subdicta", style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.weight(1f))
        if (missing.isEmpty()) StatusPlate("Ready", PlateMark.COMPLETE, small = true)
        else StatusPlate("Permissions missing", PlateMark.ERROR, small = true)
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(TmDimens.regionPad),
        verticalArrangement = Arrangement.spacedBy(TmDimens.gapRegion),
    ) {
        Panel(title = "Permissions") {
            if (missing.isEmpty()) InfoLine("Everything needed is granted.")
            for (p in perms) {
                Row(Modifier.fillMaxWidth().heightIn(min = TmDimens.rowComfortable), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.label, style = MaterialTheme.typography.bodyLarge, color = c.text)
                        Text(
                            listOfNotNull(p.hint, if (!p.required) "optional" else null).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = c.text2,
                        )
                    }
                    if (p.granted) {
                        StatusPlate("Granted", PlateMark.COMPLETE, small = true)
                    } else {
                        SharpButton("Grant", {
                            val runtime = Perms.runtimePermissions(p.kind)
                            if (runtime != null) ask.launch(runtime) else Perms.openSettings(context, p.kind)
                        }, primary = p.required)
                    }
                }
            }
            if (perms.any { it.kind == Perms.Kind.CAPTURE && !it.granted }) {
                Text(
                    "If Android says the setting is restricted: App info → ⋮ → Allow restricted settings, then turn the service on.",
                    style = MaterialTheme.typography.bodySmall, color = c.text2,
                )
            }
        }

        Panel(title = "Taking a screenshot") {
            val write = remember(tick) { Shortcuts.canWrite(context) }
            var button by remember(tick) { mutableStateOf(if (write) prefs.shortcutButton else Shortcuts.button(context)) }
            var keys by remember(tick) { mutableStateOf(if (write) prefs.shortcutKeys else Shortcuts.keys(context)) }
            val settings = { Perms.openSettings(context, Perms.Kind.CAPTURE) }
            SwitchRow("Button in the navigation bar", button, { on ->
                if (write) { button = on; prefs.shortcutButton = on; Shortcuts.apply(context) } else settings()
            }, "The accessibility button next to Back")
            SwitchRow("Side key + volume up", keys, { on ->
                if (write) { keys = on; prefs.shortcutKeys = on; Shortcuts.apply(context) } else settings()
            }, "Samsung's accessibility shortcut")
            if (!write) {
                Text(
                    "To switch these here (and keep them after updates), grant once over adb: " +
                        "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS",
                    style = MaterialTheme.typography.bodySmall, color = c.text2,
                )
            }
            Text(
                "Power + volume down still makes an ordinary system screenshot.",
                style = MaterialTheme.typography.bodySmall, color = c.text2,
            )
            // Android lets apps add a tile (with the user's OK) but not remove
            // or list them: removing is done in the panel's edit mode.
            val tile = remember(tick) { prefs.tileAdded }
            Row(Modifier.fillMaxWidth().heightIn(min = TmDimens.rowComfortable), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = TmDimens.space3)) {
                    Text("Tile in Quick Settings", style = MaterialTheme.typography.bodyLarge, color = c.text)
                    Text(
                        if (tile) "\"Screenshot\" is in the pull-down panel; remove it there (✎ edit)"
                        else "\"Screenshot\" in the pull-down panel",
                        style = MaterialTheme.typography.bodySmall, color = c.text2,
                    )
                }
                if (tile) {
                    StatusPlate("Added", PlateMark.COMPLETE, small = true)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SharpButton("Add", {
                        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(context, CaptureTileService::class.java),
                            "Screenshot",
                            Icon.createWithResource(context, R.drawable.ic_capture),
                            context.mainExecutor,
                        ) { result ->
                            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                            ) prefs.tileAdded = true
                            tick++
                        }
                    })
                }
            }
        }

        Panel(title = "Capture") {
            var format by remember { mutableStateOf(prefs.format) }
            var quality by remember { mutableIntStateOf(prefs.jpegQuality) }
            var crop by remember { mutableStateOf(prefs.crop) }
            var ocr by remember { mutableStateOf(prefs.ocr) }
            Group(title = "Format") {
                Column(Modifier.padding(TmDimens.panelPad), verticalArrangement = Arrangement.spacedBy(TmDimens.space2)) {
                    // Short names, so each fits its cell (centred); the full one below.
                    Segmented(CaptureFormat.entries, format, { format = it; prefs.format = it }, { it.label.substringBefore(' ') })
                    Text(format.label, style = MaterialTheme.typography.bodySmall, color = c.text2)
                    if (format == CaptureFormat.JPEG) {
                        Text("JPEG quality", style = MaterialTheme.typography.labelMedium, color = c.text2)
                        Segmented(listOf(80, 90, 95, 100), quality, { quality = it; prefs.jpegQuality = it }, { "$it" })
                    }
                }
            }
            Group(title = "Crop at first") {
                Column(Modifier.padding(TmDimens.panelPad)) {
                    Segmented(CropMode.entries, crop, { crop = it; prefs.crop = it }, {
                        when (it) {
                            CropMode.NONE -> "Full"
                            CropMode.SYSTEM_BARS -> "No bars"
                            CropMode.APP_WINDOW -> "App only"
                        }
                    })
                    Text(
                        "${crop.label}. Crop on the screenshot's sheet cuts out any part.",
                        style = MaterialTheme.typography.bodySmall, color = c.text2, modifier = Modifier.padding(top = TmDimens.space1),
                    )
                }
            }
            SwitchRow("Recognise text (OCR)", ocr, { ocr = it; prefs.ocr = it }, "On the phone, offline; saved as subdicta:OcrText")
            SwitchRow("Location", location, { location = it; prefs.location = it }, "GPS coordinates in EXIF")
            SwitchRow("Copy to the clipboard", clipboard, { clipboard = it; prefs.clipboard = it }, "Each saved screenshot, ready to paste")
            var onDevice by remember { mutableStateOf(prefs.onDeviceSpeech) }
            SwitchRow(
                "Speech recognition on the phone",
                onDevice,
                { onDevice = it; prefs.onDeviceSpeech = it },
                "Offline, with punctuation; needs the language packs below",
            )
            if (onDevice) {
                SharpButton("Download language packs", {
                    for (l in prefs.languages) {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, l)
                        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                        r.triggerModelDownload(intent)
                        r.destroy()
                    }
                    Toast.makeText(context, "Download requested: ${prefs.languages.joinToString()}", Toast.LENGTH_SHORT).show()
                    tick++
                })
                SpeechPacks(tick, prefs.languages)
            }
            var languages by remember { mutableStateOf(prefs.languages.joinToString(", ")) }
            OutlinedTextField(
                value = languages,
                onValueChange = { languages = it; prefs.languages = it.split(',', ' ').filter(String::isNotBlank) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Dictation languages (first is default)") },
                singleLine = true,
                colors = tmFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        }

        Panel(title = "Buttons after a screenshot") {
            var bar by remember { mutableStateOf(prefs.barActions) }
            Text("Shown under the dictation field.", style = MaterialTheme.typography.bodySmall, color = c.text2)
            for (a in BarAction.entries) {
                CheckRow(a.label, a in bar) { on ->
                    bar = if (on) bar + a else bar - a
                    prefs.barActions = bar
                }
            }
        }

        Panel(title = "Appearance") {
            Segmented(ThemeChoice.entries, theme, onTheme, { it.label })
        }

        Panel(title = "Legacy: system screenshots") {
            SwitchRow(
                "Watch system screenshots",
                listening,
                { on ->
                    listening = on
                    prefs.listening = on
                    if (on) ScreenshotService.start(context) else ScreenshotService.stop(context)
                },
                "After power + volume: a mic button for 4 s; the text goes into a B-Ring patch (<name>.xmp)",
            )
        }

        Panel(title = "Recent screenshots") { RecentList(tick) }

        val version = remember { runCatching { coreVersion() }.getOrElse { "error: ${it.message}" } }
        Text("Subdicta ${BuildConfig.VERSION_NAME} · Rust core $version", style = Tm.text.eyebrow, color = c.text2)
    }
}

/** Which dictation languages the on-device recognizer has installed. */
@Composable
private fun SpeechPacks(tick: Int, languages: List<String>) {
    val context = LocalContext.current
    var line by remember { mutableStateOf("Checking language packs…") }
    LaunchedEffect(tick, languages) {
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        r.checkRecognitionSupport(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM),
            context.mainExecutor,
            object : RecognitionSupportCallback {
                override fun onSupportResult(s: RecognitionSupport) {
                    line = languages.joinToString(" · ") { l ->
                        val state = when {
                            s.installedOnDeviceLanguages.any { it.equals(l, true) } -> "ready"
                            s.pendingOnDeviceLanguages.any { it.equals(l, true) } -> "downloading"
                            s.supportedOnDeviceLanguages.any { it.equals(l, true) } -> "not downloaded"
                            else -> "not available"
                        }
                        "$l: $state"
                    }
                    r.destroy()
                }

                override fun onError(error: Int) {
                    line = "Could not check the language packs ($error)."
                    r.destroy()
                }
            },
        )
    }
    Text(line, style = MaterialTheme.typography.bodySmall, color = Tm.colors.text2)
}

/** The last screenshots with what Subdicta knows about each. */
@Composable
private fun RecentList(tick: Int) {
    val context = LocalContext.current
    val c = Tm.colors
    data class RowData(val name: String, val text: String, val note: String?)
    val rows by produceState(emptyList<RowData>(), tick) {
        value = withContext(Dispatchers.IO) {
            val prefs = context.subdicta.prefs
            prefs.recent.map { path ->
                val name = File(path).name
                runCatching {
                    if (!File(path).exists()) return@runCatching RowData(name, "(file missing)", null)
                    val captured = runCatching { readCapture(path) }.getOrNull()
                    if (captured != null) {
                        return@runCatching RowData(name, captured.dictation ?: "(no text)", captured.sourceAppLabel)
                    }
                    val pending = readPatch(path)
                    val saved = prefs.description(path)
                    val inFile = readDescription(path)
                    when {
                        pending != null -> RowData(name, pending, "patch waiting for B-Ring")
                        saved != null -> RowData(name, saved, "patch taken by B-Ring")
                        inFile != null -> RowData(name, inFile, "in the image file")
                        else -> RowData(name, "(no description)", null)
                    }
                }.getOrElse { RowData(name, "read error: ${it.message}", null) }
            }
        }
    }
    if (rows.isEmpty()) Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = c.text2)
    rows.forEachIndexed { i, r ->
        if (i > 0) RowDivider()
        Column {
            Text(r.name, style = Tm.text.numeric, color = c.text2)
            Text(r.text, style = MaterialTheme.typography.bodySmall, color = c.text)
            if (r.note != null) Text(r.note, style = MaterialTheme.typography.labelSmall, color = c.text2)
        }
    }
}

