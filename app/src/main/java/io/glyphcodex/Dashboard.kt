package io.glyphcodex

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.core.content.edit
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

class Dashboard(app: Application) {
    private val scope = MainScope()
    private val vault = Vault(app)
    private val client = Codex(vault)
    private val preferences = app.getSharedPreferences("display", 0)
    private var job: Job? = null
    private var active = false
    private var nextRead = 0L
    var signedIn by mutableStateOf(vault.exists())
        private set
    var reading by mutableStateOf<Reading?>(null)
        private set
    var page by mutableStateOf(if (preferences.getLong("window", 18000) == 604800L) Page.Weekly else Page.Daily)
        private set
    var code by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var expired by mutableStateOf(false)
        private set
    private var blockedUntil = 0L
    var rateLimited by mutableStateOf(false)
        private set
    val canRequest get() = !busy && !rateLimited
    var brightness by mutableStateOf(Brightness.restore(preferences.getString("preset", null)))
        private set

    fun selectBrightness(value: Brightness) {
        brightness = value
        preferences.edit {
            putString("preset", value.name)
            remove("brightness")
        }
    }

    val options = Options(app)
    var manualPage by mutableStateOf(page)
        private set
    val monitoredPage get() = if (options[Option.Auto]) reading?.tightest(now,manualPage) ?: manualPage else manualPage
    fun title(p: Page) = window(p)?.shortName() ?: p.title

    var enabled by mutableStateOf(preferences.getBoolean("monitoring", true))
        private set

    fun enableMonitoring(value: Boolean) {
        enabled = value
        preferences.edit { putBoolean("monitoring", value) }
    }

    val monitoring get() = monitoringAllowed(enabled, signedIn, expired, code != null)

    var now by mutableLongStateOf(System.currentTimeMillis() / 1000)
        private set

    fun select(tab: Page) {
        if (tab == page) return
        manualPage = usagePage(tab, manualPage)
        page = tab
        if (tab != Page.Accounts) {
            preferences.edit { putLong("window", if (tab == Page.Weekly) 604800L else 18000L) }
        }
    }

    fun window(tab: Page): Window? = reading?.window(tab)

    fun fresh(value: Window?) = value != null && reading?.fresh(value, now) == true

    fun visible(value: Boolean) {
        active = value
        if (active) tick()
    }

    fun tick(tracking: Boolean = false) {
        now = System.currentTimeMillis() / 1000
        val elapsed = SystemClock.elapsedRealtime()
        if (rateLimited && elapsed >= blockedUntil) {
            rateLimited = false
            error = null
        }
        if ((active || tracking) && signedIn && !expired && canRequest && elapsed >= nextRead) refresh()
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is LoginRequired) {
                    expired = true
                    reading = null
                }
                error = when (e) {
                    is LoginRequired -> "Sign in again to resume monitoring."
                    is HttpFailure -> when (e.status) {
                        429 -> "Too many requests. Try again in a few minutes."
                        401, 403 -> "Access denied. Check your ChatGPT sign-in and device code settings."
                        else -> "Request failed (HTTP ${e.status}). Try again."
                    }
                    is JSONException -> "Unexpected Codex response. Check for an app update."
                    is IOException -> "Connection failed. Check your network and retry."
                    else -> "Cannot access the saved session. Try signing out and reconnecting."
                }
                if (e is HttpFailure && e.status == 429) {
                    blockedUntil = SystemClock.elapsedRealtime() + e.retryDelayMs
                    rateLimited = true
                }
            } finally {
                code = null
                busy = false
            }
        }
    }

    fun connect() = runTask {
        if (rateLimited) return@runTask
        val device = withContext(Dispatchers.IO) { client.start() }
        code = device.code
        val expires = SystemClock.elapsedRealtime() + 900_000
        while (SystemClock.elapsedRealtime() < expires) {
            delay(device.interval * 1000)
            if (!active) continue
            if (withContext(Dispatchers.IO) { client.poll(device) }) {
                if (expired) options.clear()
                if (page == Page.Accounts) select(manualPage)
                signedIn = true
                expired = false
                nextRead = 0
                return@runTask
            }
        }
        error = "Code expired. Start sign-in again."
    }

    fun cancelLogin() {
        if (code == null) return
        val pending = job
        scope.launch {
            pending?.cancel()
            pending?.join()
            // A code exchange may already have finished while Cancel was tapped.
            signedIn = vault.exists()
        }
    }

    fun refresh() = runTask {
        if (!signedIn || expired || rateLimited) return@runTask
        nextRead = nextRefresh(SystemClock.elapsedRealtime())
        reading = withContext(Dispatchers.IO) { client.read() }.also(options::record)
        now = System.currentTimeMillis() / 1000
        if (reading?.windows.isNullOrEmpty()) error = "No percentage limits were returned for this account."
    }

    fun signOut() = runTask {
        withContext(Dispatchers.IO) { vault.clear() }
        expired = false
        options.clear()
        signedIn = false
        reading = null
        nextRead = 0
    }
}
