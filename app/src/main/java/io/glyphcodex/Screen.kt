package io.glyphcodex

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val light = lightColorScheme(
    background = Color.White,
    surface = Color.White,
    onBackground = Color(0xFF151515),
    onSurface = Color(0xFF151515),
    onSurfaceVariant = Color(0xFF5F5F5F),
    primary = Color(0xFF171717),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFF252525),
    onSecondaryContainer = Color.White,
    inverseSurface = Color(0xFF252525),
    inverseOnSurface = Color(0xFFF4F4F4),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F5F7),
    surfaceContainerHigh = Color(0xFFEAEAEA),
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFDCDCDC)
)
private val dark = darkColorScheme(
    background = Color(0xFF101010),
    surface = Color(0xFF101010),
    onBackground = Color(0xFFF1F1F1),
    onSurface = Color(0xFFF1F1F1),
    onSurfaceVariant = Color(0xFFAEAEAE),
    primary = Color(0xFFF1F1F1),
    onPrimary = Color(0xFF171717),
    secondaryContainer = Color(0xFFEAEAEA),
    onSecondaryContainer = Color(0xFF171717),
    inverseSurface = Color(0xFFEAEAEA),
    inverseOnSurface = Color(0xFF171717),
    surfaceContainerLowest = Color(0xFF1C1C1E),
    surfaceContainerLow = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF262626),
    outline = Color(0xFF898989),
    outlineVariant = Color(0xFF393939)
)
internal val ScreenWidth = 520.dp

private val typography = Typography(
    headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
)
internal val PanelShape = RoundedCornerShape(24.dp)

