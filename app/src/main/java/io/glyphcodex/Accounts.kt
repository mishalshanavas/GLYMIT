package io.glyphcodex

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
            .padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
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
    val active = model.accounts.find { it.id == model.activeId }
    if (active != null) {
        SettingsCard {
            ListItem(
                headlineContent = { Text(active.label, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text(if (model.expired) "Sign in required" else "Active account") },
                leadingContent = {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            SettingIcon(Icons.Default.Person)
                        }
                    }
                },
                trailingContent = {
                    TextButton(enabled = !model.busy, onClick = { signOutId = active.id }) {
                        Text("Sign out")
                    }
                },
                colors = settingsRowColors()
            )
        }
    }
    SettingsSection("Accounts") {
        model.accounts.filter { it.id != model.activeId }.forEach { account ->
            ListItem(
                headlineContent = { Text(account.label) },
                supportingContent = { Text(if (model.needsLogin(account)) "Sign in required" else "Saved") },
                leadingContent = { SettingIcon(Icons.Default.Person) },
                trailingContent = {
                    Row {
                        TextButton(enabled = !model.busy, onClick = {
                            if (model.needsLogin(account) && !account.unavailable) model.connect(account.id)
                            else model.switchAccount(account.id)
                        }) { Text(if (model.needsLogin(account) && !account.unavailable) "Sign in" else "Switch") }
                        IconButton(enabled = !model.busy, onClick = { signOutId = account.id }) {
                            Icon(Icons.Default.Delete, "Remove ${account.label} from this phone")
                        }
                    }
                },
                colors = settingsRowColors()
            )
            SettingsDivider()
        }
        SettingsAction(
            title = when {
                !model.signedIn -> "Sign in with ChatGPT"
                model.expired -> "Sign in again"
                else -> "Add account"
            },
            icon = Icons.Default.Add,
            enabled = !model.busy,
            onClick = { model.connect() }
        )
        if (model.expired) {
            SettingsAction("Add a different account", Icons.Default.Add, enabled = !model.busy) {
                model.connect(null)
            }
        }
        if (active?.unavailable == true) {
            Caption("This saved session cannot be read. Sign in to add the account again, then remove the old entry.")
        }
        if (model.error != null || !model.signedIn) {
            Text(
                model.error ?: "Sign-in grants Codex access to fetch usage and renew your session.",
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingsCard(content)
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val palette = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceContainerLowest
    ) {
        Column(content = content)
    }
}

@Composable
internal fun settingsRowColors() = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 52.dp, end = 16.dp))
}

@Composable
internal fun SettingIcon(icon: ImageVector) {
    Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            model.loginAccountLabel?.let {
                Caption("Choose $it in your browser to renew this account.")
                Spacer(Modifier.height(12.dp))
            }
            Caption("Paste the code on OpenAI’s page, approve access, then return to GLYMIT.")
            Spacer(Modifier.height(12.dp))
            Caption(model.loginStatus ?: "Waiting for approval · ${resetLabel(model.loginExpires, model.now, true).replace("Resets", "Code expires")}")
            Spacer(Modifier.height(24.dp))
            Surface(shape = PanelShape) {
                Text(
                    model.code.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    fontWeight = FontWeight.Medium, fontSize = 26.sp, fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(28.dp))
            Action("Open OpenAI sign-in") {
                val code = model.code ?: return@Action
                copyDeviceCode(context, code)
                failed = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, LOGIN_URL.toUri())) }.isFailure
            }
            TextButton(onClick = { model.code?.let { copyDeviceCode(context, it) } }) {
                Text("Copy code")
            }
            TextButton(onClick = model::cancelLogin) { Text("Cancel") }
            Spacer(Modifier.height(16.dp))
            Caption(if (failed) "Code copied. Open $LOGIN_URL in your browser."
                else "This grants Codex access. GLYMIT only checks usage and renews your encrypted session.")
        }
    }
}

private fun copyDeviceCode(context: Context, code: String) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("OpenAI device code", code))
}

