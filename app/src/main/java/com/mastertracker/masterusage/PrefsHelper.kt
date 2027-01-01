package com.mastertracker.masterusage

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

object PrefsHelper {
    private const val PREFS_NAME = "master_usage_prefs"
    private const val KEY_PINNED_PACKAGES = "pinned_packages"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_TRACKING_MODE = "tracking_mode"
    private const val KEY_SHOW_SYSTEM_APPS = "show_system_apps"
    private const val PREFIX_RESET = "reset_"

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getThemeMode(context: Context): ThemeMode {
        val raw = prefs(context).getString(KEY_THEME_MODE, ThemeMode.LIGHT.key)
        return ThemeMode.fromKey(raw)
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.key).apply()
    }

    fun getTrackingMode(context: Context): TrackingMode {
        val raw = prefs(context).getString(KEY_TRACKING_MODE, TrackingMode.SCREEN_TIME.key)
        return TrackingMode.fromKey(raw)
    }

    fun setTrackingMode(context: Context, mode: TrackingMode) {
        prefs(context).edit().putString(KEY_TRACKING_MODE, mode.key).apply()
    }

    fun getShowSystemApps(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_SHOW_SYSTEM_APPS, false)
    }

    fun setShowSystemApps(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_SYSTEM_APPS, show).apply()
    }

    fun getPinnedPackages(context: Context): Set<String> {
        val stored = prefs(context).getStringSet(KEY_PINNED_PACKAGES, null)
        return if (stored != null) HashSet(stored) else emptySet()
    }

    fun togglePinned(context: Context, packageName: String): Boolean {
        val current = HashSet(getPinnedPackages(context))
        val nowPinned = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        prefs(context).edit().putStringSet(KEY_PINNED_PACKAGES, current).apply()
        return nowPinned
    }

    fun getResetTime(context: Context, packageName: String): ResetTime? {
        val raw = prefs(context).getString(PREFIX_RESET + packageName, null) ?: return null
        val parts = raw.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return ResetTime(hour, minute)
    }

    fun setResetTime(context: Context, packageName: String, hour: Int, minute: Int) {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        prefs(context).edit()
            .putString(PREFIX_RESET + packageName, "$safeHour:$safeMinute")
            .apply()
    }

    fun replacePinnedPackages(context: Context, pins: Set<String>) {
        prefs(context).edit().putStringSet(KEY_PINNED_PACKAGES, HashSet(pins)).apply()
    }

    fun exportAllResetTimesJson(context: Context): JSONObject {
        val json = JSONObject()
        try {
            for ((k, v) in prefs(context).all) {
                if (k.startsWith(PREFIX_RESET) && v is String) {
                    json.put(k.removePrefix(PREFIX_RESET), v)
                }
            }
        } catch (_: Throwable) {
            // Return partial or empty map safely.
        }
        return json
    }

    fun importResetTimesJson(context: Context, json: JSONObject) {
        try {
            val editor = prefs(context).edit()
            val keys = json.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val raw = json.optString(pkg, "")
                if (raw.contains(":")) {
                    editor.putString(PREFIX_RESET + pkg, raw)
                }
            }
            editor.apply()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }
}
