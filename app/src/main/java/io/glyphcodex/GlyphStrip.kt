package io.glyphcodex

import android.content.ComponentName
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphManager
import com.nothing.ketchum.GlyphFrame

internal fun glyphDevice(manufacturer: String, model: String): String? {
    if (!manufacturer.equals("Nothing", ignoreCase = true)) return null
    return when {
        model == Glyph.DEVICE_23113 -> Glyph.DEVICE_23113
        model == Glyph.DEVICE_23111 -> Glyph.DEVICE_23111
        model.contains(Glyph.DEVICE_24111) -> Glyph.DEVICE_24111
        else -> null
    }
}

class GlyphStrip private constructor(
    private val device: String,
    private val manager: GlyphManager,
    val motion: Sensor
) : GlyphManager.Callback {
    companion object {
        fun create(context: Context): GlyphStrip? {
            val device = glyphDevice(Build.MANUFACTURER, Build.MODEL) ?: return null
            val service = ComponentName("com.nothing.thirdparty", "com.nothing.thirdparty.GlyphService")
            val available = runCatching { context.packageManager.getServiceInfo(service, 0) }.getOrNull()
            if (available?.enabled != true) return null
            val sensors = context.getSystemService(SensorManager::class.java) ?: return null
            val motion = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY, true)
                ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
                ?: sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                ?: return null
            val manager = runCatching { GlyphManager.getInstance(context.applicationContext) }.getOrNull()
                ?: return null
            return GlyphStrip(device, manager, motion)
        }
    }

    val segments = if (device == Glyph.DEVICE_24111) 20 else 24
    private val handler = Handler(Looper.getMainLooper())
    private var bound = false
    private var open = false
    private var last = 0
    private var lastLevel = 0
    var ready by mutableStateOf(false)
        private set
    var status by mutableStateOf("Connecting to Glyph")
        private set

    fun bind() {
        if (bound) return
        status = "Connecting to Glyph"
        bound = true
        try {
            manager.init(this)
            handler.postDelayed({
                if (!ready && bound) status = "Glyph service unavailable"
            }, 5000)
        } catch (_: Exception) {
            status = "Could not start Glyph service"
        }
    }

    override fun onServiceConnected(name: ComponentName?) {
        if (!bound) return
        handler.removeCallbacksAndMessages(null)
        ready = runCatching { manager.register(device) }.getOrDefault(false)
        status = if (ready) "Glyph ready • $segments segments" else "Glyph access denied • Check SDK permissions"
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        ready = false
        open = false
        last = 0
        status = "Glyph disconnected"
    }

    fun show(count: Int, level: Int, force: Boolean = false) {
        if (!ready || (!force && count == last && lastLevel == level)) return
        if (count == 0) return off()
        try {
            if (!open) {
                manager.openSession()
                open = true
            }
            manager.setFrameColors(stripFrame(manager.glyphFrameBuilder, count, segments, level))
            last = count
            lastLevel = level
        } catch (_: Exception) {
            off()
            ready = false
            status = "Glyph session failed • Reopen the app"
        }
    }

    fun off() {
        if (!open) return
        runCatching { manager.turnOff() }
        runCatching { manager.closeSession() }
        last = 0
        open = false
    }

    fun release() {
        if (!bound) return
        off()
        bound = false
        ready = false
        handler.removeCallbacksAndMessages(null)
        runCatching { manager.unInit() }
    }
}

// Both families index strip C from channel 0, bottom left first.
internal fun stripFrame(builder: GlyphFrame.Builder, count: Int, segments: Int, level: Int): IntArray {
    repeat(count.coerceIn(0, segments)) { builder.buildChannel(it, level.coerceIn(1, 4000)) }
    return builder.build().channel
}