@Composable
private fun Preferences(model: Dashboard) {
    val options = model.options
    val strip = model.strip
    val context = LocalContext.current
    var alertDelivery by remember { mutableStateOf(options.alertDelivery()) }
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        alertDelivery = options.alertDelivery()
    }
    val activity = context as MainActivity
    DisposableEffect(activity, options) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) alertDelivery = options.alertDelivery()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    val requestNotifications = {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notices.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var brightnessOpen by rememberSaveable { mutableStateOf(false) }
    var glyphWindowOpen by rememberSaveable { mutableStateOf(false) }
    var alertsOpen by rememberSaveable { mutableStateOf(false) }
    val alerts = listOf(Option.Early, Option.Late, Option.Reset)

    if (strip != null) {
        SettingsSection("Glyph") {
            val app = context.applicationContext as GlyphApp
            val status = when {
                !model.enabled -> "Off"
                app.monitoringError != null -> app.monitoringError
                !strip.ready -> strip.status
                app.running -> "Running"
                else -> "Starting…"
            }
            SettingSwitch("Glyph monitoring", model.enabled, status, Icons.Default.Settings, model::enableMonitoring)
            if (app.monitoringError != null) {
                SettingsAction("Retry Glyph monitoring", Icons.Default.Refresh) { app.syncMonitoring() }
            }
            SettingsDivider()
            SettingsAction("Brightness", Icons.Default.Star, model.brightness.name) { brightnessOpen = true }
            SettingsDivider()
            Preference(options, Option.Auto, "Show the window with the least quota left", Icons.Default.Refresh)
            if (!options[Option.Auto]) {
                SettingsAction("Glyph window", Icons.Default.Refresh, model.title(model.manualPage)) {
                    glyphWindowOpen = true
                }
            }
            SettingsDivider()
            Preference(options, Option.Saver, "Limit flip detection after 30 seconds locked", Icons.Default.Lock)
            SettingsDivider()
            SettingsAction("Add Quick Settings tile", Icons.Default.Add) { requestGlyphTile(context) }
        }
    }

    SettingsSection("Usage") {
        Preference(options, Option.Left, icon = Icons.Default.Check)
        SettingsDivider()
        val count = alerts.count { options[it] }
        val summary = when {
            count == 0 -> "Off"
            !alertDelivery -> "Blocked by Android"
            else -> "$count enabled"
        }
        SettingsAction("Alerts", Icons.Default.Notifications, summary) { alertsOpen = true }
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
    if (glyphWindowOpen) {
        AlertDialog(
            onDismissRequest = { glyphWindowOpen = false },
            title = { Text("Glyph window") },
            text = {
                Column(Modifier.selectableGroup()) {
                    for (page in listOf(Page.Daily, Page.Weekly)) {
                        val selected = page == model.manualPage
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton) {
                                model.selectGlyphWindow(page)
                                glyphWindowOpen = false
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(if (page == Page.Daily && model.window(page) == null) "Short-term" else model.title(page))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { glyphWindowOpen = false }) { Text("Cancel") } }
        )
    }
    if (alertsOpen) {
        AlertDialog(
            onDismissRequest = { alertsOpen = false },
            title = { Text("Quota alerts") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    alerts.forEach { Preference(options, it, onEnable = requestNotifications) }
                    Caption("Background checks run about every 15 minutes when Android allows them. Checks run more often while GLYMIT is open or monitoring.")
                    if (!alertDelivery) {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }) { Text("Open Android notification settings") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { alertsOpen = false }) { Text("Done") } }
        )
    }
}

@Composable
internal fun SettingsAction(
    title: String,
    icon: ImageVector,
    value: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(title, color = if (enabled) palette.onSurface else palette.onSurfaceVariant) },
        leadingContent = { SettingIcon(icon) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant) }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = palette.onSurfaceVariant)
            }
        },
        colors = settingsRowColors(),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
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
    icon: ImageVector? = null,
    onEnable: () -> Unit = {}
) {
    SettingSwitch(option.title, options[option], supporting, icon) { enabled ->
        options.set(option, enabled)
        if (enabled) onEnable()
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    checked: Boolean,
    supporting: String? = null,
    icon: ImageVector? = null,
    onToggle: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = icon?.let { { SettingIcon(it) } },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        colors = if (icon == null) ListItemDefaults.colors(containerColor = Color.Transparent)
        else settingsRowColors(),
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onToggle)
    )
}
