package com.mastertracker.masterusage

import android.app.Activity
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class LogBounds(
    val earliestUsageMillis: Long?,
    val earliestDataMillis: Long?,
    val lastScannedMillis: Long
) {
    companion object {
        fun empty(): LogBounds = LogBounds(null, null, 0L)
    }
}

/**
 * Discovers the earliest actually available timestamps in UsageStatsManager and NetworkStatsManager
 * using fast chunked backwards probes so IPC calls never hang or freeze on any OEM ROM.
 */
object LogBoundsManager {
    const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val MAX_USAGE_PROBE_DAYS = 30
    private const val MAX_DATA_PROBE_DAYS = 180
    private const val DATA_STEP_DAYS = 7

    private val isScanning = AtomicBoolean(false)

    fun getCachedBounds(context: Context): LogBounds {
        return SafeStateManager.getLkgLogBounds(context)
    }

    fun shouldAutoRescanOnOpen(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!SafeStateManager.isAutoRescanEnabled(context)) return false
        if (!SafeGuards.safeHasUsageStatsPermission(context)) return false
        val current = getCachedBounds(context)
        return current.lastScannedMillis <= 0L || (nowMs - current.lastScannedMillis) >= THREE_DAYS_MS
    }

    fun startOfDay(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun endOfDay(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return cal.timeInMillis
    }

    fun isSameDay(aMs: Long, bMs: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = aMs }
        val b = Calendar.getInstance().apply { timeInMillis = bMs }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    fun clampToBounds(timeMs: Long, earliestMs: Long?, nowMs: Long = System.currentTimeMillis()): Long {
        var result = timeMs.coerceAtMost(nowMs)
        if (earliestMs != null && result < earliestMs) {
            result = earliestMs
        }
        return result
    }

    fun formatSinceDateTime(timeMs: Long): String {
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(timeMs))
    }

    fun formatTimeOnly(timeMs: Long): String {
        return SimpleDateFormat("hh:mm a", Locale.US).format(Date(timeMs))
    }

    /**
     * Non-blocking safe rescan wrapped in SafeExecutor's 8-second timeout guard.
     * Commits atomically as LKG only when valid; otherwise preserves the previous LKG snapshot.
     */
    fun rescanSafely(
        context: Context,
        activity: Activity? = null,
        onComplete: ((bounds: LogBounds, rolledBack: Boolean) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        if (!SafeGuards.safeHasUsageStatsPermission(appContext)) {
            onComplete?.invoke(getCachedBounds(appContext), false)
            return
        }
        if (!isScanning.compareAndSet(false, true)) {
            onComplete?.invoke(getCachedBounds(appContext), false)
            return
        }

        SafeExecutor.executeWithTimeout(
            timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
            activity = activity,
            task = {
                try {
                    val now = System.currentTimeMillis()
                    val earliestUsage = probeEarliestUsageMillis(appContext, now)
                    val earliestData = probeEarliestDataMillis(appContext, now)
                    val candidate = LogBounds(
                        earliestUsageMillis = earliestUsage,
                        earliestDataMillis = earliestData,
                        lastScannedMillis = now
                    )
                    SafeStateManager.stagePendingLogBounds(appContext, candidate)
                    val committed = SafeStateManager.commitLkgLogBounds(appContext, candidate)
                    if (!committed) {
                        throw IllegalStateException("Invalid log bounds candidate")
                    }
                    candidate
                } finally {
                    isScanning.set(false)
                }
            },
            onSuccess = { fresh ->
                onComplete?.invoke(fresh, false)
            },
            onRollbackFallback = {
                isScanning.set(false)
                val fallback = getCachedBounds(appContext)
                onComplete?.invoke(fallback, true)
            }
        )
    }

    /**
     * Synchronous timeout-guarded rescan used by LogRescanJobService inside a background thread.
     */
    fun rescanBlockingSafely(context: Context): Boolean {
        val appContext = context.applicationContext
        if (!SafeGuards.safeHasUsageStatsPermission(appContext)) return false
        if (!isScanning.compareAndSet(false, true)) return false

        return try {
            val fresh = SafeExecutor.executeBlockingWithTimeout(SafeExecutor.DEFAULT_TIMEOUT_MS) {
                val now = System.currentTimeMillis()
                val earliestUsage = probeEarliestUsageMillis(appContext, now)
                val earliestData = probeEarliestDataMillis(appContext, now)
                LogBounds(earliestUsage, earliestData, now)
            }
            if (fresh != null) {
                SafeStateManager.stagePendingLogBounds(appContext, fresh)
                SafeStateManager.commitLkgLogBounds(appContext, fresh)
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        } finally {
            isScanning.set(false)
        }
    }

    /**
     * Walks backwards in safe 1-day IPC chunks (up to 30 days back) to find the earliest
     * non-empty UsageEvents day, then returns the earliest valid event timestamp in that day.
     */
    private fun probeEarliestUsageMillis(context: Context, nowMs: Long): Long? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val todayStart = startOfDay(nowMs)
        var earliestFound: Long? = null
        val event = UsageEvents.Event()

        for (daysAgo in 0 until MAX_USAGE_PROBE_DAYS) {
            if (Thread.currentThread().isInterrupted) break
            val dayStart = todayStart - (daysAgo.toLong() * DAY_MS)
            val dayEnd = if (daysAgo == 0) nowMs else (dayStart + DAY_MS - 1L)
            if (dayEnd <= dayStart) continue

            var dayEarliest: Long? = null
            try {
                val events = usm.queryEvents(dayStart, dayEnd)
                if (events != null) {
                    while (events.hasNextEvent()) {
                        if (Thread.currentThread().isInterrupted) break
                        events.getNextEvent(event)
                        val ts = event.timeStamp
                        if (ts in dayStart..dayEnd) {
                            if (dayEarliest == null || ts < dayEarliest) {
                                dayEarliest = ts
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Skip unreadable day safely and retain any earlier valid timestamp.
            }

            if (dayEarliest != null) {
                earliestFound = dayEarliest
            } else if (earliestFound != null && daysAgo > 2) {
                // Allow a 2-day gap (e.g., phone powered off), stop once logs clearly end.
                break
            }
        }
        return earliestFound
    }

    /**
     * API 23+ only. Probes backwards using lightweight querySummaryForDevice() in 7-day steps
     * (up to 180 days back) across Mobile & Wi-Fi, then narrows to the earliest non-zero bucket.
     */
    @Suppress("DEPRECATION")
    private fun probeEarliestDataMillis(context: Context, nowMs: Long): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return null

        val todayStart = startOfDay(nowMs)
        val wifiSub = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) null else ""
        var earliestNonZeroStepStart: Long? = null
        var earliestNonZeroStepEnd: Long? = null

        var daysBack = 0
        while (daysBack < MAX_DATA_PROBE_DAYS) {
            if (Thread.currentThread().isInterrupted) break
            val winEnd = (todayStart - (daysBack.toLong() * DAY_MS)) + DAY_MS - 1L
            val stepEnd = if (winEnd > nowMs) nowMs else winEnd
            val winStart = todayStart - ((daysBack + DATA_STEP_DAYS - 1).toLong() * DAY_MS)
            if (stepEnd <= winStart) break

            val hasData = hasDeviceDataInRange(nsm, ConnectivityManager.TYPE_WIFI, wifiSub, winStart, stepEnd) ||
                hasDeviceDataInRange(nsm, ConnectivityManager.TYPE_MOBILE, null, winStart, stepEnd)

            if (hasData) {
                earliestNonZeroStepStart = winStart
                earliestNonZeroStepEnd = stepEnd
            } else if (earliestNonZeroStepStart != null) {
                // Stop once we hit an empty 7-day step past the oldest active window.
                break
            }
            daysBack += DATA_STEP_DAYS
        }

        val stepStart = earliestNonZeroStepStart ?: return null
        val stepEnd = earliestNonZeroStepEnd ?: nowMs

        // Narrow down to the earliest non-zero 1-day slice inside that 7-day window.
        var cursor = stepStart
        while (cursor < stepEnd) {
            if (Thread.currentThread().isInterrupted) break
            val sliceEnd = (cursor + DAY_MS - 1L).coerceAtMost(stepEnd)
            val sliceHasData =
                hasDeviceDataInRange(nsm, ConnectivityManager.TYPE_WIFI, wifiSub, cursor, sliceEnd) ||
                    hasDeviceDataInRange(nsm, ConnectivityManager.TYPE_MOBILE, null, cursor, sliceEnd)

            if (sliceHasData) {
                val exactBucket = findEarliestBucketTimestamp(nsm, cursor, sliceEnd, wifiSub)
                return exactBucket ?: cursor
            }
            cursor += DAY_MS
        }
        return stepStart
    }

    @Suppress("DEPRECATION")
    private fun hasDeviceDataInRange(
        nsm: NetworkStatsManager,
        networkType: Int,
        subscriberId: String?,
        startMs: Long,
        endMs: Long
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return try {
            val bucket = nsm.querySummaryForDevice(networkType, subscriberId, startMs, endMs)
            bucket != null && (bucket.rxBytes + bucket.txBytes) > 0L
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun findEarliestBucketTimestamp(
        nsm: NetworkStatsManager,
        dayStart: Long,
        dayEnd: Long,
        wifiSub: String?
    ): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val wifiTs = earliestBucketForNetwork(nsm, ConnectivityManager.TYPE_WIFI, wifiSub, dayStart, dayEnd)
        val mobileTs = earliestBucketForNetwork(nsm, ConnectivityManager.TYPE_MOBILE, null, dayStart, dayEnd)
        return listOfNotNull(wifiTs, mobileTs).minOrNull()
    }

    @Suppress("DEPRECATION")
    private fun earliestBucketForNetwork(
        nsm: NetworkStatsManager,
        networkType: Int,
        subscriberId: String?,
        startMs: Long,
        endMs: Long
    ): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        var stats: NetworkStats? = null
        var earliest: Long? = null
        try {
            stats = nsm.querySummary(networkType, subscriberId, startMs, endMs)
            if (stats != null) {
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    if (Thread.currentThread().isInterrupted) break
                    stats.getNextBucket(bucket)
                    if (bucket.rxBytes + bucket.txBytes > 0L) {
                        val ts = bucket.startTimeStamp
                        if (ts > 0L && (earliest == null || ts < earliest)) {
                            earliest = ts
                        }
                    }
                }
            }
        } catch (_: SecurityException) {
            return null
        } catch (_: Throwable) {
            return earliest
        } finally {
            try {
                stats?.close()
            } catch (_: Throwable) {
                // Guard against OEM close exceptions.
            }
        }
        return earliest
    }
}
