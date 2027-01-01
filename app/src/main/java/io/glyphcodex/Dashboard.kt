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
    private var quotaJob: Job? = null
    private var quotaRevision = 0L
    private var resetAttempt: Long? = null
    var loadingAccounts by mutableStateOf(true)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var quotaError by mutableStateOf<String?>(null)
        private set
    var loginExpires by mutableLongStateOf(0)
        private set
    var loginAccountLabel by mutableStateOf<String?>(null)
        private set
    var loginStatus by mutableStateOf<String?>(null)
        private set
    private var active = false
    private var nextRead = 0L
    private var state by mutableStateOf(AccountsState())
    internal val accounts get() = state.accounts
    val activeId get() = state.active
    val signedIn get() = activeId != null
    internal val activeAccount get() = accounts.firstOrNull { it.id == activeId }
    var reading by mutableStateOf<Reading?>(null)
        private set
    private val savedGlyphWindow = preferences.getLong("window", 18000)
    var page by mutableStateOf(
        if (preferences.getLong("allowance_window", savedGlyphWindow) == 604800L) Page.Weekly else Page.Daily
    )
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
    val canRequest get() = !busy && !refreshing && !rateLimited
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
    var allowancePage by mutableStateOf(page)
        private set
    var manualPage by mutableStateOf(if (savedGlyphWindow == 604800L) Page.Weekly else Page.Daily)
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

    internal val initialLoad = runTask {
        try {
            activate(withContext(Dispatchers.IO) { store.open() }, initial = true)
        } finally {
            loadingAccounts = false
        }
    }

    fun select(tab: Page) {
        if (tab == page) return
        page = tab
        allowancePage = usagePage(tab, allowancePage)
        if (tab != Page.Accounts) {
            preferences.edit { putLong("allowance_window", if (tab == Page.Weekly) 604800L else 18000L) }
        }
    }

    fun selectGlyphWindow(tab: Page) {
        manualPage = tab
        preferences.edit { putLong("window", if (tab == Page.Weekly) 604800L else 18000L) }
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
            quotaError = null
        }
        val reset = reading?.windows?.mapNotNull { it.reset }?.filter { it <= now }?.maxOrNull()
        if ((active || tracking) && signedIn && !expired && canRequest &&
            (elapsed >= nextRead || (reset != null && reset != resetAttempt))
        ) refresh()
    }

    private fun runTask(block: suspend () -> Unit): Job? {
        if (busy) return null
        busy = true
        error = null
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = message(e)
            } finally {
                code = null
                busy = false
            }
        }
        return job
    }

    private fun message(error: Exception) = when (error) {
        is LoginRequired -> "Sign in again to refresh your quota."
        is AccountMismatch -> "The browser approved a different account. Choose the saved account when signing in again."
        is HttpFailure -> when (error.status) {
            429 -> "Too many requests. Try again in a few minutes."
            401, 403 -> "Access denied. Check your ChatGPT sign-in and device code settings."
            else -> "Request failed (HTTP ${error.status}). Try again."
        }
        is JSONException -> "Unexpected Codex response. Check for an app update."
        is IOException -> "Connection failed. Check your network and retry."
        else -> "Cannot access the saved session. Try signing out and reconnecting."
    }

    fun connect(repair: String? = activeId?.takeIf { expired && activeAccount?.unavailable != true }) {
        runTask { login(repair) }
    }

    private suspend fun login(repair: String?) {
        loginAccountLabel = accounts.firstOrNull { it.id == repair }?.label
        val device = withContext(Dispatchers.IO) { client.start() }
        code = device.code
        val expires = SystemClock.elapsedRealtime() + device.lifetimeSeconds * 1000
        loginExpires = System.currentTimeMillis() / 1000 + device.lifetimeSeconds
        loginStatus = null
        var wait = device.interval * 1000
        while (SystemClock.elapsedRealtime() < expires) {
            delay(minOf(wait, (expires - SystemClock.elapsedRealtime()).coerceAtLeast(0)))
            if (SystemClock.elapsedRealtime() >= expires) break
            if (!active) continue
            val session = try {
                withContext(Dispatchers.IO) { client.poll(device) }.also {
                    loginStatus = null
                    wait = device.interval * 1000
                }
            } catch (failure: HttpFailure) {
                if (failure.status != 429 && failure.status !in 500..599) throw failure
                wait = maxOf(device.interval * 1000, failure.retryDelayMs)
                loginStatus = "Sign-in service is busy. Retrying…"
                continue
            } catch (_: IOException) {
                loginStatus = "Connection interrupted. Retrying…"
                continue
            } ?: continue
            // The exchange succeeded. Finish the local commit before allowing another action.
            code = null
            val result = withContext(Dispatchers.IO) { store.add(session, repair) }
            clearReading(publish = false)
            result.active?.let { expiredIds.remove(it) }
            activate(result)
            select(allowancePage)
            return
        }
        error = "Code expired. Start sign-in again."
    }

    fun cancelLogin() {
        if (code == null) return
        job?.cancel()
    }

    internal fun openWidget(page: Page) {
        select(page)
        // The next visible tick must read the account even if a background job just ran.
        nextRead = 0L
        if (active) tick()
    }

    internal fun refreshFromWidget(): Job? {
        tick()
        if (!busy && SystemClock.elapsedRealtime() >= nextRead) refresh()
        return quotaJob?.takeIf { it.isActive }
    }

    fun refresh() {
        val id = activeId ?: return
        if (expired || !canRequest) return
        refreshing = true
        quotaError = null
        val revision = quotaRevision
        quotaJob = scope.launch {
            try {
                nextRead = nextRefresh(SystemClock.elapsedRealtime())
                resetAttempt = reading?.windows?.mapNotNull { it.reset }?.filter { it <= now }?.maxOrNull()
                val result = withContext(Dispatchers.IO) { client.read(store.session(id)) }
                if (revision != quotaRevision) return@launch
                reading = result
                QuotaWidget.publish(app, result, id, expired)
                options.record(id, result, monitoring)
                now = System.currentTimeMillis() / 1000
                quotaError = when {
                    result.windows.isEmpty() -> "No percentage limits were returned for this account."
                    result.window(Page.Daily) == null && result.window(Page.Weekly) == null ->
                        "This account returned an unsupported allowance period."
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (revision != quotaRevision) return@launch
                if (e is LoginRequired) {
                    expiredIds[id] = true
                    clearReading()
                }
                if (e is HttpFailure && e.status == 429) {
                    blockedUntil[id] = SystemClock.elapsedRealtime() + e.retryDelayMs
                    rateLimited = true
                }
                quotaError = message(e)
                QuotaWidget.redraw(app)
            } finally {
                refreshing = false
            }
        }
    }

    private fun clearReading(publish: Boolean = true) {
        quotaRevision++
        reading = null
        quotaError = null
        resetAttempt = null
        if (publish) QuotaWidget.publish(app, null, activeId, expired)
        options.clearAlerts()
        strip?.off()
        nextRead = 0
    }

    private fun activate(result: AccountsState, initial: Boolean = false) {
        state = result
        if (initial && result.active != null && !expired) QuotaWidget.restoreAccount(app, result.active)
        else QuotaWidget.publish(app, reading, result.active, expired)
        val until = result.active?.let { blockedUntil[it] } ?: 0L
        rateLimited = until > SystemClock.elapsedRealtime()
        if (rateLimited) quotaError = "Too many requests. Try again in a few minutes."
    }

    fun switchAccount(id: String) = runTask {
        if (id == activeId) return@runTask
        val result = withContext(Dispatchers.IO) { store.select(id) }
        clearReading(publish = false)
        activate(result)
        select(allowancePage)
    }

    fun signOut(id: String) = runTask {
        val current = id == activeId
        val usable = accounts.filterNot(::needsLogin).map { it.id }.toSet()
        val result = withContext(Dispatchers.IO) { store.remove(id, usable) }
        if (current) clearReading(publish = false)
        expiredIds.remove(id)
        blockedUntil.remove(id)
        if (current) activate(result.state) else state = result.state
        options.removeHistory(id)
        if (result.cleanupPending) error = "Account removed. Local session cleanup is pending."
    }
}
