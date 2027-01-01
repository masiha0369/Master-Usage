package com.mastertracker.masterusage

import android.app.Activity
import android.app.AppOpsManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Dedicated anti-hang timeout guard using native Executors + Future.get(timeoutMs).
 * Never blocks the UI thread and cancels stalled OEM binder calls cleanly after 8 seconds.
 */
object SafeExecutor {
    const val DEFAULT_TIMEOUT_MS = 8000L

    private val workerCounter = AtomicInteger(1)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val workerPool = Executors.newCachedThreadPool(ThreadFactory { runnable ->
        Thread(runnable, "mut-worker-${workerCounter.getAndIncrement()}").apply {
            isDaemon = true
        }
    })

    private val watchdogPool = Executors.newCachedThreadPool(ThreadFactory { runnable ->
        Thread(runnable, "mut-watchdog-${workerCounter.getAndIncrement()}").apply {
            isDaemon = true
        }
    })

    fun isActivityAlive(activity: Activity?): Boolean {
        if (activity == null) return false
        if (activity.isFinishing) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            !activity.isDestroyed
        } else {
            true
        }
    }

    fun <T> executeWithTimeout(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        activity: Activity? = null,
        task: () -> T,
        onSuccess: (T) -> Unit,
        onRollbackFallback: (Throwable) -> Unit
    ): Future<*> {
        val workerFuture: Future<T> = try {
            workerPool.submit<T> { task() }
        } catch (t: Throwable) {
            mainHandler.post {
                if (activity == null || isActivityAlive(activity)) {
                    onRollbackFallback(t)
                }
            }
            return workerPool.submit {}
        }

        return watchdogPool.submit {
            try {
                val value = workerFuture.get(timeoutMs, TimeUnit.MILLISECONDS)
                mainHandler.post {
                    if (activity == null || isActivityAlive(activity)) {
                        try {
                            onSuccess(value)
                        } catch (uiErr: Throwable) {
                            onRollbackFallback(uiErr)
                        }
                    }
                }
            } catch (timeout: TimeoutException) {
                workerFuture.cancel(true)
                mainHandler.post {
                    if (activity == null || isActivityAlive(activity)) {
                        onRollbackFallback(timeout)
                    }
                }
            } catch (t: Throwable) {
                workerFuture.cancel(true)
                mainHandler.post {
                    if (activity == null || isActivityAlive(activity)) {
                        onRollbackFallback(t)
                    }
                }
            }
        }
    }

    fun <T> executeBlockingWithTimeout(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        task: () -> T
    ): T? {
        val workerFuture: Future<T> = try {
            workerPool.submit<T> { task() }
        } catch (_: Throwable) {
            return null
        }
        return try {
            workerFuture.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            workerFuture.cancel(true)
            null
        }
    }
}

/**
 * Git-style two-slot state manager (pending vs verified Last-Known-Good / LKG) backed strictly
 * by native SharedPreferences + org.json.JSONObject. Zero third-party dependencies.
 */
object SafeStateManager {
    private const val PREFS_NAME = "master_usage_safe_lkg"

    private const val KEY_LKG_BOUNDS = "lkg_log_bounds"
    private const val KEY_PENDING_BOUNDS = "pending_log_bounds"

    private const val KEY_LKG_DAILY_USAGE = "lkg_daily_screen_time"
    private const val KEY_PENDING_DAILY_USAGE = "pending_daily_screen_time"

    private const val KEY_LKG_DAILY_DATA = "lkg_daily_data_usage"
    private const val KEY_PENDING_DAILY_DATA = "pending_daily_data_usage"

    private const val KEY_LKG_CUSTOM_USAGE_PREFIX = "lkg_custom_st_"
    private const val KEY_LKG_CUSTOM_DATA_PREFIX = "lkg_custom_data_"

    private const val KEY_LKG_UI_STATE = "lkg_ui_state"
    private const val KEY_PENDING_UI_STATE = "pending_ui_state"

    private const val KEY_AUTO_RESCAN_ENABLED = "auto_rescan_3d_enabled"
    private const val KEY_LANGUAGE_TAG = "safe_language_tag"
    private const val KEY_PENDING_LANGUAGE_TAG = "pending_language_tag"
    private const val KEY_RECOVERED_FLAG = "recovered_from_rollback"
    private const val KEY_LAST_RECOVERY_MSG = "last_recovery_msg"
    private const val KEY_CRASH_TIMESTAMPS = "crash_timestamps_json"

