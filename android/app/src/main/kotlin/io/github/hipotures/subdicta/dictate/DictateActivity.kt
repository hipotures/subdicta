package io.github.hipotures.subdicta.dictate

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.hipotures.subdicta.BarAction
import io.github.hipotures.subdicta.CropMode
import io.github.hipotures.subdicta.Perms
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.capture.Capture
import io.github.hipotures.subdicta.capture.CaptureService
import io.github.hipotures.subdicta.capture.Ocr
import io.github.hipotures.subdicta.subdicta
import io.github.hipotures.subdicta.ui.Panel
import io.github.hipotures.subdicta.ui.SharpButton
import io.github.hipotures.subdicta.ui.SubdictaTheme
import io.github.hipotures.subdicta.ui.tmFieldColors
import themechanics.compose.Tm
import themechanics.compose.TmDimens
import java.io.File

/**
 * The dictation sheet. An Activity (not an overlay) because Android only lets
 * a visible app use the microphone. Starts listening at once; the text can be
 * corrected by hand.
 *
 * Two kinds of target:
 * - a capture Subdicta took itself ([startCapture]): "Save" writes the
 *   screenshot with the text in its metadata; "Skip", Back or a tap outside
 *   writes it without text; the bar can cut out a part (Crop), share, edit, copy
 *   the OCR text or discard it.
 * - a system screenshot (legacy watcher, [start]): "Save" writes a B-Ring
 *   metadata patch next to it; "Cancel" leaves it alone.
 */