@Composable
internal fun Screen(model: Dashboard, flipped: Boolean, updates: AppUpdateState) {
    var showUpdateSettings by rememberSaveable { mutableStateOf(false) }
    if (flipped) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val settings = model.page == Page.Accounts
    val closeSettings = {
        showUpdateSettings = false
        model.select(model.allowancePage)
    }
    BackHandler(settings || model.code != null) {
        if (model.code != null) model.cancelLogin() else closeSettings()
    }
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = typography) {
        val update = updates.release
        if (updates.startupPrompt && update != null && model.code == null) {
            AlertDialog(
                onDismissRequest = updates::dismissPrompt,
                title = { Text("GLYMIT update available") },
                text = { Text("GLYMIT ${update.version} is ready to download.") },
                confirmButton = {
                    TextButton(onClick = {
                        updates.dismissPrompt()
                        showUpdateSettings = true
                        model.select(Page.Accounts)
                    }) { Text("View update") }
                },
                dismissButton = {
                    TextButton(onClick = updates::dismissPrompt) { Text("Later") }
                }
            )
        }
        Surface(Modifier.fillMaxSize(), color = if (settings && model.code == null) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    model.code != null -> Login(model)
                    settings -> {
                        Header(model, closeSettings)
                        Accounts(model, updates, showUpdateSettings)
                    }
                    else -> {
                        Header(model) { model.select(Page.Accounts) }
                        if (model.loadingAccounts) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else if (model.signedIn && !model.expired) {
                            Allowances(model)
                        } else {
                            Welcome(model)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Header(model: Dashboard, navigate: () -> Unit) {
    val settings = model.page == Page.Accounts
    val modifier = Modifier.widthIn(max = ScreenWidth).fillMaxWidth()
    val insets = WindowInsets(0, 0, 0, 0)
    if (settings) {
        CenterAlignedTopAppBar(
            title = {
                Text("Settings", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            },
            modifier = modifier,
            navigationIcon = {
                IconButton(onClick = navigate) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to usage")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            windowInsets = insets
        )
        return
    }
    TopAppBar(
        title = {
            val account = model.activeAccount
            if (account != null) {
                TextButton(onClick = navigate) {
                    Text(account.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(
                    "GLYMIT", Modifier.padding(start = 8.dp), fontSize = 16.sp,
                    letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold
                )
            }
        },
        modifier = modifier,
        actions = {
            if (model.signedIn && !model.expired) {
                if (model.refreshing) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                } else {
                    IconButton(onClick = model::refresh, enabled = model.canRequest) {
                        Icon(Icons.Default.Refresh, "Refresh usage", Modifier.size(20.dp))
                    }
                }
            }
            IconButton(onClick = navigate) { Icon(Icons.Default.Settings, "Settings", Modifier.size(20.dp)) }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        windowInsets = insets
    )
}

@Composable
private fun Welcome(model: Dashboard) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (model.busy) "Connecting…" else if (model.expired) "Session expired" else "Connect to Codex",
                Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(12.dp))
            Caption("Check your remaining quota and reset times on your phone.")
            Spacer(Modifier.height(28.dp))
            Action(when {
                model.busy -> "Connecting…"
                model.expired -> "Sign in again"
                else -> "Sign in with ChatGPT"
            },
                enabled = !model.busy, onClick = { model.connect() })
            if (model.accounts.size > 1) {
                TextButton(onClick = { model.select(Page.Accounts) }) { Text("Switch account") }
            }
            Spacer(Modifier.height(16.dp))
            Caption(model.error ?: "Sign-in grants Codex access. GLYMIT only checks usage and renews your session.")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.Allowances(model: Dashboard) {
    val pages = listOf(Page.Daily, Page.Weekly)
    val target = model.allowancePage
    val pager = rememberPagerState(initialPage = pages.indexOf(target)) { pages.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager, target) {
        val index = pages.indexOf(target)
        if (pager.settledPage != index) pager.scrollToPage(index)
        snapshotFlow { pager.settledPage }.collect { settled ->
            if (model.allowancePage == target) model.select(pages[settled])
        }
    }
    fun navigate(index: Int) {
        scope.launch {
            pager.animateScrollToPage(
                index, animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }
    HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { index ->
        Usage(model, pages[index]) { navigate(1 - index) }
    }
    SecondaryTabRow(
        selectedTabIndex = pager.currentPage,
        modifier = Modifier.widthIn(max = ScreenWidth).fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        containerColor = MaterialTheme.colorScheme.background,
        divider = {},
        indicator = {
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(pager.currentPage, matchContentSize = true),
                height = 2.dp
            )
        }
    ) {
        pages.forEachIndexed { index, page ->
            Tab(
                selected = pager.currentPage == index,
                onClick = { navigate(index) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(model.title(page), style = MaterialTheme.typography.labelLarge) }
            )
        }
    }
}

@Composable
private fun Usage(model: Dashboard, page: Page, showOther: () -> Unit) {
    val window = model.window(page)
    val other = if (page == Page.Daily) Page.Weekly else Page.Daily
    Box(Modifier.fillMaxSize(), contentAlignment = BiasAlignment(0f, -0.16f)) {
        Column(
            Modifier.widthIn(max = ScreenWidth).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            if (window == null || !model.fresh(window)) {
                AllowancePlaceholder(model, page, other, showOther)
                LastUpdated(model)
                return@Column
            }

            val remaining = model.options[Option.Left]
            val amount = window.amount(remaining)
            val limitReached = window.used >= 100.0
            val strip = model.strip
            val status = when {
                model.quotaError != null -> model.quotaError
                model.error != null -> model.error
                strip == null -> null
                !model.enabled -> "Glyph monitoring is off"
                !strip.ready -> strip.status
                model.monitoredPage != page -> "Glyph follows ${model.title(model.monitoredPage)}"
                else -> null
            }

            Text(
                when {
                    limitReached -> "Quota limit reached"
                    remaining -> "Quota remaining"
                    else -> "Quota used"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            QuotaValue(amount)
            if (strip == null) {
                LinearProgressIndicator(
                    progress = { amount.toFloat() / 100 },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    trackColor = MaterialTheme.colorScheme.outlineVariant
                )
            } else {
                Meter(amount, strip.segments)
            }
            Spacer(Modifier.height(12.dp))
            ResetTime(window.reset, model.now, limitReached)
            if (status != null) {
                DetailLine(status, Modifier.padding(top = 8.dp))
            }
            LastUpdated(model)
        }
    }
}

@Composable
private fun QuotaValue(amount: Double) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp)) {
        val scale = LocalDensity.current.fontScale
        val size = minOf(112f, maxWidth.value / (2.45f * scale))
        val percentage = usageLabel(amount.toFloat())
        val value = buildAnnotatedString {
            append(percentage.removeSuffix("%"))
            withStyle(SpanStyle(fontSize = (size * 0.48f).sp, letterSpacing = 0.sp)) { append("%") }
        }
        Text(
            value, fontSize = size.sp, lineHeight = (size * 1.08f).sp,
            fontWeight = FontWeight.Medium, letterSpacing = (-size * 0.045f).sp,
            maxLines = 1, overflow = TextOverflow.Clip,
            style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun AllowancePlaceholder(model: Dashboard, page: Page, other: Page, showOther: () -> Unit) {
    val updating = model.refreshing
    val window = model.window(page)
    val error = model.quotaError ?: model.error
    val resetPassed = window?.reset?.let { it <= model.now } == true
    Text(
        when {
            resetPassed -> "Waiting for renewed quota"
            updating -> "Checking quota…"
            error != null -> "Usage unavailable"
            window != null -> "Quota reading is out of date"
            model.reading != null -> "${model.title(page)} allowance unavailable"
            else -> "Waiting for first quota reading"
        },
        style = MaterialTheme.typography.headlineSmall
    )
    if (updating && resetPassed) DetailLine("Checking for updated quota…")
    if (!updating) {
        error?.let { DetailLine(it, Modifier.padding(top = 8.dp)) }
        if (model.fresh(model.window(other))) {
            TextButton(onClick = showOther, contentPadding = PaddingValues(end = 12.dp)) {
                Text("View ${model.title(other)}")
            }
        }
        if (model.canRequest) {
            TextButton(onClick = model::refresh, contentPadding = PaddingValues(end = 12.dp)) {
                Text("Refresh")
            }
        }
    }
}

@Composable
private fun LastUpdated(model: Dashboard) {
    val fetched = model.reading?.fetched ?: return
    val time = remember(fetched) { exactTime(fetched) }
    DetailLine("Last updated $time", Modifier.padding(top = 8.dp))
}

@Composable
private fun ResetTime(reset: Long?, now: Long, limitReached: Boolean) {
    var exact by rememberSaveable(limitReached) { mutableStateOf(false) }
    if (reset == null) {
        DetailLine("Reset time unavailable", Modifier.padding(vertical = 12.dp))
    } else {
        TextButton(
            onClick = { exact = !exact },
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(end = 12.dp)
        ) {
            DetailLine(
                if (exact) exactTime(reset) else resetLabel(reset, now, limitReached),
                Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailLine(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Meter(amount: Double, segments: Int) {
    val palette = MaterialTheme.colorScheme
    val lit = (amount * segments / 100).roundToInt().coerceIn(if (amount > 0) 1 else 0, segments)
    val animatedLit by animateFloatAsState(
        lit.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "Quota meter"
    )
    Canvas(Modifier.fillMaxWidth().height(6.dp)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(amount.toFloat() / 100, 0f..1f) }) {
        val spacing = size.width / segments
        val width = spacing * .76f
        repeat(segments) { index ->
            drawRoundRect(
                color = lerp(palette.outlineVariant, palette.onSurface, (animatedLit - index).coerceIn(0f, 1f)),
                topLeft = Offset(
                    (if (layoutDirection == LayoutDirection.Rtl) segments - 1 - index else index) * spacing
                        + (spacing - width) / 2,
                    0f
                ),
                size = Size(width, size.height),
                cornerRadius = CornerRadius(width / 2)
            )
        }
    }
}

internal fun resetLabel(reset: Long?, now: Long, showSeconds: Boolean = false): String {
    val seconds = (reset ?: return "Reset time unavailable") - now
    if (seconds <= 0) return "Resetting…"
    val minutes = seconds / 60 % 60
    val hours = seconds / 3600 % 24
    val duration = when {
        showSeconds -> buildString {
            if (seconds >= 86400) append("${seconds / 86400}d ")
            if (seconds >= 3600) append("${hours}h ")
            if (seconds >= 60) append("${minutes}m ")
            append("${seconds % 60}s")
        }
        seconds >= 86400 -> "${seconds / 86400}d ${hours}h"
        seconds >= 3600 -> "${hours}h ${minutes}m"
        seconds >= 60 -> "${minutes}m"
        else -> "${seconds}s"
    }
    return "Resets in $duration"
}

@Composable internal fun Caption(text: String) {
    Text(text, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 22.sp, textAlign = TextAlign.Center)
}

@Composable internal fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(label, fontSize = 15.sp)
    }
}
