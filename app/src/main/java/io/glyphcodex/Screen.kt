package io.glyphcodex

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

private val light = lightColorScheme(
    background = Color.White, onBackground = Color.Black, surface = Color.White,
    primary = Color.Black, onPrimary = Color.White, onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF656565), outlineVariant = Color(0xFFE8E8E8)
)
private val dark = darkColorScheme(
    background = Color.Black, onBackground = Color.White, surface = Color.Black,
    primary = Color.White, onPrimary = Color.Black, onSurface = Color.White,
    onSurfaceVariant = Color(0xFFAAAAAA), outlineVariant = Color(0xFF2B2B2B)
)

@Composable
fun Screen(model: Dashboard, strip: GlyphStrip, sensor: Boolean, flipped: Boolean) {
    val pager = rememberPagerState(initialPage = model.page.ordinal) { Page.entries.size }
    val scope = rememberCoroutineScope()
    val navigate: (Page) -> Unit = { tab ->
        scope.launch { pager.animateScrollToPage(tab.ordinal, animationSpec = tween(310)) }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { model.select(Page.entries[it]) }
    }
    BackHandler(model.code != null) { model.cancelLogin() }
    if (flipped) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (model.code != null) {
                    Login(model)
                    return@Column
                }
                HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { index ->
                    val tab = Page.entries[index]
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        alpha = 1f - abs(pager.getOffsetDistanceInPages(index)).coerceIn(0f, 1f)
                    }, contentAlignment = Alignment.Center) {
                        if (tab == Page.Accounts) {
                            Accounts(model, strip, sensor)
                        } else {
                            Usage(model, tab, navigate)
                        }
                    }
                }
                Tabs(model, pager, navigate)
            }
        }
    }
}

@Composable
private fun Tabs(model: Dashboard, pager: PagerState, navigate: (Page) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val position = pager.currentPage + pager.currentPageOffsetFraction
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Page.entries.forEach { page ->
                val distance = abs(position - page.ordinal).coerceIn(0f, 1f)
                Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(
                    selected = page.ordinal == pager.currentPage,
                    role = Role.Tab,
                    onClick = { navigate(page) }
                ), contentAlignment = Alignment.Center) {
                    Text(model.title(page), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        color = lerp(palette.onSurface, palette.onSurfaceVariant, distance))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            val x = (position + .5f) * size.width / Page.entries.size
            val half = 10.dp.toPx()
            drawLine(palette.onSurface, Offset(x - half, center.y), Offset(x + half, center.y),
                size.height, StrokeCap.Round)
        }
    }
}

@Composable
private fun Usage(model: Dashboard, page: Page, navigate: (Page) -> Unit) {
    val window = model.window(page)
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 32.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            window != null && model.fresh(window) -> {
                val left = model.options[Option.Left]
                Caption(window.shortName() + if (left) " remaining" else " used")
                val percent by animateFloatAsState(window.amount(left).toFloat(),
                    tween(440), label = "Usage")
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val size = minOf(116f, maxWidth.value / (2.7f * scale))
                    Text(usageLabel(percent), fontSize = size.sp, fontWeight = FontWeight.Light,
                        letterSpacing = (-size * .055f).sp, maxLines = 1,
                        modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
                }
                ProgressLine(percent / 100)
                Spacer(Modifier.height(24.dp))
                var exact by remember { mutableStateOf(false) }
                TextButton(onClick = { exact = !exact }) {
                    Caption(if (exact) exactTime(window.reset) else resetLabel(window.reset, model.now))
                }
            }
            !model.signedIn || model.expired -> {
                Text("GLYMIT", fontSize = 32.sp, fontWeight = FontWeight.Medium, letterSpacing = (-1).sp)
                Spacer(Modifier.height(12.dp))
                Caption(if (model.expired) "Session expired. Sign in again." else "Connect ChatGPT to see your usage.")
                Spacer(Modifier.height(28.dp))
                Action("Connect ChatGPT") { navigate(Page.Accounts) }
            }
            model.busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else -> {
                Caption(model.error ?: if (window != null) "Waiting for an update"
                    else "No ${page.title.lowercase()} limit available")
                if (model.canRequest) TextButton(onClick = model::refresh) { Text("Refresh") }
            }
        }
    }
}

@Composable
private fun ProgressLine(fraction: Float) {
    val palette = MaterialTheme.colorScheme
    Canvas(Modifier.widthIn(max = 246.dp).fillMaxWidth().height(4.dp)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
        val start = Offset(0f, center.y)
        drawLine(palette.outlineVariant, start, Offset(size.width, center.y), size.height, StrokeCap.Round)
        if (fraction > 0) drawLine(palette.onSurface, start, Offset(fraction * size.width, center.y),
            size.height, StrokeCap.Round)
    }
}

internal fun resetLabel(reset: Long?, now: Long): String {
    val seconds = (reset ?: return "Reset time unavailable") - now
    if (seconds <= 0) return "Resetting…"
    val minutes = seconds / 60 % 60
    val hours = seconds / 3600 % 24
    val duration = when {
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