    private const val MAX_CACHED_APPS = 150
    private const val CRASH_WINDOW_MS = 60_000L
    private const val MAX_CRASH_RESTARTS_IN_WINDOW = 2
    private const val MIN_RESTART_INTERVAL_MS = 8_000L

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // ---- Auto-rescan preference ----

    fun isAutoRescanEnabled(context: Context): Boolean {
        return try {
            prefs(context).getBoolean(KEY_AUTO_RESCAN_ENABLED, true)
        } catch (_: Throwable) {
            true
        }
    }

    fun setAutoRescanEnabled(context: Context, enabled: Boolean) {
        try {
            prefs(context).edit().putBoolean(KEY_AUTO_RESCAN_ENABLED, enabled).apply()
        } catch (_: Throwable) {
            // Ignore preference write failures safely.
        }
    }

    // ---- Safe language tag (committed as part of LKG UI state) ----

    fun getSafeLanguageTag(context: Context): String {
        return try {
            prefs(context).getString(KEY_LANGUAGE_TAG, LocaleHelper.SYSTEM_TAG) ?: LocaleHelper.SYSTEM_TAG
        } catch (_: Throwable) {
            LocaleHelper.SYSTEM_TAG
        }
    }

    fun stagePendingLanguageTag(context: Context, tag: String) {
        try {
            prefs(context).edit().putString(KEY_PENDING_LANGUAGE_TAG, tag).commit()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun setSafeLanguageTag(context: Context, tag: String) {
        try {
            prefs(context).edit()
                .putString(KEY_LANGUAGE_TAG, tag)
                .remove(KEY_PENDING_LANGUAGE_TAG)
                .commit()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    // ---- Recovery / Crash-Loop Breaker flags ----

    fun markRecoveredFromRollback(context: Context, reason: String) {
        try {
            prefs(context).edit()
                .putBoolean(KEY_RECOVERED_FLAG, true)
                .putString(KEY_LAST_RECOVERY_MSG, reason)
                .commit()
        } catch (_: Throwable) {
            // Never throw from crash handler.
        }
    }

    fun consumeRecoveredBanner(context: Context): String? {
        return try {
            val sp = prefs(context)
            if (!sp.getBoolean(KEY_RECOVERED_FLAG, false)) return null
            val msg = sp.getString(KEY_LAST_RECOVERY_MSG, null)
            sp.edit().putBoolean(KEY_RECOVERED_FLAG, false).apply()
            msg ?: context.getString(R.string.rollback_banner_text)
        } catch (_: Throwable) {
            null
        }
    }

    fun canAutoRestartAfterCrash(context: Context): Boolean {
        return try {
            val sp = prefs(context)
            val now = System.currentTimeMillis()
            val arr = try {
                JSONArray(sp.getString(KEY_CRASH_TIMESTAMPS, "[]") ?: "[]")
            } catch (_: Throwable) {
                JSONArray()
            }

            val recent = ArrayList<Long>()
            for (i in 0 until arr.length()) {
                val ts = arr.optLong(i, 0L)
                if (ts > 0L && (now - ts) in 0L..CRASH_WINDOW_MS) {
                    recent.add(ts)
                }
            }

            val lastTs = recent.maxOrNull() ?: 0L
            if (lastTs > 0L && (now - lastTs) < MIN_RESTART_INTERVAL_MS) {
                return false
            }
            if (recent.size >= MAX_CRASH_RESTARTS_IN_WINDOW) {
                return false
            }

            recent.add(now)
            val updated = JSONArray()
            for (ts in recent) updated.put(ts)
            sp.edit().putString(KEY_CRASH_TIMESTAMPS, updated.toString()).commit()
            true
        } catch (_: Throwable) {
            false
        }
    }

    // ---- Two-Slot UI State (Theme, Active Section, Pins, Reset Times) ----

    fun stagePendingUiState(context: Context, theme: ThemeMode, activeSection: String) {
        try {
            val obj = JSONObject().apply {
                put("theme", theme.key)
                put("activeSection", activeSection)
                put("stagedAt", System.currentTimeMillis())
            }
            prefs(context).edit().putString(KEY_PENDING_UI_STATE, obj.toString()).commit()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun commitLkgUiState(context: Context, theme: ThemeMode, activeSection: String) {
        try {
            val pins = JSONArray()
            for (pkg in PrefsHelper.getPinnedPackages(context)) {
                pins.put(pkg)
            }
            val resets = PrefsHelper.exportAllResetTimesJson(context)
            val langTag = getSafeLanguageTag(context)
            val obj = JSONObject().apply {
                put("theme", theme.key)
                put("lang", langTag)
                put("activeSection", activeSection)
                put("pins", pins)
                put("resets", resets)
                put("committedAt", System.currentTimeMillis())
            }
            prefs(context).edit()
                .putString(KEY_LKG_UI_STATE, obj.toString())
                .remove(KEY_PENDING_UI_STATE)
                .remove(KEY_PENDING_LANGUAGE_TAG)
                .apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun rollbackUiStateToLkg(context: Context) {
        try {
            val raw = prefs(context).getString(KEY_LKG_UI_STATE, null)
            val sp = prefs(context)
            if (raw.isNullOrBlank()) {
                PrefsHelper.setThemeMode(context, ThemeMode.LIGHT)
                sp.edit()
                    .putString(KEY_LANGUAGE_TAG, LocaleHelper.SYSTEM_TAG)
                    .remove(KEY_PENDING_UI_STATE)
                    .remove(KEY_PENDING_LANGUAGE_TAG)
                    .commit()
                return
            }
            val obj = JSONObject(raw)
            val safeTheme = ThemeMode.fromKey(obj.optString("theme", ThemeMode.LIGHT.key))
            val safeLang = LocaleHelper.normalizeTag(obj.optString("lang", LocaleHelper.SYSTEM_TAG))
            PrefsHelper.setThemeMode(context, safeTheme)
            val pinsArr = obj.optJSONArray("pins")
            if (pinsArr != null) {
                val restoredPins = HashSet<String>()
                for (i in 0 until pinsArr.length()) {
                    val pkg = pinsArr.optString(i, "")
                    if (pkg.isNotEmpty()) restoredPins.add(pkg)
                }
                PrefsHelper.replacePinnedPackages(context, restoredPins)
            }
            val resetsObj = obj.optJSONObject("resets")
            if (resetsObj != null) {
                PrefsHelper.importResetTimesJson(context, resetsObj)
            }
            sp.edit()
                .putString(KEY_LANGUAGE_TAG, safeLang)
                .remove(KEY_PENDING_UI_STATE)
                .remove(KEY_PENDING_LANGUAGE_TAG)
                .commit()
        } catch (_: Throwable) {
            try {
                PrefsHelper.setThemeMode(context, ThemeMode.LIGHT)
                prefs(context).edit().putString(KEY_LANGUAGE_TAG, LocaleHelper.SYSTEM_TAG).commit()
            } catch (_: Throwable) {
                // Ignore secondary fallback errors.
            }
        }
    }

    fun restoreLastStableFromCrash(context: Context) {
        rollbackUiStateToLkg(context)
        try {
            prefs(context).edit()
                .remove(KEY_PENDING_BOUNDS)
                .remove(KEY_PENDING_DAILY_USAGE)
                .remove(KEY_PENDING_DAILY_DATA)
                .commit()
        } catch (_: Throwable) {
            // Ignore cleanup errors.
        }
        markRecoveredFromRollback(context, context.getString(R.string.rollback_crash_recovered))
    }

    // ---- LogBounds two-slot persistence ----

    fun stagePendingLogBounds(context: Context, bounds: LogBounds) {
        try {
            prefs(context).edit().putString(KEY_PENDING_BOUNDS, encodeLogBounds(bounds)).apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun commitLkgLogBounds(context: Context, bounds: LogBounds): Boolean {
        if (!isValidBounds(bounds)) return false
        return try {
            val encoded = encodeLogBounds(bounds)
            prefs(context).edit()
                .putString(KEY_LKG_BOUNDS, encoded)
                .remove(KEY_PENDING_BOUNDS)
                .commit()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getLkgLogBounds(context: Context): LogBounds {
        return try {
            val raw = prefs(context).getString(KEY_LKG_BOUNDS, null) ?: return LogBounds.empty()
            decodeLogBounds(raw)
        } catch (_: Throwable) {
            LogBounds.empty()
        }
    }

    private fun isValidBounds(bounds: LogBounds): Boolean {
        val now = System.currentTimeMillis()
        if (bounds.lastScannedMillis <= 0L || bounds.lastScannedMillis > now + 60_000L) return false
        if (bounds.earliestUsageMillis != null &&
            (bounds.earliestUsageMillis <= 0L || bounds.earliestUsageMillis > now + 60_000L)
        ) return false
        if (bounds.earliestDataMillis != null &&
            (bounds.earliestDataMillis <= 0L || bounds.earliestDataMillis > now + 60_000L)
        ) return false
        return true
    }

    private fun encodeLogBounds(b: LogBounds): String {
        return JSONObject().apply {
            if (b.earliestUsageMillis != null) put("earliestUsageMillis", b.earliestUsageMillis)
            if (b.earliestDataMillis != null) put("earliestDataMillis", b.earliestDataMillis)
            put("lastScannedMillis", b.lastScannedMillis)
        }.toString()
    }

    private fun decodeLogBounds(raw: String): LogBounds {
        val obj = JSONObject(raw)
        val usage = if (obj.has("earliestUsageMillis") && !obj.isNull("earliestUsageMillis")) {
            obj.optLong("earliestUsageMillis").takeIf { it > 0L }
        } else null
        val data = if (obj.has("earliestDataMillis") && !obj.isNull("earliestDataMillis")) {
            obj.optLong("earliestDataMillis").takeIf { it > 0L }
        } else null
        val last = obj.optLong("lastScannedMillis", 0L).coerceAtLeast(0L)
        return LogBounds(usage, data, last)
    }

    // ---- Section 1: Daily Screen Time LKG ----

    fun commitLkgDailyUsage(context: Context, result: AllAppsUsageResult) {
        try {
            val appsArr = JSONArray()
            val capped = result.appsRanked.take(MAX_CACHED_APPS)
            for (item in capped) {
                appsArr.put(
                    JSONObject().apply {
                        put("pkg", item.packageName)
                        put("name", item.appName)
                        put("dur", item.totalDurationMs)
                        put("sessions", item.sessionCount)
                        put("share", item.sharePercent.toDouble())
                    }
                )
            }
            val obj = JSONObject().apply {
                put("totalMs", result.totalDeviceDurationMs)
                put("totalApps", result.totalAppsUsed)
                put("totalSessions", result.totalSessionCount)
                put("older7d", result.isOlderThanSevenDays)
                put("apps", appsArr)
                put("savedAt", System.currentTimeMillis())
            }
            prefs(context).edit()
                .putString(KEY_LKG_DAILY_USAGE, obj.toString())
                .remove(KEY_PENDING_DAILY_USAGE)
                .apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun rollbackDailyUsage(context: Context): AllAppsUsageResult? {
        return try {
            val raw = prefs(context).getString(KEY_LKG_DAILY_USAGE, null) ?: return null
            val obj = JSONObject(raw)
            val appsArr = obj.optJSONArray("apps") ?: JSONArray()
            val list = ArrayList<AppDailyUsageSummary>(appsArr.length())
            for (i in 0 until appsArr.length()) {
                val a = appsArr.optJSONObject(i) ?: continue
                list.add(
                    AppDailyUsageSummary(
                        packageName = a.optString("pkg"),
                        appName = a.optString("name"),
                        totalDurationMs = a.optLong("dur", 0L).coerceAtLeast(0L),
                        sessionCount = a.optInt("sessions", 0).coerceAtLeast(0),
                        sharePercent = a.optDouble("share", 0.0).toFloat()
                    )
                )
            }
            AllAppsUsageResult(
                totalDeviceDurationMs = obj.optLong("totalMs", 0L).coerceAtLeast(0L),
                totalAppsUsed = obj.optInt("totalApps", list.size).coerceAtLeast(0),
                totalSessionCount = obj.optInt("totalSessions", 0).coerceAtLeast(0),
                isOlderThanSevenDays = obj.optBoolean("older7d", false),
                appsRanked = list
            )
        } catch (_: Throwable) {
            null
        }
    }

    // ---- Section 2: Daily Data Usage LKG ----

    fun commitLkgDailyData(context: Context, result: AllAppsDataUsageResult) {
        try {
            val appsArr = JSONArray()
            val capped = result.appsRanked.take(MAX_CACHED_APPS)
            for (item in capped) {
                appsArr.put(
                    JSONObject().apply {
                        put("uid", item.uid)
                        if (item.packageName != null) put("pkg", item.packageName)
                        put("name", item.displayName)
                        put("isSys", item.isSystemApp)
                        put("mRx", item.mobileRxBytes)
                        put("mTx", item.mobileTxBytes)
                        put("wRx", item.wifiRxBytes)
                        put("wTx", item.wifiTxBytes)
                    }
                )
            }
            val obj = JSONObject().apply {
                put("status", result.status.name)
                put("mRx", result.mobileRxBytes)
                put("mTx", result.mobileTxBytes)
                put("wRx", result.wifiRxBytes)
                put("wTx", result.wifiTxBytes)
                if (result.statusMessage != null) put("msg", result.statusMessage)
                put("apps", appsArr)
                put("savedAt", System.currentTimeMillis())
            }
            prefs(context).edit()
                .putString(KEY_LKG_DAILY_DATA, obj.toString())
                .remove(KEY_PENDING_DAILY_DATA)
                .apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun rollbackDailyData(context: Context): AllAppsDataUsageResult? {
        return try {
            val raw = prefs(context).getString(KEY_LKG_DAILY_DATA, null) ?: return null
            val obj = JSONObject(raw)
            val status = try {
                DataUsageStatus.valueOf(obj.optString("status", DataUsageStatus.OK.name))
            } catch (_: Throwable) {
                DataUsageStatus.OK
            }
            val appsArr = obj.optJSONArray("apps") ?: JSONArray()
            val list = ArrayList<AppDailyDataSummary>(appsArr.length())
            for (i in 0 until appsArr.length()) {
                val a = appsArr.optJSONObject(i) ?: continue
                val mRx = a.optLong("mRx", 0L).coerceAtLeast(0L)
                val mTx = a.optLong("mTx", 0L).coerceAtLeast(0L)
                val wRx = a.optLong("wRx", 0L).coerceAtLeast(0L)
                val wTx = a.optLong("wTx", 0L).coerceAtLeast(0L)
                val mTot = mRx + mTx
                val wTot = wRx + wTx
                val pkg = if (a.has("pkg") && !a.isNull("pkg")) a.optString("pkg").ifEmpty { null } else null
                list.add(
                    AppDailyDataSummary(
                        uid = a.optInt("uid", -1),
                        packageName = pkg,
                        displayName = a.optString("name"),
                        isSystemApp = a.optBoolean("isSys", false),
                        mobileRxBytes = mRx,
                        mobileTxBytes = mTx,
                        mobileTotalBytes = mTot,
                        wifiRxBytes = wRx,
                        wifiTxBytes = wTx,
                        wifiTotalBytes = wTot,
                        combinedTotalBytes = mTot + wTot
                    )
                )
            }
            val mRx = obj.optLong("mRx", 0L).coerceAtLeast(0L)
            val mTx = obj.optLong("mTx", 0L).coerceAtLeast(0L)
            val wRx = obj.optLong("wRx", 0L).coerceAtLeast(0L)
            val wTx = obj.optLong("wTx", 0L).coerceAtLeast(0L)
            val mTot = mRx + mTx
            val wTot = wRx + wTx
            AllAppsDataUsageResult(
                status = status,
                mobileRxBytes = mRx,
                mobileTxBytes = mTx,
                mobileTotalBytes = mTot,
                wifiRxBytes = wRx,
                wifiTxBytes = wTx,
                wifiTotalBytes = wTot,
                combinedTotalBytes = mTot + wTot,
                appsRanked = list,
                statusMessage = obj.optString("msg", "").ifEmpty { null }
            )
        } catch (_: Throwable) {
            null
        }
    }

    // ---- Section 3: Custom App Usage LKG ----

    fun commitLkgCustomUsage(context: Context, packageName: String, result: UsageResult) {
        try {
            val sessionsArr = JSONArray()
            for (s in result.sessionsNewestFirst.take(100)) {
                sessionsArr.put(
                    JSONObject().apply {
                        put("s", s.startTime)
                        put("e", s.endTime)
                        put("d", s.durationMs)
                    }
                )
            }
            val obj = JSONObject().apply {
                put("totalMs", result.totalDurationMs)
                put("older7d", result.isOlderThanSevenDays)
                put("sessions", sessionsArr)
            }
            prefs(context).edit()
                .putString(KEY_LKG_CUSTOM_USAGE_PREFIX + packageName, obj.toString())
                .apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun rollbackCustomUsage(context: Context, packageName: String): UsageResult? {
        return try {
            val raw = prefs(context).getString(KEY_LKG_CUSTOM_USAGE_PREFIX + packageName, null) ?: return null
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("sessions") ?: JSONArray()
            val list = ArrayList<UsageSession>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                list.add(UsageSession(s.optLong("s"), s.optLong("e"), s.optLong("d").coerceAtLeast(0L)))
            }
            UsageResult(
                totalDurationMs = obj.optLong("totalMs", 0L).coerceAtLeast(0L),
                sessionsNewestFirst = list,
                isOlderThanSevenDays = obj.optBoolean("older7d", false)
            )
        } catch (_: Throwable) {
            null
        }
    }

    // ---- Section 4: Custom Data Usage LKG ----

    fun commitLkgCustomData(context: Context, packageName: String, result: DataUsageResult) {
        try {
            val bucketsArr = JSONArray()
            for (b in result.bucketsNewestFirst.take(100)) {
                bucketsArr.put(
                    JSONObject().apply {
                        put("s", b.startTime)
                        put("e", b.endTime)
                        put("net", b.networkType.name)
                        put("rx", b.rxBytes)
                        put("tx", b.txBytes)
                    }
                )
            }
            val obj = JSONObject().apply {
                put("status", result.status.name)
                put("mRx", result.mobileRxBytes)
                put("mTx", result.mobileTxBytes)
                put("wRx", result.wifiRxBytes)
                put("wTx", result.wifiTxBytes)
                if (result.statusMessage != null) put("msg", result.statusMessage)
                put("buckets", bucketsArr)
            }
            prefs(context).edit()
                .putString(KEY_LKG_CUSTOM_DATA_PREFIX + packageName, obj.toString())
                .apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    fun rollbackCustomData(context: Context, packageName: String): DataUsageResult? {
        return try {
            val raw = prefs(context).getString(KEY_LKG_CUSTOM_DATA_PREFIX + packageName, null) ?: return null
            val obj = JSONObject(raw)
            val status = try {
                DataUsageStatus.valueOf(obj.optString("status", DataUsageStatus.OK.name))
            } catch (_: Throwable) {
                DataUsageStatus.OK
            }
            val arr = obj.optJSONArray("buckets") ?: JSONArray()
            val list = ArrayList<DataBucket>(arr.length())
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                val net = try {
                    DataNetworkType.valueOf(b.optString("net", DataNetworkType.WIFI.name))
                } catch (_: Throwable) {
                    DataNetworkType.WIFI
                }
                list.add(
                    DataBucket(
                        startTime = b.optLong("s"),
                        endTime = b.optLong("e"),
                        networkType = net,
                        rxBytes = b.optLong("rx", 0L).coerceAtLeast(0L),
                        txBytes = b.optLong("tx", 0L).coerceAtLeast(0L)
                    )
                )
            }
            val mRx = obj.optLong("mRx", 0L).coerceAtLeast(0L)
            val mTx = obj.optLong("mTx", 0L).coerceAtLeast(0L)
            val wRx = obj.optLong("wRx", 0L).coerceAtLeast(0L)
            val wTx = obj.optLong("wTx", 0L).coerceAtLeast(0L)
            val mTot = mRx + mTx
            val wTot = wRx + wTx
            DataUsageResult(
                status = status,
                mobileRxBytes = mRx,
                mobileTxBytes = mTx,
                mobileTotalBytes = mTot,
                wifiRxBytes = wRx,
                wifiTxBytes = wTx,
                wifiTotalBytes = wTot,
                combinedTotalBytes = mTot + wTot,
                bucketsNewestFirst = list,
                statusMessage = obj.optString("msg", "").ifEmpty { null }
            )
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Defensive guards for OEM ROM quirks: DatePickerDialog min/max clamping,
 * TimePickerDialog clamping, PackageManager calls, AppOps checks, and Intent launches.
 */
object SafeGuards {

    @Suppress("DEPRECATION")
    fun safeHasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    fun safeResolveAppLabel(pm: PackageManager, packageName: String): String {
        return try {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().trim().ifEmpty { packageName }
        } catch (_: Throwable) {
            packageName
        }
    }

    fun safeGetAppUid(pm: PackageManager, packageName: String): Int {
        return try {
            pm.getApplicationInfo(packageName, 0).uid
        } catch (_: Throwable) {
            -1
        }
    }

    fun safeStartActivity(activity: Activity, intent: Intent, errorMessageRes: Int = R.string.no_browser_error): Boolean {
        return try {
            if (!SafeExecutor.isActivityAlive(activity)) return false
            activity.startActivity(intent)
            true
        } catch (_: Throwable) {
            try {
                Toast.makeText(activity, activity.getString(errorMessageRes), Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                // Ignore toast failure on dying window.
            }
            false
        }
    }

    fun safeDatePicker(
        activity: Activity,
        initialMs: Long,
        minMs: Long?,
        maxMs: Long,
        onDatePicked: (year: Int, month: Int, dayOfMonth: Int) -> Unit
    ) {
        if (!SafeExecutor.isActivityAlive(activity)) return
        val safeMax = if (maxMs > 0L) maxMs else System.currentTimeMillis()
        val safeMin = minMs?.let { it.coerceIn(0L, safeMax) }
        val clampedInitial = when {
            safeMin != null && initialMs < safeMin -> safeMin
            initialMs > safeMax -> safeMax
            initialMs <= 0L -> safeMax
            else -> initialMs
        }

        val cal = Calendar.getInstance().apply { timeInMillis = clampedInitial }
        try {
            val dialog = DatePickerDialog(
                activity,
                { _, year, month, dayOfMonth ->
                    try {
                        onDatePicked(year, month, dayOfMonth)
                    } catch (_: Throwable) {
                        // Never crash on picker callback.
                    }
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            )
            try {
                dialog.datePicker.maxDate = safeMax
                if (safeMin != null && safeMin <= safeMax) {
                    dialog.datePicker.minDate = safeMin
                }
            } catch (_: Throwable) {
                // Some OEM ROMs throw IllegalArgumentException if clock changed mid-dialog.
            }
            dialog.show()
        } catch (_: Throwable) {
            // Fallback: keep current valid date safely without crashing.
            try {
                Toast.makeText(activity, activity.getString(R.string.picker_unavailable_note), Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    fun safeTimePicker(
        activity: Activity,
        initialHour: Int,
        initialMinute: Int,
        minMsBound: Long? = null,
        maxMsBound: Long? = null,
        selectedDayStartMs: Long? = null,
        onTimePicked: (hour: Int, minute: Int) -> Unit
    ) {
        if (!SafeExecutor.isActivityAlive(activity)) return
        try {
            TimePickerDialog(
                activity,
                { _, hourOfDay, minute ->
                    try {
                        var h = hourOfDay.coerceIn(0, 23)
                        var m = minute.coerceIn(0, 59)
                        if (selectedDayStartMs != null) {
                            val cal = Calendar.getInstance().apply {
                                timeInMillis = selectedDayStartMs
                                set(Calendar.HOUR_OF_DAY, h)
                                set(Calendar.MINUTE, m)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            var picked = cal.timeInMillis
                            if (minMsBound != null && picked < minMsBound) {
                                picked = minMsBound
                            }
                            if (maxMsBound != null && picked > maxMsBound) {
                                picked = maxMsBound
                            }
                            cal.timeInMillis = picked
                            h = cal.get(Calendar.HOUR_OF_DAY)
                            m = cal.get(Calendar.MINUTE)
                        }
                        onTimePicked(h, m)
                    } catch (_: Throwable) {
                        // Safe no-op.
                    }
                },
                initialHour.coerceIn(0, 23),
                initialMinute.coerceIn(0, 59),
                false
            ).show()
        } catch (_: Throwable) {
            try {
                Toast.makeText(activity, activity.getString(R.string.picker_unavailable_note), Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }
}
