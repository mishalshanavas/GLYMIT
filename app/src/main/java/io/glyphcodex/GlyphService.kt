package io.glyphcodex

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*

class GlyphService : Service(), SensorEventListener {
    private val app get() = application as GlyphApp
    private lateinit var strip: GlyphStrip
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val scope = MainScope()
    private val detector = FlipDetector()
    private var darkSince = 0L
    private var pulses: Job? = null
    private var filtered = 0f
    private var cpu: PowerManager.WakeLock? = null
    private var renewAt = 0L
    private var registered = false
    private var redraw: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hardware = app.strip
        if (hardware == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        strip = hardware
        if (intent?.action == STOP) {
            app.model.enableMonitoring(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (app.running) return START_STICKY
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Glyph monitoring",
            NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, GlyphService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_glyph).setContentTitle("GLYMIT")
            .setContentText("Flip face down to see usage").setContentIntent(open)
            .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (!app.model.monitoring) {
            stopSelf()
            return START_NOT_STICKY
        }
        app.running = true
        strip.bind()
        registerReceiver(screenEvents, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }, RECEIVER_NOT_EXPORTED)
        registered = true
        if (!getSystemService(SensorManager::class.java).registerListener(this, strip.motion, 100_000)) {
            app.monitoringError = "Could not start the motion sensor"
            stopSelf()
            return START_NOT_STICKY
        }
        updatePower()
        scope.launch {
            while (isActive) {
                if (!app.model.monitoring) {
                    stopSelf()
                    break
                }
                app.model.tick(tracking = true)
                // A tile can start the service in a fresh process without Compose UI.
                render()
                delay(1000)
            }
        }
        scope.launch {
            snapshotFlow { Pair(availableLights(), app.model.brightness) }.collect { render() }
        }
        return START_STICKY
    }

    private fun availableLights(): Int {
        val model = app.model
        if (!strip.ready || !model.monitoring) return 0
        val value = model.window(model.monitoredPage) ?: return 0
        return if (model.fresh(value)) value.segments(strip.segments, model.options[Option.Left]) else 0
    }

    private var lastFrame: Pair<Int, Brightness>? = null

    private fun render(force: Boolean = false) {
        val available = availableLights()
        updatePower(available)
        val count = if (app.down) available else 0
        val frame = count to app.model.brightness
        if (count == 0 || lastFrame != frame) {
            pulses?.cancel()
            pulses = null
        }
        if (count > 0 && app.model.options.blinkUntil > app.model.now && pulses?.isActive != true) {
            app.model.options.blinkUntil = 0
            val account = app.model.activeId
            pulses = scope.launch {
                repeat(3) {
                    strip.off()
                    delay(180)
                    if (account != app.model.activeId || availableLights() == 0) return@launch
                    strip.show(count, frame.second.level, true)
                    delay(240)
                }
            }
            lastFrame = frame
            return
        }
        if (!force && lastFrame == frame) return
        lastFrame = frame
        if (count == 0) strip.off()
        else strip.show(count, app.model.brightness.level, force)
    }

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            updatePower()
            // Nothing OS can reset an existing frame when crossing the lock screen.
            redraw?.cancel()
            redraw = scope.launch {
                delay(600)
                render(force = true)
            }
        }
    }

    private fun updatePower(available: Int = availableLights()) {
        val time = SystemClock.elapsedRealtime()
        if (power.isInteractive) darkSince = 0L else if (darkSince == 0L) darkSince = time
        if ((app.model.options[Option.Saver] && darkSince != 0L && time - darkSince >= 30_000 && !app.down) ||
            !needsCpu(available, power.isInteractive, strip.motion.isWakeUpSensor)) {
            releaseCpu()
            return
        }
        val elapsed = SystemClock.elapsedRealtime()
        if (cpu?.isHeld == true && elapsed < renewAt) return
        // Keep the lock bounded if service callbacks stop running.
        val lock = cpu ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GLYMIT:orientation")
            .apply { setReferenceCounted(false) }.also { cpu = it }
        lock.acquire(CPU_TIMEOUT_MS)
        renewAt = elapsed + CPU_TIMEOUT_MS / 2
    }

    private fun releaseCpu() {
        cpu?.let { if (it.isHeld) it.release() }
        cpu = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val z = event.values[2]
        filtered = if (event.sensor.type == Sensor.TYPE_GRAVITY) z else .5f * filtered + .5f * z
        val next = detector.sample(filtered, event.timestamp / 1_000_000)
        if (next != app.down) {
            app.down = next
            render()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        scope.cancel()
        releaseCpu()
        if (registered) {
            unregisterReceiver(screenEvents)
            getSystemService(SensorManager::class.java).unregisterListener(this)
        }
        app.running = false
        app.down = false
        app.strip?.off()
        app.releaseIfIdle()
        super.onDestroy()
    }

    companion object {
        private const val CPU_TIMEOUT_MS = 180_000L
        private const val STOP = "io.glyphcodex.STOP"
        private const val CHANNEL = "glyph_session"
    }
}
