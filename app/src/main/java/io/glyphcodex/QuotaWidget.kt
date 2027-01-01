package io.glyphcodex

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun quotaPages(resets: Map<Page, Long>, now: Long, exhausted: Set<Page> = emptySet()): List<Page> =
    resets.entries
        .filter { it.value == 0L || it.value > now }
        .sortedWith(compareBy({ it.key !in exhausted }, { if (it.value == 0L) Long.MAX_VALUE else it.value }))
        .map { it.key }

private const val MAX_AGE_SECONDS = 30 * 60L

internal fun widgetReadingIsStale(fetched: Long, now: Long) =
    fetched <= 0 || now - fetched !in 0 until MAX_AGE_SECONDS

private fun quotaValue(remaining: Float): CharSequence {
    val number = usageLabel(remaining).removeSuffix("%")
    return SpannableString("$number%").apply {
        setSpan(RelativeSizeSpan(0.48f), number.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

class QuotaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = widgetIds(context)
            if (ids.isNotEmpty()) onUpdate(context, manager, ids)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        redraw(context)
        syncChecks(context)
        requestRefresh(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, manager, intArrayOf(id))
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val edit = choices(context).edit()
        ids.forEach { edit.remove(it.toString()) }
        edit.apply()
    }

    override fun onDisabled(context: Context) {
        syncChecks(context)
        context.getSystemService(JobScheduler::class.java).cancel(REDRAW_JOB)
    }

    companion object {
        private const val PERIODIC_JOB = 1901
        private const val REFRESH_INTERVAL_MS = 15 * 60_000L
        private const val REFRESH_JOB = 1902
        internal const val REDRAW_JOB = 1903
        const val OPEN_WINDOW = "io.glyphcodex.OPEN_WIDGET_WINDOW"
        const val WINDOW_EXTRA = "quota_window"

        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, QuotaWidgetRefresh::class.java)).apply {
                if (id != REDRAW_JOB) setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            }

        fun syncChecks(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val options = context.getSharedPreferences("options", Context.MODE_PRIVATE)
            val alerts = listOf(Option.Early, Option.Late, Option.Reset).any { options.getBoolean(it.name, false) }
            val state = cache(context)
            val enabled = state.getBoolean("signed_in", false) && !state.getBoolean("expired", false) &&
                (widgetIds(context).isNotEmpty() || alerts)
            if (!enabled) {
                scheduler.cancel(PERIODIC_JOB)
                scheduler.cancel(REFRESH_JOB)
            } else if (scheduler.getPendingJob(PERIODIC_JOB)?.intervalMillis != REFRESH_INTERVAL_MS) {
                scheduler.schedule(job(context, PERIODIC_JOB).setPeriodic(REFRESH_INTERVAL_MS).setPersisted(true).build())
            }
        }

        fun requestRefresh(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REFRESH_JOB) == null) scheduler.schedule(job(context, REFRESH_JOB).build())
        }

        internal fun widgetIds(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, QuotaWidget::class.java))

        private fun cache(context: Context) = context.getSharedPreferences("quota_widget", Context.MODE_PRIVATE)

        private fun choices(context: Context) = context.getSharedPreferences("quota_widget_choices", Context.MODE_PRIVATE)

        fun configure(context: Context, id: Int, choice: String) {
            choices(context).edit().putString(id.toString(), choice).apply()
            val manager = AppWidgetManager.getInstance(context)
            render(context, manager, intArrayOf(id))
            syncChecks(context)
            requestRefresh(context)
        }

        fun restoreAccount(context: Context, accountId: String) {
            val cached = cache(context)
            if (cached.getString("account", null) != accountId) {
                publish(context, null, accountId, expired = false)
            } else {
                syncChecks(context)
                redraw(context)
            }
        }

        fun publish(context: Context, reading: Reading?, accountId: String?, expired: Boolean) {
            val edit = cache(context).edit().clear()
                .putString("account", accountId)
                .putBoolean("signed_in", accountId != null).putBoolean("expired", expired)
            if (reading != null) {
                edit.putLong("fetched", reading.fetched)
                for (page in listOf(Page.Daily, Page.Weekly)) {
                    val window = reading.window(page) ?: continue
                    edit.putString("${page.name}_label", window.shortName())
                        .putFloat("${page.name}_remaining", window.amount(true).toFloat())
                        .putBoolean("${page.name}_limited", window.used >= 100.0)
                        .putLong("${page.name}_reset", window.reset ?: 0L)
                }
            }
            edit.apply()
            syncChecks(context)
            redraw(context)
        }

        fun redraw(context: Context) {
            val ids = widgetIds(context)
            if (ids.isNotEmpty()) render(context, AppWidgetManager.getInstance(context), ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = cache(context)
            val now = System.currentTimeMillis() / 1000
            val fetched = prefs.getLong("fetched", 0)
            val stale = widgetReadingIsStale(fetched, now)
            val resets = listOf(Page.Daily, Page.Weekly)
                .filter { prefs.contains("${it.name}_remaining") }
                .associateWith { prefs.getLong("${it.name}_reset", 0L) }
            val exhausted = resets.keys.filter { prefs.getBoolean("${it.name}_limited", false) }.toSet()
            val automatic = quotaPages(resets, now, exhausted).firstOrNull() ?: resets.keys.firstOrNull()
            val settings = choices(context)
            for (id in ids) {
                val choice = settings.getString(id.toString(), null)
                val wide = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= 250
                if (wide && (choice == null || choice == "both")) {
                    val widget = RemoteViews(context.packageName, R.layout.quota_widget_wide)
                    widget.removeAllViews(R.id.quota_windows)
                    for (page in listOf(Page.Daily, Page.Weekly)) {
                        widget.addView(R.id.quota_windows, renderPage(context, prefs, page, resets[page], now, fetched, stale, cell = true))
                    }
                    manager.updateAppWidget(id, widget)
                } else {
                    val page = listOf(Page.Daily, Page.Weekly).find { it.name == choice } ?: automatic
                    manager.updateAppWidget(id, renderPage(context, prefs, page, resets[page], now, fetched, stale))
                }
            }

            val scheduler = context.getSystemService(JobScheduler::class.java)
            val expiry = (fetched + MAX_AGE_SECONDS).takeUnless { stale }
            val next = (resets.values + listOfNotNull(expiry)).filter { it > now }.minOrNull()
            if (next == null) scheduler.cancel(REDRAW_JOB)
            else scheduler.schedule(job(context, REDRAW_JOB)
                .setMinimumLatency((next - now) * 1000).setOverrideDeadline((next - now) * 1000).build())
        }

        private fun renderPage(
            context: Context, prefs: SharedPreferences, page: Page?, reset: Long?,
            now: Long, fetched: Long, stale: Boolean, cell: Boolean = false
        ): RemoteViews {
            val target = page ?: Page.Daily
            val remaining = prefs.getFloat("${target.name}_remaining", -1f)
            val limited = prefs.getBoolean("${target.name}_limited", false)
            val expired = prefs.getBoolean("expired", false)
            val signedIn = prefs.getBoolean("signed_in", false)
            val resetPassed = reset != null && reset in 1..now
            val current = page != null && reset != null && !stale && !resetPassed && signedIn && !expired
            val layout = if (cell) R.layout.quota_widget_window else R.layout.quota_widget
            val widget = RemoteViews(context.packageName, layout)
            val showBar = current && remaining >= 0 && !limited
            widget.setViewVisibility(R.id.quota_bar, if (showBar) View.VISIBLE else View.GONE)
            if (showBar) widget.setProgressBar(R.id.quota_bar, 100, remaining.roundToInt().coerceAtLeast(1), false)
            widget.setTextViewText(R.id.quota_heading,
                page?.let { prefs.getString("${it.name}_label", it.title) } ?: "Codex")
            widget.setTextViewText(R.id.quota_value, when {
                expired -> "Sign in again"
                !signedIn -> "Open app"
                resetPassed -> "Awaiting quota"
                reset == null -> "No reading"
                stale -> "Quota out of date"
                limited -> "Limit reached"
                else -> quotaValue(remaining)
            })
            val detail = when {
                !signedIn || expired -> null
                current && limited && reset > 0 -> "Reset ${exactTime(reset)}"
                fetched > 0L -> "Read ${exactTime(fetched)}"
                else -> null
            }
            widget.setViewVisibility(R.id.quota_detail, if (detail == null) View.GONE else View.VISIBLE)
            widget.setTextViewText(R.id.quota_detail, detail)
            val open = Intent(context, MainActivity::class.java).setAction(OPEN_WINDOW)
                .putExtra(WINDOW_EXTRA, target.name)
            val launch = PendingIntent.getActivity(context, target.ordinal, open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            widget.setOnClickPendingIntent(if (cell) R.id.quota_cell else android.R.id.background, launch)
            return widget
        }
    }
}

