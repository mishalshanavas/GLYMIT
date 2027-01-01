package io.glyphcodex

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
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

class Dashboard(private val app: Application, val strip: GlyphStrip?) {
    private val scope = MainScope()
    private val store = AccountStore(Vault(app))
    private val client = Codex()
    private val preferences = app.getSharedPreferences("display", 0)
    private var job: Job? = null
    private var active = false
    private var nextRead = 0L
    private var state by mutableStateOf(AccountsState())
    internal val accounts get() = state.accounts
    val activeId get() = state.active
    val signedIn get() = activeId != null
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
    private val expiredIds = mutableStateMapOf<String, Boolean>()
    internal fun needsLogin(account: Account) = account.unavailable || account.id in expiredIds
    val expired get() = accounts.any { it.id == activeId && needsLogin(it) }
    private val blockedUntil = mutableMapOf<String, Long>()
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

    val monitoring get() = strip != null && monitoringAllowed(enabled, signedIn, expired, code != null)

    var now by mutableLongStateOf(System.currentTimeMillis() / 1000)
        private set

    internal val initialLoad = runTask { activate(withContext(Dispatchers.IO) { store.open() }, initial = true) }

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
        val id = activeId
        if (id != null && rateLimited && elapsed >= blockedUntil.getOrDefault(id, 0L)) {
            blockedUntil.remove(id)
            rateLimited = false
            error = null
        }
        if ((active || tracking) && signedIn && !expired && canRequest && elapsed >= nextRead) refresh()
    }

    private fun runTask(requestAccount: String? = null, block: suspend () -> Unit): Job? {
        if (busy) return null
        busy = true
        error = null
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is LoginRequired && requestAccount != null) {
                    expiredIds[requestAccount] = true
                    clearReading()
                }
                error = when (e) {
                    is LoginRequired -> "Sign in again to refresh your quota."
                    is HttpFailure -> when (e.status) {
                        429 -> "Too many requests. Try again in a few minutes."
                        401, 403 -> "Access denied. Check your ChatGPT sign-in and device code settings."
                        else -> "Request failed (HTTP ${e.status}). Try again."
                    }
                    is JSONException -> "Unexpected Codex response. Check for an app update."
                    is IOException -> "Connection failed. Check your network and retry."
                    else -> "Cannot access the saved session. Try signing out and reconnecting."
                }
                if (e is HttpFailure && e.status == 429 && requestAccount != null) {
                    blockedUntil[requestAccount] = SystemClock.elapsedRealtime() + e.retryDelayMs
                    rateLimited = true
                }
            } finally {
                code = null
                busy = false
            }
        }
        return job
    }

    fun connect() {
        runTask { login() }
    }

    private suspend fun login() {
        val device = withContext(Dispatchers.IO) { client.start() }
        code = device.code
        val expires = SystemClock.elapsedRealtime() + 900_000
        while (SystemClock.elapsedRealtime() < expires) {
            delay(device.interval * 1000)
            if (!active) continue
            val session = withContext(Dispatchers.IO) { client.poll(device) } ?: continue
            // The exchange succeeded. Finish the local commit before allowing another action.
            code = null
            clearReading()
            val result = withContext(Dispatchers.IO) { store.add(session) }
            result.active?.let { expiredIds.remove(it) }
            activate(result)
            select(manualPage)
            return
        }
        error = "Code expired. Start sign-in again."
    }

    fun cancelLogin() {
        if (code == null) return
        job?.cancel()
    }

    internal fun refreshFromWidget(): Job? {
        tick()
        if (busy) return job
        if (SystemClock.elapsedRealtime() >= nextRead) refresh()
        return if (busy) job else null
    }

    fun refresh() {
        val id = activeId ?: return
        if (expired || rateLimited) return
        runTask(id) {
            nextRead = nextRefresh(SystemClock.elapsedRealtime())
            val result = withContext(Dispatchers.IO) { client.read(store.session(id)) }
            reading = result
            QuotaWidget.publish(app, result, signedIn, expired)
            options.record(id, result, monitoring)
            now = System.currentTimeMillis() / 1000
            if (result.windows.isEmpty()) error = "No percentage limits were returned for this account."
        }
    }

    private fun clearReading() {
        reading = null
        QuotaWidget.publish(app, null, signedIn, expired)
        options.clearAlerts()
        strip?.off()
        nextRead = 0
    }

    private fun activate(result: AccountsState, initial: Boolean = false) {
        state = result
        if (!initial || !signedIn || expired) QuotaWidget.publish(app, reading, signedIn, expired)
        val until = result.active?.let { blockedUntil[it] } ?: 0L
        rateLimited = until > SystemClock.elapsedRealtime()
        if (rateLimited) error = "Too many requests. Try again in a few minutes."
    }

    fun switchAccount(id: String) = runTask {
        if (id == activeId) return@runTask
        clearReading()
        activate(withContext(Dispatchers.IO) { store.select(id) })
        select(manualPage)
    }

    fun signOut(id: String) = runTask {
        val current = id == activeId
        if (current) clearReading()
        val result = withContext(Dispatchers.IO) { store.remove(id) }
        expiredIds.remove(id)
        blockedUntil.remove(id)
        if (current) activate(result) else state = result
        options.removeHistory(id)
    }
}
