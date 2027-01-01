package io.glyphcodex

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import kotlinx.coroutines.delay

// The activity and the locked session must use the same SDK connection and quota reader.
class GlyphApp : Application() {
    val strip by lazy { GlyphStrip.create(this) }
    val model by lazy { Dashboard(this, strip) }
    internal val updates by lazy { AppUpdateState(this) }
    var monitoringError by mutableStateOf<String?>(null)
    var showing = false
    var running by mutableStateOf(false)
    var down by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        val tile = ComponentName(this, GlyphTile::class.java)
        val state = if (strip != null) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (packageManager.getComponentEnabledSetting(tile) != state) {
            packageManager.setComponentEnabledSetting(tile, state, PackageManager.DONT_KILL_APP)
        }
    }

    fun syncMonitoring(): Boolean {
        val strip = strip ?: return false
        val intent = Intent(this, GlyphService::class.java)
        if (!model.monitoring) {
            if (!model.enabled) monitoringError = null
            strip.off()
            stopService(intent)
            return false
        }
        if (running) return true
        monitoringError = null
        return try {
            startForegroundService(intent)
            true
        } catch (_: RuntimeException) {
            monitoringError = "Could not start Glyph monitoring"
            false
        }
    }

    fun releaseIfIdle() {
        if (!showing && !running) strip?.release()
    }
}

class MainActivity : ComponentActivity() {
    private val app get() = application as GlyphApp
    private val updates get() = app.updates
    private var resumed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleTileLaunch(intent)
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.isNavigationBarContrastEnforced = false
        setContent {
            val model = app.model
            LaunchedEffect(resumed) {
                while (resumed) {
                    model.tick()
                    delay(1000)
                }
            }
            val secure = model.page == Page.Accounts || model.code != null
            DisposableEffect(secure) {
                if (secure) window.addFlags(LayoutParams.FLAG_SECURE)
                else window.clearFlags(LayoutParams.FLAG_SECURE)
                onDispose { }
            }
            val flipped = resumed && app.down && model.monitoring && !secure
            if (app.strip != null) {
                LaunchedEffect(resumed, model.monitoring) {
                    if (resumed) app.syncMonitoring()
                }
                LaunchedEffect(flipped) {
                    val systemBars = WindowInsets.Type.systemBars()
                    if (flipped) window.insetsController?.hide(systemBars) else window.insetsController?.show(systemBars)
                }
            }
            Screen(model, flipped, updates)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTileLaunch(intent)
    }

    private fun handleTileLaunch(intent: Intent) {
        if (intent.action == QuotaWidget.OPEN_WINDOW || intent.action == Options.OPEN_ALERT_WINDOW) {
            val page = if (intent.getStringExtra(QuotaWidget.WINDOW_EXTRA) == Page.Weekly.name) Page.Weekly else Page.Daily
            app.model.openWidget(page)
            intent.action = null
            intent.removeExtra(QuotaWidget.WINDOW_EXTRA)
        } else if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            val model = app.model
            model.select(model.allowancePage)
        }
    }

    override fun onStart() {
        super.onStart()
        app.showing = true
        app.strip?.bind()
        updates.startCheck(automatic = true)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        app.model.visible(true)
    }

    override fun onPause() {
        resumed = false
        app.model.visible(false)
        super.onPause()
    }

    override fun onStop() {
        app.showing = false
        app.releaseIfIdle()
        super.onStop()
    }
}
