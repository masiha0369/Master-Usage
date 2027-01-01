package com.mastertracker.masterusage

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView

data class ThemePalette(
    val mode: ThemeMode,
    val bg: Int,
    val surface: Int,
    val surfaceAlt: Int,
    val textPrimary: Int,
    val textMuted: Int,
    val border: Int,
    val accent: Int,
    val accentFg: Int,
    val badgeBg: Int,
    val badgeText: Int,
    val noteBg: Int,
    val noteText: Int,
    val borderWidthDp: Float,
    val isLightBars: Boolean,
    val forceBoldText: Boolean
)

object ThemeManager {

    fun getPalette(mode: ThemeMode): ThemePalette {
        return when (mode) {
            ThemeMode.LIGHT -> ThemePalette(
                mode = mode,
                bg = Color.parseColor("#F6F7F8"),
                surface = Color.parseColor("#FFFFFF"),
                surfaceAlt = Color.parseColor("#F0F2F5"),
                textPrimary = Color.parseColor("#111827"),
                textMuted = Color.parseColor("#4B5563"),
                border = Color.parseColor("#D6DAE0"),
                accent = Color.parseColor("#1E40AF"),
                accentFg = Color.parseColor("#FFFFFF"),
                badgeBg = Color.parseColor("#EFF6FF"),
                badgeText = Color.parseColor("#1E40AF"),
                noteBg = Color.parseColor("#FFFBEB"),
                noteText = Color.parseColor("#92400E"),
                borderWidthDp = 1f,
                isLightBars = true,
                forceBoldText = false
            )

            ThemeMode.DARK -> ThemePalette(
                mode = mode,
                bg = Color.parseColor("#0B0D10"),
                surface = Color.parseColor("#14181E"),
                surfaceAlt = Color.parseColor("#1B2029"),
                textPrimary = Color.parseColor("#F3F4F6"),
                textMuted = Color.parseColor("#A3B1C6"),
                border = Color.parseColor("#2A323E"),
                accent = Color.parseColor("#60A5FA"),
                accentFg = Color.parseColor("#09111F"),
                badgeBg = Color.parseColor("#172554"),
                badgeText = Color.parseColor("#BFDBFE"),
                noteBg = Color.parseColor("#261D0B"),
                noteText = Color.parseColor("#FCD34D"),
                borderWidthDp = 1f,
                isLightBars = false,
                forceBoldText = false
            )

            ThemeMode.SUNLIGHT -> ThemePalette(
                mode = mode,
                bg = Color.parseColor("#FFFFFF"),
                surface = Color.parseColor("#FFFFFF"),
                surfaceAlt = Color.parseColor("#EFEFEF"),
                textPrimary = Color.parseColor("#000000"),
                textMuted = Color.parseColor("#000000"),
                border = Color.parseColor("#000000"),
                accent = Color.parseColor("#000000"),
                accentFg = Color.parseColor("#FFFFFF"),
                badgeBg = Color.parseColor("#E5E5E5"),
                badgeText = Color.parseColor("#000000"),
                noteBg = Color.parseColor("#FFF2CC"),
                noteText = Color.parseColor("#000000"),
                borderWidthDp = 2f,
                isLightBars = true,
                forceBoldText = true
            )

            ThemeMode.OLIVE -> ThemePalette(
                mode = mode,
                bg = Color.parseColor("#EEF1E6"),
                surface = Color.parseColor("#F8FAF2"),
                surfaceAlt = Color.parseColor("#E4E9D6"),
                textPrimary = Color.parseColor("#222918"),
                textMuted = Color.parseColor("#475334"),
                border = Color.parseColor("#B2BE97"),
                accent = Color.parseColor("#3F5528"),
                accentFg = Color.parseColor("#F8FAF2"),
                badgeBg = Color.parseColor("#DCE5C9"),
                badgeText = Color.parseColor("#2B3C19"),
                noteBg = Color.parseColor("#F4EAD2"),
                noteText = Color.parseColor("#6B460C"),
                borderWidthDp = 1f,
                isLightBars = true,
                forceBoldText = false
            )
        }
    }

    fun applyBaseTheme(activity: Activity): ThemePalette {
        val mode = PrefsHelper.getThemeMode(activity)
        val styleRes = when (mode) {
            ThemeMode.LIGHT -> R.style.Theme_MasterUsage_Light
            ThemeMode.DARK -> R.style.Theme_MasterUsage_Dark
            ThemeMode.SUNLIGHT -> R.style.Theme_MasterUsage_Sunlight
            ThemeMode.OLIVE -> R.style.Theme_MasterUsage_Olive
        }
        activity.setTheme(styleRes)
        return getPalette(mode)
    }

