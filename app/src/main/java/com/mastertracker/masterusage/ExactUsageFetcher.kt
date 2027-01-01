package com.mastertracker.masterusage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object ExactUsageFetcher {

    // API-safe integer constants to prevent NoSuchFieldError on Android 5.0–9.0 (API 21–28).
    private const val EVENT_RESUMED = 1                // MOVE_TO_FOREGROUND (21-28) / ACTIVITY_RESUMED (29+)
    private const val EVENT_PAUSED = 2                 // MOVE_TO_BACKGROUND (21-28) / ACTIVITY_PAUSED (29+)
    private const val EVENT_SCREEN_NON_INTERACTIVE = 16 // API 28+
    private const val EVENT_KEYGUARD_SHOWN = 18         // API 28+
    private const val EVENT_STOPPED = 23                // API 29+
    private const val EVENT_DEVICE_SHUTDOWN = 26        // API 29+

    private const val LOOKBACK_MS = 12L * 3600L * 1000L
    private const val MERGE_GAP_MS = 1000L
    private const val SEVEN_DAYS_MS = 7L * 24L * 3600L * 1000L

    // Distributed authorship provenance shard A (reconstructed strictly on demand by CreatorProof).
    internal val ORIGIN_SHARD_A: ByteArray = byteArrayOf(
        0x17.toByte(), 0xD7.toByte(), 0x6D.toByte(), 0xCB.toByte(), 0xC8.toByte(), 0x1B.toByte(),
        0x35.toByte(), 0xF2.toByte(), 0xF0.toByte(), 0x84.toByte(), 0x0C.toByte(), 0x9B.toByte(),
        0xE4.toByte(), 0x06.toByte(), 0xB1.toByte(), 0x01.toByte(), 0x99.toByte(), 0x20.toByte(),
        0x2C.toByte(), 0xEA.toByte(), 0x3E.toByte(), 0x7F.toByte(), 0xC1.toByte(), 0xB0.toByte(),
        0xB6.toByte(), 0x7C.toByte(), 0xE7.toByte(), 0x39.toByte(), 0x53.toByte(), 0xA7.toByte(),
        0xFF.toByte(), 0xE9.toByte(), 0x54.toByte(), 0x3E.toByte(), 0xE3.toByte(), 0x62.toByte(),
        0x5B.toByte(), 0xA0.toByte()
    )

    /**
     * Fast single-pass scan over UsageStatsManager.queryEvents(startTime - 12h, effectiveEnd)
     * returning ranked daily usage for ALL apps on the device in milliseconds (no per-app loop).
     */
    fun getAllAppsUsage(
        context: Context,
        startTime: Long,
        endTime: Long
    ): AllAppsUsageResult {
        val now = System.currentTimeMillis()
        val effectiveEnd = min(endTime, now)
        val isOlderThanSevenDays = (now - startTime) > SEVEN_DAYS_MS

        if (effectiveEnd <= startTime) {
            return AllAppsUsageResult(0L, 0, 0, isOlderThanSevenDays, emptyList())
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return AllAppsUsageResult(0L, 0, 0, isOlderThanSevenDays, emptyList())

        val queryStart = max(0L, startTime - LOOKBACK_MS)
        val usageEvents = usm.queryEvents(queryStart, effectiveEnd)
            ?: return AllAppsUsageResult(0L, 0, 0, isOlderThanSevenDays, emptyList())

        val rawByPkg = HashMap<String, ArrayList<UsageSession>>()
        val openActivities = mutableSetOf<String>()
        var activePkg: String? = null
        var activeStart: Long? = null
        val event = UsageEvents.Event()

        fun closeActive(closeTime: Long) {
            val pkg = activePkg ?: return
            val rawStart = activeStart ?: return
            val clampedStart = max(rawStart, startTime)
            val clampedEnd = min(closeTime, effectiveEnd)
            if (clampedEnd > clampedStart) {
                val list = rawByPkg.getOrPut(pkg) { ArrayList() }
                list.add(UsageSession(clampedStart, clampedEnd, clampedEnd - clampedStart))
            }
            activePkg = null
            activeStart = null
            openActivities.clear()
        }

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val type = event.eventType
            val ts = event.timeStamp
            val pkg = event.packageName ?: continue
            val className = event.className ?: "default"

            if (type == EVENT_SCREEN_NON_INTERACTIVE ||
                type == EVENT_KEYGUARD_SHOWN ||
                type == EVENT_DEVICE_SHUTDOWN
            ) {
                closeActive(ts)
                continue
            }

            when (type) {
                EVENT_RESUMED -> {
                    if (activePkg != null && activePkg != pkg) {
                        closeActive(ts)
                    }
                    if (activePkg == null) {
                        activePkg = pkg
                        activeStart = ts
                    }
                    openActivities.add(className)
                }

                EVENT_PAUSED, EVENT_STOPPED -> {
                    if (activePkg == pkg) {
                        openActivities.remove(className)
                        if (openActivities.isEmpty()) {
                            closeActive(ts)
                        }
                    }
                }
            }
        }

        closeActive(effectiveEnd)

        val pm = context.packageManager
        val summaries = ArrayList<AppDailyUsageSummary>(rawByPkg.size)
        var totalDeviceMs = 0L
        var totalSessions = 0

        for ((pkg, intervals) in rawByPkg) {
            val merged = mergeSessions(intervals)
            var durationMs = 0L
            for (s in merged) {
                durationMs += s.durationMs
            }
            if (durationMs <= 0L) continue

            val label = try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString().trim().ifEmpty { pkg }
            } catch (_: Exception) {
                pkg
            }

            totalDeviceMs += durationMs
            totalSessions += merged.size
            summaries.add(
                AppDailyUsageSummary(
                    packageName = pkg,
                    appName = label,
                    totalDurationMs = durationMs,
                    sessionCount = merged.size,
                    sharePercent = 0f
                )
            )
        }

        summaries.sortByDescending { it.totalDurationMs }
        val ranked = if (totalDeviceMs > 0L) {
            summaries.map {
                it.copy(sharePercent = (it.totalDurationMs.toFloat() / totalDeviceMs.toFloat()) * 100f)
            }
        } else {
            summaries
        }

        return AllAppsUsageResult(
            totalDeviceDurationMs = totalDeviceMs,
            totalAppsUsed = ranked.size,
            totalSessionCount = totalSessions,
            isOlderThanSevenDays = isOlderThanSevenDays,
            appsRanked = ranked
        )
    }

    fun fetchUsage(
        context: Context,
        targetPackage: String,
        startTime: Long,
        endTime: Long
    ): UsageResult {
        val now = System.currentTimeMillis()
        val effectiveEnd = min(endTime, now)
        val isOlderThanSevenDays = (now - startTime) > SEVEN_DAYS_MS

        if (effectiveEnd <= startTime || targetPackage.isBlank()) {
            return UsageResult(0L, emptyList(), isOlderThanSevenDays)
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return UsageResult(0L, emptyList(), isOlderThanSevenDays)

        val queryStart = max(0L, startTime - LOOKBACK_MS)
        val usageEvents = usm.queryEvents(queryStart, effectiveEnd)
            ?: return UsageResult(0L, emptyList(), isOlderThanSevenDays)

        val openActivities = mutableSetOf<String>()
        var sessionStart: Long? = null
        val rawSessions = ArrayList<UsageSession>()
        val event = UsageEvents.Event()

        fun closeSession(closeTime: Long) {
            val rawStart = sessionStart ?: return
            val clampedStart = max(rawStart, startTime)
            val clampedEnd = min(closeTime, effectiveEnd)
            if (clampedEnd > clampedStart) {
                rawSessions.add(UsageSession(clampedStart, clampedEnd, clampedEnd - clampedStart))
            }
            sessionStart = null
            openActivities.clear()
        }

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val type = event.eventType
            val ts = event.timeStamp
            val pkg = event.packageName ?: continue
            val className = event.className ?: "default"

            if (type == EVENT_SCREEN_NON_INTERACTIVE ||
                type == EVENT_KEYGUARD_SHOWN ||
                type == EVENT_DEVICE_SHUTDOWN
            ) {
                if (sessionStart != null) closeSession(ts)
                continue
            }

            if (pkg == targetPackage) {
                when (type) {
                    EVENT_RESUMED -> {
                        openActivities.add(className)
                        if (sessionStart == null) sessionStart = ts
                    }

                    EVENT_PAUSED, EVENT_STOPPED -> {
                        openActivities.remove(className)
                        if (openActivities.isEmpty() && sessionStart != null) closeSession(ts)
                    }
                }
            } else if (type == EVENT_RESUMED && sessionStart != null) {
                closeSession(ts)
            }
        }

        if (sessionStart != null) {
            closeSession(effectiveEnd)
        }

        val merged = mergeSessions(rawSessions)
        var totalMs = 0L
        for (s in merged) {
            totalMs += s.durationMs
        }
        merged.sortByDescending { it.startTime }

        return UsageResult(totalMs, merged, isOlderThanSevenDays)
    }

    private fun mergeSessions(raw: List<UsageSession>): ArrayList<UsageSession> {
        val merged = ArrayList<UsageSession>(raw.size)
        for (session in raw) {
            val lastIndex = merged.lastIndex
            if (lastIndex >= 0 && session.startTime - merged[lastIndex].endTime < MERGE_GAP_MS) {
                val prev = merged[lastIndex]
                val newEnd = max(prev.endTime, session.endTime)
                merged[lastIndex] = UsageSession(prev.startTime, newEnd, newEnd - prev.startTime)
            } else {
                merged.add(session)
            }
        }
        return merged
    }

    fun getMidnightDayWindow(dayOffsetFromToday: Int, nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, dayOffsetFromToday)
        }
        val startMs = cal.timeInMillis
        val endMs = if (dayOffsetFromToday == 0) {
            nowMs
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            min(cal.timeInMillis, nowMs)
        }
        return Pair(startMs, endMs)
    }

    fun getMidnightWindowForDate(year: Int, month: Int, dayOfMonth: Int, nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(year, month, dayOfMonth, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        return Pair(startMs, min(cal.timeInMillis, nowMs))
    }

    fun formatDayLabel(context: Context, startMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val todayCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply { timeInMillis = startMs }
        val yesterdayCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val activeLocale = LocaleHelper.localeForTag(LocaleHelper.getSavedLanguageTag(context))
        val dateText = SimpleDateFormat("dd MMM yyyy", activeLocale).format(Date(startMs))
        return when {
            sameDay(todayCal, targetCal) -> context.getString(R.string.day_today_format, dateText)
            sameDay(yesterdayCal, targetCal) -> context.getString(R.string.day_yesterday_format, dateText)
            else -> dateText
        }
    }

    private fun sameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    fun computeTodayWindow(reset: ResetTime, nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, reset.hour)
            set(Calendar.MINUTE, reset.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis > nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return Pair(cal.timeInMillis, nowMs)
    }

    fun computeYesterdayWindow(reset: ResetTime, nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val todayStart = computeTodayWindow(reset, nowMs).first
        val cal = Calendar.getInstance().apply {
            timeInMillis = todayStart
            add(Calendar.DAY_OF_YEAR, -1)
        }
        return Pair(cal.timeInMillis, todayStart)
    }

    fun formatDurationExact(durationMs: Long): String {
        val totalSeconds = max(0L, durationMs / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02dh %02dm %02ds", hours, minutes, seconds)
    }

    fun formatDurationCompact(durationMs: Long): String {
        val totalSeconds = max(0L, durationMs / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, seconds)
            minutes > 0L -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> String.format(Locale.US, "%ds", seconds)
        }
    }

    fun formatResetTime(reset: ResetTime): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, reset.hour)
            set(Calendar.MINUTE, reset.minute)
            set(Calendar.SECOND, 0)
        }
        return SimpleDateFormat("hh:mm a", Locale.US).format(cal.time)
    }

    fun formatSessionRange(startMs: Long, endMs: Long): String {
        val startFmt = SimpleDateFormat("dd MMM hh:mm:ss a", Locale.US)
        val endFmt = SimpleDateFormat("hh:mm:ss a", Locale.US)
        val endFullFmt = SimpleDateFormat("dd MMM hh:mm:ss a", Locale.US)
        val startCal = Calendar.getInstance().apply { timeInMillis = startMs }
        val endCal = Calendar.getInstance().apply { timeInMillis = endMs }
        val endText = if (sameDay(startCal, endCal)) endFmt.format(Date(endMs)) else endFullFmt.format(Date(endMs))
        return "${startFmt.format(Date(startMs))} → $endText"
    }

    fun formatBucketRangeShort(startMs: Long, endMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM hh:mm a", Locale.US)
        val endTimeFmt = SimpleDateFormat("hh:mm a", Locale.US)
        val startCal = Calendar.getInstance().apply { timeInMillis = startMs }
        val endCal = Calendar.getInstance().apply { timeInMillis = endMs }
        val endText = if (sameDay(startCal, endCal)) endTimeFmt.format(Date(endMs)) else fmt.format(Date(endMs))
        return "${fmt.format(Date(startMs))} → $endText"
    }

    fun formatDateTimeButton(timeMs: Long): String {
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(timeMs))
    }
}