class QuotaWidgetSettings : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id !in QuotaWidget.widgetIds(this)) {
            finish()
            return
        }
        setContent {
            MaterialTheme {
                Surface {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                        Text("Quota window", style = MaterialTheme.typography.headlineSmall)
                        listOf(
                            "auto" to "Automatic", Page.Daily.name to "Short-term",
                            Page.Weekly.name to "Weekly", "both" to "Both on wide widgets"
                        ).forEach { (choice, label) ->
                                TextButton(onClick = {
                                    QuotaWidget.configure(this@QuotaWidgetSettings, id, choice)
                                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                    finish()
                                }) { Text(label) }
                            }
                    }
                }
            }
        }
    }
}

class QuotaWidgetRefresh : JobService() {
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        jobs[params.jobId] = CoroutineScope(Dispatchers.Main).launch {
            val redrawOnly = params.jobId == QuotaWidget.REDRAW_JOB
            if (!redrawOnly) {
                val model = (application as GlyphApp).model
                model.initialLoad?.join()
                model.refreshFromWidget()?.join()
            }
            jobs.remove(params.jobId)
            jobFinished(params, false)
            QuotaWidget.redraw(this@QuotaWidgetRefresh)
            if (redrawOnly) QuotaWidget.requestRefresh(this@QuotaWidgetRefresh)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        jobs.values.forEach { it.cancel() }
        super.onDestroy()
    }
}