    @Suppress("DEPRECATION")
    fun applySystemBars(activity: Activity, palette: ThemePalette) {
        val window = activity.window
        window.statusBarColor = palette.surface
        window.navigationBarColor = palette.bg

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            val flags = if (palette.isLightBars) {
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            } else {
                0
            }
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance(flags, mask)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            var vis = window.decorView.systemUiVisibility
            vis = if (palette.isLightBars) {
                vis or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            } else {
                vis and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vis = if (palette.isLightBars) {
                    vis or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                } else {
                    vis and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                }
            }
            window.decorView.systemUiVisibility = vis
        }
    }

    @Suppress("DEPRECATION")
    fun applyEdgeToEdgeInsets(root: View) {
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom

        root.setOnApplyWindowInsetsListener { view, insets ->
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                left = bars.left
                top = bars.top
                right = bars.right
                bottom = bars.bottom
            } else {
                left = insets.systemWindowInsetLeft
                top = insets.systemWindowInsetTop
                right = insets.systemWindowInsetRight
                bottom = insets.systemWindowInsetBottom
            }
            view.setPadding(
                baseLeft + left,
                baseTop + top,
                baseRight + right,
                baseBottom + bottom
            )
            insets
        }
        if (root.isAttachedToWindow) {
            root.requestApplyInsets()
        }
    }

    fun dpToPx(context: Context, dp: Float): Int {
        return (dp * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    fun flatBox(
        context: Context,
        fillColor: Int,
        strokeColor: Int,
        strokeWidthDp: Float,
        radiusDp: Float = 6f
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            if (strokeWidthDp > 0f) {
                setStroke(dpToPx(context, strokeWidthDp).coerceAtLeast(1), strokeColor)
            }
            cornerRadius = dpToPx(context, radiusDp).toFloat()
        }
    }

    fun stylePrimaryButton(button: Button, palette: ThemePalette) {
        button.background = flatBox(button.context, palette.accent, palette.accent, palette.borderWidthDp, 6f)
        button.setTextColor(palette.accentFg)
        button.setTypeface(null, Typeface.BOLD)
    }

    fun styleSecondaryButton(button: Button, palette: ThemePalette) {
        button.background = flatBox(button.context, palette.surface, palette.border, palette.borderWidthDp, 6f)
        button.setTextColor(palette.textPrimary)
        button.setTypeface(null, if (palette.forceBoldText) Typeface.BOLD else Typeface.NORMAL)
    }

    @Suppress("DEPRECATION")
    fun styleIconButton(button: ImageButton, palette: ThemePalette) {
        button.background = flatBox(button.context, palette.surface, palette.border, palette.borderWidthDp, 6f)
        button.setColorFilter(palette.textPrimary, PorterDuff.Mode.SRC_IN)
    }

    fun styleTextWeight(view: TextView, palette: ThemePalette, emphasize: Boolean = false) {
        view.setTypeface(null, if (emphasize || palette.forceBoldText) Typeface.BOLD else Typeface.NORMAL)
    }

    fun getLocalizedThemeShortLabel(context: Context, mode: ThemeMode): String {
        return when (mode) {
            ThemeMode.LIGHT -> context.getString(R.string.theme_light_label)
            ThemeMode.DARK -> context.getString(R.string.theme_dark_label)
            ThemeMode.SUNLIGHT -> context.getString(R.string.theme_sunlight_label)
            ThemeMode.OLIVE -> context.getString(R.string.theme_olive_label)
        }
    }

    fun showThemeSelectorDialog(activity: Activity) {
        val modes = ThemeMode.values()
        val current = PrefsHelper.getThemeMode(activity)
        val labels = modes.map { mode ->
            when (mode) {
                ThemeMode.LIGHT -> activity.getString(R.string.theme_light_desc)
                ThemeMode.DARK -> activity.getString(R.string.theme_dark_desc)
                ThemeMode.SUNLIGHT -> activity.getString(R.string.theme_sunlight_desc)
                ThemeMode.OLIVE -> activity.getString(R.string.theme_olive_desc)
            }
        }.toTypedArray()

        val checkedIndex = modes.indexOf(current).coerceAtLeast(0)
        try {
            AlertDialog.Builder(activity)
                .setTitle(R.string.choose_theme)
                .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                    val chosen = modes[which]
                    if (chosen != current) {
                        SafeStateManager.stagePendingUiState(activity, chosen, activity.javaClass.simpleName)
                        PrefsHelper.setThemeMode(activity, chosen)
                        dialog.dismiss()
                        if (SafeExecutor.isActivityAlive(activity)) {
                            activity.recreate()
                        }
                    } else {
                        dialog.dismiss()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } catch (_: Throwable) {
            // Guard against OEM dialog window token exceptions.
        }
    }
}
