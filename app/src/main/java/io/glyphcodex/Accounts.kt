package io.glyphcodex

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Accounts(model: Dashboard, strip: GlyphStrip, sensor: Boolean) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Sign out on this phone?") },
        confirmButton = { TextButton(onClick = { confirm = false; model.signOut() }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
    Column(Modifier.widthIn(max = 470.dp).fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 28.dp, vertical = 36.dp)) {
        Text("Accounts", fontSize = 29.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(26.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ChatGPT", fontWeight = FontWeight.Medium)
                Detail(when {
                    model.expired -> "Session expired"
                    model.signedIn -> "Connected"
                    else -> "Signed out"
                })
            }
            TextButton(enabled = model.canRequest, onClick = {
                if (model.signedIn && !model.expired) model.refresh()
                else model.connect()
            }) {
                Text(when {
                    model.busy -> "Please wait…"
                    model.expired -> "Sign in again"
                    model.rateLimited -> "Try later"
                    model.signedIn -> "Refresh"
                    else -> "Sign in"
                })
            }
        }
        model.error?.let { Detail(it) }
        if (!model.signedIn || model.expired) {
            Detail("Sign-in grants Codex access. GLYMIT only reads usage and renews your session. Credentials are encrypted on this phone.")
        }
        HorizontalDivider(Modifier.padding(vertical = 24.dp))
        Text("Glyph", fontWeight = FontWeight.Medium)
        Detail(if (sensor) strip.status else "Motion sensor unavailable")
        Spacer(Modifier.height(24.dp))
        BrightnessPicker(model)
        Spacer(Modifier.height(16.dp))
        if (model.signedIn) {
            if (!model.expired) MonitoringSettings(model, sensor && strip.supported)
            if (!model.expired) Preferences(model)
            HorizontalDivider(Modifier.padding(vertical = 20.dp))
            TextButton(onClick = { confirm = true }, enabled = !model.busy) { Text("Sign out") }
        }
        Spacer(Modifier.height(12.dp))
        Detail("GLYMIT ${BuildConfig.VERSION_NAME}")
    }
}

@Composable
private fun Detail(value: String) {
    Text(value, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BrightnessPicker(model: Dashboard) {
    val colors = MaterialTheme.colorScheme
    Text("Brightness")
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(16.dp))
        .background(colors.outlineVariant).padding(4.dp)) {
        Brightness.entries.forEach { preset ->
            val selected = model.brightness == preset
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .background(if (selected) colors.primary else colors.outlineVariant)
                .selectable(selected, role = Role.RadioButton, onClick = { model.selectBrightness(preset) }),
                contentAlignment = Alignment.Center) {
                Text(preset.name, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = if (selected) colors.onPrimary else colors.onSurface)
            }
        }
    }
}

@Composable
internal fun Login(model: Dashboard) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Caption("Enter this code at auth.openai.com and return here. Never share it.")
            Spacer(Modifier.height(20.dp))
            Text(model.code.orEmpty(), fontWeight = FontWeight.Medium, fontSize = 34.sp)
            Spacer(Modifier.height(28.dp))
            Action("Open OpenAI sign-in") {
                failed = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, LOGIN_URL.toUri())) }.isFailure
            }
            TextButton(onClick = model::cancelLogin) { Text("Cancel") }
            Spacer(Modifier.height(16.dp))
            Caption(if (failed) "Open $LOGIN_URL in your browser."
                else "This grants Codex access. GLYMIT only checks usage and renews your encrypted session.")
        }
    }
}

@Composable
private fun MonitoringSettings(model: Dashboard, supported: Boolean) {
    val context = LocalContext.current
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Row(Modifier.fillMaxWidth().toggleable(value = model.enabled, enabled = supported, role = Role.Switch,
        onValueChange = { enabled ->
            model.enableMonitoring(enabled)
            if (enabled && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                notices.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }), verticalAlignment = Alignment.CenterVertically) {
        Text("Glyph monitoring", Modifier.weight(1f))
        Switch(checked = model.enabled, onCheckedChange = null, enabled = supported)
    }
    Spacer(Modifier.height(8.dp))
    Detail(if (model.enabled) {
        "${model.title(model.monitoredPage)} · Flip in any app or while locked. Monitoring uses extra battery."
    } else "Turn on to show usage when you flip your phone.")
    TextButton(onClick = { requestGlyphTile(context) }) { Text("Add Quick Settings tile") }
}

@Composable
private fun Preferences(model: Dashboard) {
    val options = model.options
    val context = LocalContext.current
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val today = java.time.LocalDate.now()
    HorizontalDivider(Modifier.padding(vertical = 18.dp))
    Text("Allowances", fontWeight = FontWeight.Medium)
    for (page in listOf(Page.Daily,Page.Weekly)) {
        val w = model.window(page) ?: continue
        if (model.fresh(w)) {
            Spacer(Modifier.height(12.dp))
            Text("${w.shortName()} · ${usageLabel(w.amount(true).toFloat())} left")
            Detail("${resetLabel(w.reset, model.now)} · ${exactTime(w.reset)}")
        }
    }
    Spacer(Modifier.height(12.dp))
    for (key in Option.entries) {
        if (key == Option.Early || key == Option.History) {
            HorizontalDivider(Modifier.padding(vertical = 18.dp))
            if (key == Option.Early) {
                Text("Alerts", fontWeight = FontWeight.Medium)
                Detail("Three pulses on the next face-down display within two minutes of crossing a threshold.")
            }
        }
        val checked = options[key]
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch,
            onValueChange = { enabled ->
                options.set(key,enabled)
                if (enabled && key in listOf(Option.Early,Option.Late,Option.Reset) &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    notices.launch(Manifest.permission.POST_NOTIFICATIONS)
            }),verticalAlignment = Alignment.CenterVertically) {
            Text(key.title,Modifier.weight(1f))
            Switch(checked,onCheckedChange = null)
        }
        if (checked) when (key) {
            Option.Auto -> Detail("Glyph follows ${model.title(model.monitoredPage)} · least remaining")
            Option.Saver -> Detail("After 30 seconds locked, new flips may wait until the phone wakes.")
            Option.Pocket -> Detail("Place the phone flat and still for 1.2 seconds.")
            Option.History -> {
                Detail("Highest usage across both limits each day. A dash means no reading. Turn off to erase.")
                val days = remember(model.reading, today) { options.days() }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    for (n in 6 downTo 0) {
                        val day = today.minusDays(n.toLong())
                        val peak = days[day.toEpochDay()]
                        Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(peak?.let { "$it%" } ?: "–",fontSize = 11.sp)
                            Box(Modifier.height(68.dp).width(10.dp),contentAlignment = Alignment.BottomCenter) {
                                if (peak != null) Box(Modifier.fillMaxWidth().fillMaxHeight(peak / 100f)
                                    .background(MaterialTheme.colorScheme.onSurface,RoundedCornerShape(4.dp)))
                            }
                            Detail(day.dayOfMonth.toString())
                        }
                    }
                }
            }
            else -> Unit
        }
    }
}
