package com.mastertracker.masterusage

import android.app.Application
import android.content.Intent
import android.os.Process

/**
 * Global Crash-Loop Breaker registered in AndroidManifest.xml.
 * If an unexpected fatal exception ever occurs on any screen, volatile pending state is reverted
 * to the last verified LKG checkpoint and MainActivity is relaunched once safely.
 */
class ExactUsageApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            var handledRestart = false
            try {
                SafeStateManager.restoreLastStableFromCrash(applicationContext)
                if (SafeStateManager.canAutoRestartAfterCrash(applicationContext)) {
                    val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    }
                    applicationContext.startActivity(launchIntent)
                    handledRestart = true
                }
            } catch (_: Throwable) {
                handledRestart = false
            }

            if (handledRestart) {
                Process.killProcess(Process.myPid())
            } else {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
