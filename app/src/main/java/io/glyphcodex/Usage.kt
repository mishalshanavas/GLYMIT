package io.glyphcodex

import org.json.JSONObject
import kotlin.math.roundToInt

enum class Brightness(val level: Int) {
    Low(803), Medium(2000), High(4000);

    companion object {
        fun restore(name: String?) = entries.find { it.name == name } ?: Medium
    }
}

enum class Page(val title: String) {
    Daily("Daily"), Weekly("Weekly"), Accounts("Accounts")
}

data class Window(val seconds: Long, val used: Double, val reset: Long?) {
    val label: String get() = when {
        seconds == 604800L -> "Weekly"
        seconds % 86400L == 0L -> "${seconds / 86400} days"
        seconds % 3600L == 0L -> "${seconds / 3600} hours"
        else -> "${seconds / 60} min"
    }

    fun lights(total: Int) = if (used <= 0 || total <= 0) 0
        else (used * total / 100).roundToInt().coerceIn(1, total)
}

data class Reading(val windows: List<Window>, val fetched: Long) {
    // Codex commonly provides a rolling five-hour window instead of a day.
    // Never show the weekly percentage on Daily, even on weekly-only plans.
    fun window(page: Page): Window? = when (page) {
        Page.Daily -> windows.find { it.seconds == 86400L }
            ?: windows.firstOrNull { it.seconds < 86400 }
        Page.Weekly -> windows.find { it.seconds == 604800L }
        Page.Accounts -> null
    }

    fun fresh(window: Window, now: Long) =
        now - fetched in 0..119 && (window.reset == null || now < window.reset)

    companion object {
        fun parse(response: JSONObject, now: Long): Reading {
            val limits = response.optJSONObject("rate_limit")
            val windows = listOf("primary_window", "secondary_window").mapNotNull { key ->
                val w = limits?.optJSONObject(key) ?: return@mapNotNull null
                val used = w.optDouble("used_percent")
                val duration = w.optLong("limit_window_seconds")
                if (!used.isFinite() || used < 0 || duration <= 0) return@mapNotNull null
                val reset = w.optLong("reset_at").takeIf { it > 0 }
                    ?: w.optLong("reset_after_seconds", -1).takeIf { it >= 0 }?.plus(now)
                Window(duration, used.coerceAtMost(100.0), reset)
            }.sortedBy { it.seconds }
            return Reading(windows, now)
        }
    }
}

// Gravity points along negative Z when the screen is down. Separate thresholds
// avoid flicker if the phone rests on a slight incline.
class FlipDetector {
    private var since: Long? = null
    private var down = false
    fun sample(z: Float, elapsedMs: Long, hold: Long = 500): Boolean {
        if (z > -7.5f) {
            down = false
            since = null
        } else if (!down) {
            if (z <= -8.8f) {
                val start = since ?: elapsedMs.also { since = it }
                down = elapsedMs - start >= hold
            } else since = null
        }
        return down
    }
}

// The display choice survives a visit to Accounts, Home or another app.
internal fun usagePage(selected: Page, previous: Page): Page =
    if (selected == Page.Accounts) previous else selected

internal fun monitoringAllowed(enabled: Boolean, signedIn: Boolean, expired: Boolean, authorizing: Boolean) =
    enabled && signedIn && !expired && !authorizing

internal fun usageLabel(percent: Float) = when {
    percent > 0f && percent < 1f -> "<1%"
    percent > 99f && percent < 100f -> ">99%"
    else -> "${percent.roundToInt()}%"
}

internal fun nextRefresh(elapsedMs: Long) = elapsedMs + 60_000L

internal fun needsCpu(availableLights: Int, interactive: Boolean, wakeUpSensor: Boolean) =
    availableLights > 0 && !interactive && !wakeUpSensor
