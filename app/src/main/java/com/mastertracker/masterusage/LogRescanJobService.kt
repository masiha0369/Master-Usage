package com.mastertracker.masterusage

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Native JobScheduler job refreshing device log availability bounds once every 3 days.
 * Uses setPersisted(false) so ZERO boot permission is required, and battery-not-low on API 26+.
 */
class LogRescanJobService : JobService() {

    private val jobExecutor = Executors.newSingleThreadExecutor()
    private var activeTask: Future<*>? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!SafeStateManager.isAutoRescanEnabled(this) ||
            !SafeGuards.safeHasUsageStatsPermission(this)
        ) {
            jobFinished(params, false)
            return false
        }

        activeTask = try {
            jobExecutor.submit {
                try {
                    LogBoundsManager.rescanBlockingSafely(applicationContext)
                } catch (_: Throwable) {
                    // Keep previous LKG bounds silently.
                } finally {
                    try {
                        jobFinished(params, false)
                    } catch (_: Throwable) {
                        // Ignore if system already stopped the job.
                    }
                }
            }
        } catch (_: Throwable) {
            jobFinished(params, false)
            return false
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        try {
            activeTask?.cancel(true)
        } catch (_: Throwable) {
            // Safe no-op.
        }
        return false
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            jobExecutor.shutdownNow()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    companion object {
        const val JOB_ID = 4301

        fun scheduleIfEnabled(context: Context) {
            val appContext = context.applicationContext
            if (!SafeStateManager.isAutoRescanEnabled(appContext)) {
                cancel(appContext)
                return
            }
            if (!SafeGuards.safeHasUsageStatsPermission(appContext)) return

            try {
                val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return
                val component = ComponentName(appContext, LogRescanJobService::class.java)
                val builder = JobInfo.Builder(JOB_ID, component)
                    .setPeriodic(LogBoundsManager.THREE_DAYS_MS)
                    .setPersisted(false)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setRequiresBatteryNotLow(true)
                }

                scheduler.schedule(builder.build())
            } catch (_: Throwable) {
                // OEM background-restriction fallback: on-open check in MainActivity covers 3-day rescan.
            }
        }

        fun cancel(context: Context) {
            try {
                val scheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return
                scheduler.cancel(JOB_ID)
            } catch (_: Throwable) {
                // Safe no-op.
            }
        }
    }
}
