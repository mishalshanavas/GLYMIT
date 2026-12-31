package io.glyphcodex

import android.app.Application
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The activity and the locked session must use the same SDK connection and quota reader.
class GlyphApp : Application() {
    val model by lazy { Dashboard(this) }
    val strip by lazy { GlyphStrip(this) }
    val motion by lazy {
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY, true)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
            ?: sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }
    var showing = false
    var running by mutableStateOf(false)
    var down by mutableStateOf(false)

    fun syncMonitoring(): Boolean {
        val intent = Intent(this, GlyphService::class.java)
        if (!model.monitoring || motion == null || !strip.supported) {
            strip.off()
            stopService(intent)
            return false
        }
        if (running) return true
        return try {
            startForegroundService(intent)
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    fun releaseIfIdle() {
        if (!showing && !running) strip.release()
    }
}

class MainActivity : ComponentActivity() {
    private val app get() = application as GlyphApp
    private val updates = AppUpdateState()
    private var resumed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            LaunchedEffect(resumed, model.monitoring) {
                if (resumed && !app.syncMonitoring() && model.monitoring && app.strip.supported) {
                    Toast.makeText(this@MainActivity, "Could not start Glyph monitoring", Toast.LENGTH_LONG).show()
                }
            }
            val flipped = resumed && app.down && model.monitoring && !secure
            LaunchedEffect(flipped) {
                val systemBars = WindowInsets.Type.systemBars()
                if (flipped) window.insetsController?.hide(systemBars) else window.insetsController?.show(systemBars)
            }
            Screen(model, app.strip, app.motion != null, flipped, updates)
        }
    }

    override fun onStart() {
        super.onStart()
        app.showing = true
        app.strip.bind()
        lifecycleScope.launch { updates.check(automatic = true) }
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
