package com.mastertracker.masterusage

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.provider.Settings
import android.widget.Toast
import java.util.Locale

data class LanguageOption(
    val tag: String,
    val displayLabel: String
)

/**
 * Universal offline multi-language manager & native device translator bridge.
 * - Zero third-party libraries (no AndroidX AppCompatDelegate).
 * - Zero INTERNET permission.
 * - Handles Java legacy Indonesian ("in") vs BCP-47 ("id") seamlessly on API 21–35.
 * - Syncs with Android 13+ (API 33+) System Settings -> App Languages via LocaleManager.
 * - Bridges unlisted languages via Settings.ACTION_APP_LOCALE_SETTINGS and Intent.ACTION_TRANSLATE.
 */
object LocaleHelper {
    const val SYSTEM_TAG = "system"
    private const val ACTION_TRANSLATE_NATIVE = "android.intent.action.TRANSLATE"

    val supportedLanguages: List<LanguageOption> = listOf(
        LanguageOption("en", "English"),
        LanguageOption("hi", "हिन्दी (Hindi)"),
        LanguageOption("es", "Español (Spanish)"),
        LanguageOption("ar", "العربية (Arabic · RTL)"),
        LanguageOption("pt", "Português (Portuguese)"),
        LanguageOption("id", "Bahasa Indonesia"),
        LanguageOption("fr", "Français (French)"),
        LanguageOption("ru", "Русский (Russian)"),
        LanguageOption("de", "Deutsch (German)"),
        LanguageOption("bn", "বাংলা (Bengali)"),
        LanguageOption("ja", "日本語 (Japanese)"),
        LanguageOption("zh-CN", "简体中文 (Chinese)")
    )

    private val allowedTags: Set<String> = supportedLanguages.map { it.tag }.toSet()

    /**
     * Normalizes legacy Java/Android language codes (e.g., "in" -> "id", "zh_CN" -> "zh-CN")
     * and validates against supported bundled tags. Unknown tags fall back safely to "system".
     */
    fun normalizeTag(rawTag: String?): String {
        val cleaned = rawTag?.trim()?.replace('_', '-').orEmpty()
        if (cleaned.isEmpty() || cleaned.equals(SYSTEM_TAG, ignoreCase = true)) {
            return SYSTEM_TAG
        }
        val lower = cleaned.lowercase(Locale.US)
        val mapped = when {
            lower == "in" || lower.startsWith("in-") || lower == "id" || lower.startsWith("id-") -> "id"
            lower == "zh-cn" || lower == "zh-hans" || lower == "zh-hans-cn" -> "zh-CN"
            allowedTags.contains(lower) -> lower
            else -> {
                val base = lower.substringBefore('-')
                if (base == "in") "id"
                else if (allowedTags.contains(base)) base
                else SYSTEM_TAG
            }
        }
        return mapped
    }

    fun getSavedLanguageTag(context: Context): String {
        return try {
            normalizeTag(SafeStateManager.getSafeLanguageTag(context))
        } catch (_: Throwable) {
            SYSTEM_TAG
        }
    }

    @Suppress("DEPRECATION")
    fun localeForTag(tag: String): Locale {
        val normalized = normalizeTag(tag)
        if (normalized == SYSTEM_TAG) {
            return getSystemDefaultLocale()
        }
        return when (normalized) {
            "id" -> Locale("in", "ID")
            "zh-CN" -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.forLanguageTag(normalized)
        }
    }