class DictateActivity : ComponentActivity() {
    private var capture: Capture? = null
    private var path: String? = null
    private lateinit var dictation: Dictation
    private var closed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        capture = intent.getLongExtra(EXTRA_CAPTURE, -1L).takeIf { it >= 0 }?.let { Capture.get(it) }
        path = intent.getStringExtra(EXTRA_PATH)
        if (capture == null && path == null) return finish()
        Log.i(TAG, "dictation opened for ${capture?.id ?: path}")
        val prefs = subdicta.prefs
        dictation = Dictation(this, prefs.languages, prefs.onDeviceSpeech)
        capture?.let { dictation.prefill(it.draft) }
        enableEdgeToEdge()
        setContent { SubdictaTheme(prefs.theme) { Sheet() } }
        if (Perms.runtime(this, Manifest.permission.RECORD_AUDIO)) dictation.start()
        else dictation.stop("No microphone permission — type instead.")
    }

    override fun onDestroy() {
        dictation.destroy()
        // Left without a choice (Home, another app): a capture is still kept.
        if (!closed) skip()
        super.onDestroy()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Sheet() {
        val c = Tm.colors
        val cap = capture
        // Bumped when the kept area changes, for the preview.
        var area by remember { mutableStateOf(cap?.area()) }
        var cropping by remember { mutableStateOf(false) }
        val actions = remember { subdicta.prefs.barActions }
        if (cap != null && cropping) {
            BackHandler { cropping = false }
            CropView(
                cap.full,
                cap.area(),
                presets = listOf(
                    "Full" to cap.crops.getValue(CropMode.NONE),
                    "No bars" to cap.crops.getValue(CropMode.SYSTEM_BARS),
                    "App" to cap.crops.getValue(CropMode.APP_WINDOW),
                ),
                onDone = { r ->
                    // A preset chosen as is stays that mode (crop names in the metadata).
                    val mode = cap.crops.entries.firstOrNull { it.value == r }?.key
                    if (mode != null) { cap.crop = mode; cap.manual = null } else cap.manual = r
                    if (cap.area() != area) {
                        if (subdicta.prefs.ocr) cap.ocr = Ocr.recognizeTall(cap.cropped(), SCREEN_PART)
                        area = cap.area()
                    }
                    cropping = false
                },
                onCancel = { cropping = false },
            )
            return
        }
        BackHandler { if (cap != null) skip() else cancel() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(remember { MutableInteractionSource() }, indication = null) {
                    if (cap != null) skip() else cancel()
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding()
                    // Taps on the sheet itself do not count as "outside".
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            ) {
                val title = when {
                    cap != null -> listOfNotNull("Screenshot", cap.sourceAppLabel).joinToString(" · ")
                    else -> File(path!!).name
                }
                Panel(Modifier.border(TmDimens.bw1, c.line1, RectangleShape), title = title) {
                    // With the keyboard up there is no room for the preview.
                    if (cap != null && !WindowInsets.isImeVisible) {
                        val preview = remember(area) { cap.cropped().asImageBitmap() }
                        Image(
                            preview,
                            "Screenshot preview",
                            Modifier.fillMaxWidth().heightIn(max = 160.dp).border(TmDimens.bw3, c.line3),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Text(dictation.status, style = MaterialTheme.typography.bodySmall, color = c.text2)
                    OutlinedTextField(
                        value = dictation.text,
                        onValueChange = { v ->
                            // Enter saves (as before); the keyboard's newline never lands in the text.
                            if (v.text.count { it == '\n' } > dictation.text.text.count { it == '\n' }) save()
                            else dictation.edit(v)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Why this screenshot?") },
                        maxLines = 6,
                        colors = tmFieldColors(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                    )
                    val bar = if (cap != null) BarAction.entries.filter { it in actions } else listOf(BarAction.LANGUAGE)
                    if (bar.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(TmDimens.space2)) {
                            for (a in bar) {
                                when (a) {
                                    BarAction.CROP -> SharpButton("Crop", { cropping = true })
                                    BarAction.LANGUAGE -> SharpButton(dictation.language, dictation::nextLanguage)
                                    BarAction.SHARE -> SharpButton("Share", { save(then = After.SHARE) })
                                    BarAction.EDIT -> SharpButton("Edit", { save(then = After.EDIT) })
                                    BarAction.COPY_TEXT -> SharpButton("Copy text", ::copyOcr)
                                    BarAction.LONG -> if (cap != null && cap.frames == 1) SharpButton("Long", ::longShot)
                                    BarAction.DISCARD -> SharpButton("Discard", ::discard, danger = true)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TmDimens.space2), verticalAlignment = Alignment.CenterVertically) {
                        SharpButton(
                            when {
                                dictation.listening -> "Pause"
                                dictation.text.text.isBlank() -> "Mic"
                                else -> "Resume"
                            },
                            dictation::toggle,
                        )
                        Spacer(Modifier.weight(1f))
                        if (cap != null) SharpButton("Skip", ::skip) else SharpButton("Cancel", ::cancel)
                        SharpButton("Save", { save() }, primary = true)
                    }
                }
            }
        }
    }

    private enum class After { NOTHING, SHARE, EDIT }

    private fun save(then: After = After.NOTHING) {
        if (closed) return
        val text = dictation.text.text.trim()
        val cap = capture
        if (cap != null) {
            finishCapture(cap, text, then)
        } else {
            if (text.isNotEmpty()) subdicta.saveDescription(path!!, text)
        }
        close()
    }

    /** A capture without text (the screenshot is still saved). */
    private fun skip() {
        if (closed) return
        capture?.let { finishCapture(it, "", After.NOTHING) }
        close()
    }

    private fun cancel() = close()

    /** The sheet goes; the service scrolls the app, stitches and opens it again. */
    private fun longShot() {
        val cap = capture ?: return
        val service = CaptureService.instance
        if (service == null) {
            Toast.makeText(this, "Subdicta's screenshot service is off", Toast.LENGTH_SHORT).show()
            return
        }
        cap.draft = dictation.text.text
        close()
        service.longShot(cap.id)
    }

    private fun discard() {
        capture?.let { Capture.remove(it.id) }
        Toast.makeText(this, "Screenshot discarded", Toast.LENGTH_SHORT).show()
        close()
    }

    private fun copyOcr() {
        val cap = capture ?: return
        val app = subdicta
        app.io.execute {
            val text = runCatching { cap.ocr.get() }.getOrNull()?.text
            app.main.post {
                if (text == null) {
                    Toast.makeText(app, "No text found", Toast.LENGTH_SHORT).show()
                } else {
                    app.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Screenshot text", text))
                }
            }
        }
    }

    private fun finishCapture(cap: Capture, text: String, then: After) {
        val app = subdicta
        val language = dictation.usedLanguage ?: dictation.language
        Capture.remove(cap.id)
        app.io.execute {
            val result = runCatching { cap.finish(app, text.ifEmpty { null }, language) }
            result.exceptionOrNull()?.let { Log.e(TAG, "capture ${cap.id}", it) }
            app.main.post {
                result.fold(
                    { uri ->
                        val copied = app.prefs.clipboard && runCatching {
                            app.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newUri(app.contentResolver, "Screenshot", uri))
                        }.onFailure { Log.w(TAG, "clipboard", it) }.isSuccess
                        val what = if (text.isEmpty()) "Screenshot saved" else "Screenshot saved with text"
                        Toast.makeText(app, if (copied) "$what and copied" else what, Toast.LENGTH_SHORT).show()
                        val mime = cap.format.mime
                        val intent = when (then) {
                            After.NOTHING -> null
                            After.SHARE -> Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            After.EDIT -> Intent(Intent.ACTION_EDIT).setDataAndType(uri, mime)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        }
                        intent?.let {
                            runCatching {
                                app.startActivity(Intent.createChooser(it, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    },
                    { Toast.makeText(app, "Not saved: ${it.message}", Toast.LENGTH_LONG).show() },
                )
            }
        }
    }

    private fun close() {
        closed = true
        dictation.destroy()
        finishAndRemoveTask()
    }

    companion object {
        private const val EXTRA_PATH = "path"
        private const val EXTRA_CAPTURE = "capture"
        /** OCR of a long screenshot goes in parts of about a screen. */
        private const val SCREEN_PART = 2400

        /** For a system screenshot (legacy watcher): the text becomes a patch. */
        fun start(context: Context, path: String) = launch(context, Intent().putExtra(EXTRA_PATH, path))

        /** For a capture held in memory ([Capture.put]). */
        fun startCapture(context: Context, id: Long) = launch(context, Intent().putExtra(EXTRA_CAPTURE, id))

        private fun launch(context: Context, extras: Intent) {
            context.startActivity(
                Intent(context, DictateActivity::class.java)
                    .putExtras(extras)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }
}
