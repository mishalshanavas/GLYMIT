package io.glyphcodex

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.flow.first

@Composable
internal fun Accounts(model: Dashboard, updates: AppUpdateState, showUpdateSettings: Boolean) {
    val scroll = rememberScrollState()
    LaunchedEffect(showUpdateSettings) {
        if (showUpdateSettings) {
            snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    Column(
        Modifier.widthIn(max = ScreenWidth).fillMaxSize().verticalScroll(scroll)
            .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        AccountSettings(model)
        if (model.signedIn && !model.expired) {
            Preferences(model)
        }
        SettingsSection("App updates") {
            AppUpdates(updates)
        }
    }
}

@Composable
private fun AccountSettings(model: Dashboard) {
    var signOutId by rememberSaveable { mutableStateOf<String?>(null) }
    val pending = model.accounts.find { it.id == signOutId }
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { signOutId = null },
            title = { Text("Sign out of GLYMIT?") },
            text = { Text("Remove ${pending.label} and its alert records from this phone?") },
            confirmButton = {
                TextButton(enabled = !model.busy, onClick = {
                    signOutId = null
                    model.signOut(pending.id)
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { signOutId = null }) { Text("Cancel") } }
        )
    }
    SettingsSection("Accounts") {
        model.accounts.forEach { account ->
            val active = account.id == model.activeId
            val expired = model.needsLogin(account)
            ListItem(
                headlineContent = { Text(account.label) },
                supportingContent = {
                    Text(when {
                        active && expired -> "Active · Sign in required"
                        expired -> "Sign in required"
                        active -> "Active"
                        else -> "Saved"
                    })
                },
                trailingContent = {
                    TextButton(enabled = !model.busy, onClick = {
                        if (active) signOutId = account.id else model.switchAccount(account.id)
                    }) { Text(if (active) "Sign out" else "Switch") }
                }
            )
        }
        TextButton(enabled = !model.busy, onClick = model::connect) {
            Text(when {
                !model.signedIn -> "Sign in with ChatGPT"
                model.expired -> "Sign in again"
                else -> "Add account"
            })
        }
        if (model.error != null || !model.signedIn) {
            Detail(
                model.error ?: "Sign-in grants Codex access to fetch usage and renew your session.",
                Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun Detail(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        content()
    }
}

@Composable
internal fun Login(model: Dashboard) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Sign in to ChatGPT", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(12.dp))
            if (model.signedIn) {
                Caption("Choose the ChatGPT account you want to add in your browser.")
                Spacer(Modifier.height(12.dp))
            }
            Caption("Enter this code at auth.openai.com, then return here. Keep it private.")
            Spacer(Modifier.height(24.dp))
            Surface(shape = PanelShape) {
                Text(
                    model.code.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    fontWeight = FontWeight.Medium, fontSize = 26.sp, fontFamily = FontFamily.Monospace
                )
            }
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
private fun Preferences(model: Dashboard) {
    val options = model.options
    val strip = model.strip
    val context = LocalContext.current
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val requestNotifications = {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notices.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var brightnessOpen by rememberSaveable { mutableStateOf(false) }
    var alertsOpen by rememberSaveable { mutableStateOf(false) }
    val alerts = listOf(Option.Early, Option.Late, Option.Reset)

    if (strip != null) {
        SettingsSection("Glyph") {
            val status = if (model.enabled && !strip.ready) strip.status else null
            SettingSwitch("Glyph monitoring", model.enabled, status) { enabled ->
                model.enableMonitoring(enabled)
                if (enabled) requestNotifications()
            }
            SettingsAction("Brightness", model.brightness.name) { brightnessOpen = true }
            Preference(options, Option.Auto, "Show the window with the least quota left")
            Preference(options, Option.Saver, "Limit flip detection after 30 seconds locked")
            SettingsAction("Add Quick Settings tile") { requestGlyphTile(context) }
        }
    }

    SettingsSection("Usage") {
        Preference(options, Option.Left)
        val count = alerts.count { options[it] }
        SettingsAction("Alerts", if (count == 0) "Off" else "$count enabled") { alertsOpen = true }
    }

    if (brightnessOpen && strip != null) {
        BrightnessDialog(
            selected = model.brightness,
            onSelect = {
                model.selectBrightness(it)
                brightnessOpen = false
            },
            onDismiss = { brightnessOpen = false }
        )
    }
    if (alertsOpen) {
        AlertDialog(
            onDismissRequest = { alertsOpen = false },
            title = { Text("Quota alerts") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    alerts.forEach { Preference(options, it, onEnable = requestNotifications) }
                }
            },
            confirmButton = { TextButton(onClick = { alertsOpen = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun SettingsAction(title: String, value: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = value?.let { { Text(it) } },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
    )
}

@Composable
private fun BrightnessDialog(selected: Brightness, onSelect: (Brightness) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Glyph brightness") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Brightness.entries.forEach { brightness ->
                    val active = selected == brightness
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(active, role = Role.RadioButton) { onSelect(brightness) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = active, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(brightness.name, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun Preference(
    options: Options,
    option: Option,
    supporting: String? = null,
    onEnable: () -> Unit = {}
) {
    SettingSwitch(option.title, options[option], supporting) { enabled ->
        options.set(option, enabled)
        if (enabled) onEnable()
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    checked: Boolean,
    supporting: String? = null,
    onToggle: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onToggle)
    )
}