    @Suppress("DEPRECATION")
    private fun getSystemDefaultLocale(): Locale {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                LocaleList.getDefault().get(0) ?: Locale.getDefault()
            } else {
                Locale.getDefault()
            }
        } catch (_: Throwable) {
            Locale.ENGLISH
        }
    }

    fun wrapContext(base: Context): Context {
        val tag = getSavedLanguageTag(base)
        if (tag == SYSTEM_TAG) {
            return base
        }
        val locale = localeForTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            config.setLayoutDirection(locale)
        }
        return base.createConfigurationContext(config)
    }

    fun applyLanguageSelection(activity: Activity, rawTag: String) {
        val normalized = normalizeTag(rawTag)
        val current = getSavedLanguageTag(activity)
        SafeStateManager.stagePendingLanguageTag(activity, normalized)
        SafeStateManager.setSafeLanguageTag(activity, normalized)
        SafeStateManager.commitLkgUiState(activity, PrefsHelper.getThemeMode(activity), activity.javaClass.simpleName)

        // Android 13+ native System Settings -> App Languages sync.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val lm = activity.getSystemService(LocaleManager::class.java)
                if (lm != null) {
                    lm.applicationLocales = if (normalized == SYSTEM_TAG) {
                        LocaleList.getEmptyLocaleList()
                    } else {
                        val bcpTag = if (normalized == "id") "id" else normalized
                        LocaleList.forLanguageTags(bcpTag)
                    }
                }
            } catch (_: Throwable) {
                // Non-fatal on restricted OEM ROMs; BaseActivity.attachBaseContext still applies the locale.
            }
        }

        if (normalized != current && SafeExecutor.isActivityAlive(activity)) {
            activity.recreate()
        }
    }

    fun showLanguageDialog(activity: Activity) {
        if (!SafeExecutor.isActivityAlive(activity)) return
        val currentTag = getSavedLanguageTag(activity)

        val tags = ArrayList<String>(supportedLanguages.size + 1)
        val labels = ArrayList<String>(supportedLanguages.size + 1)

        tags.add(SYSTEM_TAG)
        labels.add(activity.getString(R.string.lang_system_default))
        for (lang in supportedLanguages) {
            tags.add(lang.tag)
            labels.add(lang.displayLabel)
        }

        val checkedIndex = tags.indexOf(currentTag).coerceAtLeast(0)

        try {
            AlertDialog.Builder(activity)
                .setTitle(R.string.lang_dialog_title)
                .setSingleChoiceItems(labels.toTypedArray(), checkedIndex) { dialog, which ->
                    val chosen = tags.getOrElse(which) { SYSTEM_TAG }
                    dialog.dismiss()
                    applyLanguageSelection(activity, chosen)
                }
                .setNeutralButton(R.string.lang_translate_guide_action) { dialog, _ ->
                    dialog.dismiss()
                    launchDeviceTranslatorBridge(activity)
                }
                .setPositiveButton(R.string.lang_other_system_settings) { dialog, _ ->
                    dialog.dismiss()
                    openSystemAppLanguageSettings(activity)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } catch (_: Throwable) {
            // Guard against OEM dialog window token exceptions.
        }
    }

    fun openSystemAppLanguageSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                data = Uri.fromParts("package", activity.packageName, null)
            }
            val opened = SafeGuards.safeStartActivity(
                activity,
                intent,
                R.string.lang_settings_unavailable_toast
            )
            if (!opened) {
                launchDeviceTranslatorBridge(activity)
            }
        } else {
            Toast.makeText(
                activity,
                activity.getString(R.string.lang_settings_unavailable_toast),
                Toast.LENGTH_SHORT
            ).show()
            launchDeviceTranslatorBridge(activity)
        }
    }

    /**
     * Bridges unlisted languages offline using Android's native Intent.ACTION_TRANSLATE.
     * Falls back gracefully to Intent.ACTION_SEND (text/plain) or an informational Toast
     * when no compatible device translator app is installed.
     */
    fun launchDeviceTranslatorBridge(activity: Activity) {
        val guideText = activity.getString(R.string.lang_guide_text)
        try {
            val translateIntent = Intent(ACTION_TRANSLATE_NATIVE).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, guideText)
            }
            if (translateIntent.resolveActivity(activity.packageManager) != null) {
                activity.startActivity(translateIntent)
                return
            }
        } catch (_: Throwable) {
            // Continue cleanly to ACTION_SEND fallback.
        }

        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, activity.getString(R.string.app_name))
                putExtra(Intent.EXTRA_TEXT, guideText)
            }
            if (shareIntent.resolveActivity(activity.packageManager) != null) {
                activity.startActivity(
                    Intent.createChooser(shareIntent, activity.getString(R.string.lang_share_translator_chooser))
                )
                return
            }
        } catch (_: Throwable) {
            // Continue cleanly to Toast fallback.
        }

        try {
            Toast.makeText(
                activity,
                activity.getString(R.string.lang_no_translator_toast),
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }
}
