package io.glyphcodex

import android.app.*
import android.content.*
import androidx.compose.runtime.*
import androidx.core.content.edit
import java.time.*
import java.time.format.DateTimeFormatter

fun Window.amount(left: Boolean) = if (left) 100.0 - used else used
fun Window.segments(total: Int, left: Boolean) =
    if (used == 0.0) 0 else copy(used = amount(left)).lights(total)
fun Window.shortName() = when (seconds) {
    604800L -> "Weekly"
    86400L -> "Daily"
    else -> if (seconds % 3600 == 0L) "${seconds / 3600}h" else "${seconds / 60}m"
}
fun exactTime(epoch: Long?) = epoch?.let {
    Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm"))
} ?: "Reset time unavailable"

fun Reading.tightest(now: Long, fallback: Page) =
    listOf(fallback, if (fallback == Page.Daily) Page.Weekly else Page.Daily)
        .filter { p -> window(p)?.let { fresh(it,now) } == true }
        .maxByOrNull { window(it)!!.used } ?: fallback

fun resetConfirmed(previous: Long, current: Long?, now: Long) =
    previous > 0 && previous <= now && current != null && current > now

enum class Option(val title: String, val initial: Boolean = false) {
    Left("Show remaining", true), Auto("Closest to limit"), Saver("Battery saver"),
    Early("80% used"), Late("95% used"), Reset("Allowance reset")
}

class Options(private val app: Application) {
    private val prefs = app.getSharedPreferences("options",0)
    private fun historyName(id: String) = if (id == LEGACY_ACCOUNT) "quota" else "quota_$id"

    init {
        // Remove the retired history chart and preferences when upgrading.
        val legacy = app.getSharedPreferences("quota", 0)
        if (legacy.contains("days")) legacy.edit { remove("days") }
        if (prefs.contains("History") || prefs.contains("Pocket")) {
            prefs.edit {
                remove("History")
                remove("Pocket")
            }
        }
    }

    private val flags = mutableStateMapOf<Option,Boolean>().apply {
        Option.entries.forEach { put(it,prefs.getBoolean(it.name,it.initial)) }
    }
    operator fun get(key: Option) = flags[key] == true
    fun set(key: Option, value: Boolean) {
        flags[key] = value
        prefs.edit { putBoolean(key.name,value) }
        if (key in listOf(Option.Early, Option.Late, Option.Reset)) QuotaWidget.syncChecks(app)
        if (!this[Option.Early] && !this[Option.Late]) blinkUntil = 0
    }
    var blinkUntil = 0L
    private val notices = app.getSystemService(NotificationManager::class.java)

    fun alertDelivery() = notices.areNotificationsEnabled() &&
        notices.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    companion object {
        const val OPEN_ALERT_WINDOW = "io.glyphcodex.OPEN_ALERT_WINDOW"
        private const val CHANNEL = "limits"
    }
    fun clearAlerts() {
        blinkUntil = 0
        notices.cancel(20)
        notices.cancel(21)
    }
    fun removeHistory(id: String) {
        app.deleteSharedPreferences(historyName(id))
    }

    fun record(id: String, reading: Reading, pulseEnabled: Boolean) {
        val data = app.getSharedPreferences(historyName(id), 0)
        val now = reading.fetched
        val edit = data.edit()
        for (page in listOf(Page.Daily, Page.Weekly)) {
            val w = reading.window(page) ?: continue
            if (!reading.fresh(w,now)) continue
            val key = w.seconds.toString()
            val previous = data.getLong(key,0)
            val reset = resetConfirmed(previous,w.reset,now)
            val old = if (reset) 0 else data.getInt("peak$key",-1)
            val used = w.used.toInt()
            edit.putInt("peak$key",maxOf(old,used))
            if (w.reset != null) edit.putLong(key,w.reset)
            val threshold = listOf(95 to Option.Late,80 to Option.Early).firstOrNull {
                this[it.second] && old >= 0 && old < it.first && used >= it.first
            }?.first
            if (threshold != null && pulseEnabled) blinkUntil = now + 120
            val messages = listOfNotNull(
                "Allowance reset".takeIf { reset && this[Option.Reset] },
                threshold?.let { "$it% used" }
            )
            if (messages.isNotEmpty() && alertDelivery()) {
                notices.createNotificationChannel(NotificationChannel(CHANNEL, "Usage alerts", NotificationManager.IMPORTANCE_DEFAULT))
                val intent = Intent(app, MainActivity::class.java).setAction(OPEN_ALERT_WINDOW)
                    .putExtra(QuotaWidget.WINDOW_EXTRA, page.name)
                val open = PendingIntent.getActivity(app, page.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
                notices.notify(20 + page.ordinal, Notification.Builder(app, CHANNEL)
                    .setSmallIcon(R.drawable.ic_glyph).setContentTitle("GLYMIT · ${w.shortName()}")
                    .setContentText(messages.joinToString(" · ")).setContentIntent(open).setAutoCancel(true).build())
            }
        }
        edit.apply()
    }
}
