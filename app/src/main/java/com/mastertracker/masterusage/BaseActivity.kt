package com.mastertracker.masterusage

import android.app.Activity
import android.content.Context

/**
 * Shared base Activity applying the user's selected offline locale (or System Default)
 * strictly via native Configuration.setLocale + createConfigurationContext (API 21–35).
 * Rolls back safely to System Default if any unexpected locale error occurs.
 */
open class BaseActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        val localized = try {
            LocaleHelper.wrapContext(newBase)
        } catch (_: Throwable) {
            try {
                SafeStateManager.setSafeLanguageTag(newBase, LocaleHelper.SYSTEM_TAG)
            } catch (_: Throwable) {
                // Keep base context safely.
            }
            newBase
        }
        super.attachBaseContext(localized)
    }
}
