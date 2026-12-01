package io.github.hipotures.subdicta

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.hipotures.subdicta.ffi.coreVersion
import io.github.hipotures.subdicta.ffi.readDescription
import io.github.hipotures.subdicta.watch.ScreenshotService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Setup and diagnostics only: permissions, the on/off switch, the last screenshots. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Panel() }
            }
        }
    }
}

private val Ok = Color(0xFF2E7D32)
private val Missing = Color(0xFFC62828)

@Composable
private fun Panel() {
    val context = LocalContext.current
    val app = context.subdicta
    // Bumped on resume (back from a settings screen) to re-read everything.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        if (app.prefs.listening) ScreenshotService.start(context)
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Denied for good: the system no longer shows the dialog; go to app settings.
        if (!granted) context.startActivity(Perms.appDetails(context))
        tick++
    }
    val perms = remember(tick) { Perms.all(context) }
    var listening by remember { mutableStateOf(app.prefs.listening) }

    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Subdicta", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Po zrzucie ekranu pojawia się przycisk mikrofonu; podyktowany opis trafia do XMP pliku.",
            style = MaterialTheme.typography.bodySmall,
        )

        Section("Uprawnienia")
        for (p in perms) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.label)
                    if (!p.required) Text("zalecane", style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    if (p.granted) "TAK" else "NIE",
                    color = if (p.granted) Ok else Missing,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                OutlinedButton(onClick = {
                    val runtime = Perms.runtimePermission(p.kind)
                    if (runtime != null && !p.granted) ask.launch(runtime) else Perms.openSettings(context, p.kind)
                }) { Text("Ustaw") }
            }
        }

        Section("Nasłuchiwanie")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (listening) "Włączone" else "Wyłączone", Modifier.weight(1f))
            Switch(checked = listening, onCheckedChange = { on ->
                app.prefs.listening = on
                listening = on
                if (on) ScreenshotService.start(context) else ScreenshotService.stop(context)
            })
        }
        val missing = perms.filter { it.required && !it.granted }
        if (listening && missing.isNotEmpty()) {
            Text(
                "Brakuje: " + missing.joinToString { it.label },
                color = Missing,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Section("Ostatnie screenshoty")
        RecentList(tick)

        Spacer(Modifier.height(16.dp))
        val version = remember { runCatching { coreVersion() }.getOrElse { "błąd: ${it.message}" } }
        Text("rdzeń Rust: $version", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
    HorizontalDivider()
}

/** The last screenshots with the description read back from the file itself (via Rust). */
@Composable
private fun RecentList(tick: Int) {
    val context = LocalContext.current
    val rows by produceState(emptyList<Pair<String, String>>(), tick) {
        value = withContext(Dispatchers.IO) {
            context.subdicta.prefs.recent.map { path ->
                path to when {
                    !File(path).exists() -> "(plik nie istnieje)"
                    else -> runCatching { readDescription(path) ?: "(brak opisu)" }
                        .getOrElse { "błąd odczytu: ${it.message}" }
                }
            }
        }
    }
    if (rows.isEmpty()) Text("Jeszcze nic.", style = MaterialTheme.typography.bodySmall)
    for ((path, description) in rows) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(File(path).name, style = MaterialTheme.typography.labelMedium)
                Text(description)
            }
        }
    }
}
