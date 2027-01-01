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
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class QuotaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        redraw(context)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(PERIODIC_JOB) == null) {
            scheduler.schedule(job(context, PERIODIC_JOB).setPeriodic(30 * 60_000L).build())
        }
        if (scheduler.getPendingJob(REFRESH_JOB) == null) {
            scheduler.schedule(job(context, REFRESH_JOB).build())
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, manager, id)
    }

    override fun onDisabled(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.cancel(PERIODIC_JOB)
        scheduler.cancel(REFRESH_JOB)
        scheduler.cancel(RESET_JOB)
    }

    companion object {
        private const val PERIODIC_JOB = 1901
        private const val REFRESH_JOB = 1902
        private const val RESET_JOB = 1903
        const val OPEN_WINDOW = "io.glyphcodex.OPEN_WIDGET_WINDOW"
        const val WINDOW_EXTRA = "quota_window"

        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, QuotaWidgetRefresh::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

        private fun cache(context: Context) = context.getSharedPreferences("quota_widget", Context.MODE_PRIVATE)

        fun publish(context: Context, reading: Reading?, signedIn: Boolean, expired: Boolean) {
            val edit = cache(context).edit().clear()
                .putBoolean("signed_in", signedIn).putBoolean("expired", expired)
            if (reading != null) {
                edit.putLong("fetched", reading.fetched)
                for (page in listOf(Page.Daily, Page.Weekly)) {
                    val window = reading.window(page) ?: continue
                    edit.putString("${page.name}_label", window.shortName())
                        .putInt("${page.name}_left", window.amount(true).roundToInt().coerceIn(0, 100))
                        .putBoolean("${page.name}_limited", window.used >= 100.0)
                        .putLong("${page.name}_reset", window.reset ?: 0L)
                }
            }
            edit.apply()
            redraw(context)
        }

        fun redraw(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, QuotaWidget::class.java))
            ids.forEach { render(context, manager, it) }
            if (ids.isEmpty()) return
            val prefs = cache(context)
            val now = System.currentTimeMillis()
            val next = listOf(Page.Daily, Page.Weekly)
                .filter { prefs.getBoolean("${it.name}_limited", false) }
                .map { prefs.getLong("${it.name}_reset", 0L) * 1000 }
                .filter { it > now }
                .minOrNull()
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (next != null) {
                scheduler.schedule(JobInfo.Builder(RESET_JOB, ComponentName(context, QuotaWidgetRefresh::class.java))
                    .setMinimumLatency(next - now).build())
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = cache(context)
            val wide = manager.getAppWidgetOptions(id)
                .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= 250
            val widget = RemoteViews(context.packageName, R.layout.quota_widget)
            widget.removeAllViews(R.id.quota_windows)
            for (page in if (wide) listOf(Page.Daily, Page.Weekly) else listOf(Page.Daily)) {
                val cell = RemoteViews(context.packageName, R.layout.quota_widget_window)
                val key = page.name
                val remaining = prefs.getInt("${key}_left", -1)
                val reset = prefs.getLong("${key}_reset", 0L)
                val limited = prefs.getBoolean("${key}_limited", false)
                val untilReset = reset * 1000 - System.currentTimeMillis()
                val countdown = limited && reset > 0 && untilReset > 0
                cell.setTextViewText(R.id.quota_label, prefs.getString("${key}_label",
                    if (page == Page.Weekly) "Weekly" else "Short window"))
                cell.setViewVisibility(R.id.quota_countdown, if (countdown) View.VISIBLE else View.GONE)
                cell.setViewVisibility(R.id.quota_value, if (countdown) View.GONE else View.VISIBLE)
                if (countdown) {
                    cell.setChronometerCountDown(R.id.quota_countdown, true)
                    cell.setChronometer(R.id.quota_countdown, SystemClock.elapsedRealtime() + untilReset, null, true)
                } else {
                    cell.setTextViewText(R.id.quota_value, when {
                        prefs.getBoolean("expired", false) -> "Sign in again"
                        !prefs.getBoolean("signed_in", false) -> "Open GLYMIT"
                        limited && reset > 0 -> "Awaiting quota"
                        limited -> "Limit reached"
                        remaining >= 0 -> "${remaining}% left"
                        else -> "No reading"
                    })
                }
                cell.setViewVisibility(R.id.quota_bar, if (remaining >= 0) View.VISIBLE else View.GONE)
                cell.setProgressBar(R.id.quota_bar, 100, remaining.coerceAtLeast(0), false)
                cell.setTextViewText(R.id.quota_detail, when {
                    countdown -> "Until reset"
                    reset > 0 && untilReset > 0 -> exactTime(reset)
                    else -> ""
                })
                val intent = Intent(context, MainActivity::class.java).setAction(OPEN_WINDOW)
                    .putExtra(WINDOW_EXTRA, key)
                cell.setOnClickPendingIntent(R.id.quota_cell, PendingIntent.getActivity(
                    context, page.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                widget.addView(R.id.quota_windows, cell)
            }
            val fetched = prefs.getLong("fetched", 0L)
            widget.setTextViewText(R.id.quota_updated, if (fetched > 0) "Updated ${exactTime(fetched)}" else "")
            manager.updateAppWidget(id, widget)
        }
    }
}

class QuotaWidgetRefresh : JobService() {
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        jobs[params.jobId] = CoroutineScope(Dispatchers.Main).launch {
            QuotaWidget.redraw(this@QuotaWidgetRefresh)
            val model = (application as GlyphApp).model
            model.initialLoad?.join()
            model.refreshFromWidget()?.join()
            QuotaWidget.redraw(this@QuotaWidgetRefresh)
            jobs.remove(params.jobId)
            jobFinished(params, false)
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
