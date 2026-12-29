package io.glyphcodex

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphManager
import com.nothing.ketchum.GlyphFrame

class GlyphStrip(context: Context) : GlyphManager.Callback {
    private val device = when {
        Common.is23113() -> Glyph.DEVICE_23113
        Common.is23111() -> Glyph.DEVICE_23111
        Common.is24111() -> Glyph.DEVICE_24111
        else -> null
    }
    val segments = if (device == Glyph.DEVICE_24111) 20 else 24
    val supported get() = device != null
    private val manager = device?.let { GlyphManager.getInstance(context.applicationContext) }
    private val handler = Handler(Looper.getMainLooper())
    private var bound = false
    private var open = false
    private var last = 0
    private var lastLevel = 0
    var ready by mutableStateOf(false)
        private set
    var status by mutableStateOf(if (device == null) "Glyph unavailable on this phone" else "Connecting to Glyph")
        private set

    fun bind() {
        if (manager == null || bound) return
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
        ready = runCatching { manager?.register(device) == true }.getOrDefault(false)
        status = if (ready) "Glyph ready • $segments segments" else "Glyph access denied • Check SDK permissions"
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        ready = false
        open = false
        last = 0
        status = "Glyph disconnected"
    }

    fun show(count: Int, level: Int, force: Boolean = false) {
        if (manager == null || !ready || (!force && count == last && lastLevel == level)) return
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
        runCatching { manager?.turnOff() }
        runCatching { manager?.closeSession() }
        last = 0
        open = false
    }

    fun release() {
        if (!bound) return
        off()
        bound = false
        ready = false
        handler.removeCallbacksAndMessages(null)
        runCatching { manager?.unInit() }
    }
}

// Both families index strip C from channel 0, bottom left first.
internal fun stripFrame(builder: GlyphFrame.Builder, count: Int, segments: Int, level: Int): IntArray {
    repeat(count.coerceIn(0, segments)) { builder.buildChannel(it, level.coerceIn(1, 4000)) }
    return builder.build().channel
}
