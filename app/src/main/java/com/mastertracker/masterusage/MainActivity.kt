package com.mastertracker.masterusage

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : BaseActivity() {

    private lateinit var palette: ThemePalette
    private lateinit var rootContainer: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var titleText: TextView
    private lateinit var btnLang: ImageButton
    private lateinit var btnTheme: Button
    private lateinit var btnAbout: Button
    private lateinit var recoveryBanner: TextView

    private lateinit var permissionContainer: LinearLayout
    private lateinit var permissionTitle: TextView
    private lateinit var permissionDesc: TextView
    private lateinit var btnGrantAccess: Button

    private lateinit var homeMenuContainer: LinearLayout
    private lateinit var cardDailyScreenTime: LinearLayout
    private lateinit var cardDailyDataUsage: LinearLayout
    private lateinit var cardCustomScreenTime: LinearLayout
    private lateinit var cardCustomDataUsage: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.mainRoot)
        topBar = findViewById(R.id.mainTopBar)
        titleText = findViewById(R.id.mainTitle)
        btnLang = findViewById(R.id.btnMainLang)
        btnTheme = findViewById(R.id.btnMainTheme)
        btnAbout = findViewById(R.id.btnMainAbout)
        recoveryBanner = findViewById(R.id.mainRecoveryBanner)

        permissionContainer = findViewById(R.id.permissionContainer)
        permissionTitle = findViewById(R.id.permissionTitle)
        permissionDesc = findViewById(R.id.permissionDesc)
        btnGrantAccess = findViewById(R.id.btnGrantUsageAccess)

        homeMenuContainer = findViewById(R.id.homeMenuContainer)
        cardDailyScreenTime = findViewById(R.id.cardDailyScreenTime)
        cardDailyDataUsage = findViewById(R.id.cardDailyDataUsage)
        cardCustomScreenTime = findViewById(R.id.cardCustomScreenTime)
        cardCustomDataUsage = findViewById(R.id.cardCustomDataUsage)

        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(rootContainer)

        btnLang.setOnClickListener { LocaleHelper.showLanguageDialog(this) }
        btnTheme.setOnClickListener { ThemeManager.showThemeSelectorDialog(this) }
        btnAbout.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, AboutActivity::class.java))
        }

        btnGrantAccess.setOnClickListener {
            val opened = SafeGuards.safeStartActivity(this, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            if (!opened) {
                SafeGuards.safeStartActivity(this, Intent(Settings.ACTION_SETTINGS))
            }
        }

        cardDailyScreenTime.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, DailyScreenTimeActivity::class.java))
        }

        cardDailyDataUsage.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, DailyDataUsageActivity::class.java))
        }

        cardCustomScreenTime.setOnClickListener {
            val intent = Intent(this, AppListActivity::class.java).apply {
                putExtra(AppListActivity.EXTRA_MODE, TrackingMode.SCREEN_TIME.key)
            }
            SafeGuards.safeStartActivity(this, intent)
        }

        cardCustomDataUsage.setOnClickListener {
            val intent = Intent(this, AppListActivity::class.java).apply {
                putExtra(AppListActivity.EXTRA_MODE, TrackingMode.DATA_USAGE.key)
            }
            SafeGuards.safeStartActivity(this, intent)
        }

        // Commit healthy UI state checkpoint as LKG once Home renders cleanly.
        SafeStateManager.commitLkgUiState(this, palette.mode, "MainActivity")
    }

    override fun onResume() {
        super.onResume()
        val recoveryMsg = SafeStateManager.consumeRecoveredBanner(this)
        if (recoveryMsg != null) {
            recoveryBanner.text = recoveryMsg
            recoveryBanner.visibility = View.VISIBLE
        } else {
            recoveryBanner.visibility = View.GONE
        }

        if (SafeGuards.safeHasUsageStatsPermission(this)) {
            permissionContainer.visibility = View.GONE
            homeMenuContainer.visibility = View.VISIBLE

            // Ensure periodic 3-day JobScheduler refresh is scheduled when enabled.
            LogRescanJobService.scheduleIfEnabled(this)

            // First launch OR OEM background-restriction fallback (3+ days since last scan).
            if (LogBoundsManager.shouldAutoRescanOnOpen(this)) {
                LogBoundsManager.rescanSafely(this, this)
            }
        } else {
            homeMenuContainer.visibility = View.GONE
            permissionContainer.visibility = View.VISIBLE
        }
    }

    private fun applyThemeColors() {
        rootContainer.setBackgroundColor(palette.bg)
        topBar.setBackgroundColor(palette.surface)

        titleText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(titleText, palette, emphasize = true)

        ThemeManager.styleIconButton(btnLang, palette)
        btnTheme.text = ThemeManager.getLocalizedThemeShortLabel(this, palette.mode)
        ThemeManager.styleSecondaryButton(btnTheme, palette)
        ThemeManager.styleSecondaryButton(btnAbout, palette)

        recoveryBanner.setTextColor(palette.noteText)
        recoveryBanner.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 6f)
        ThemeManager.styleTextWeight(recoveryBanner, palette, emphasize = true)

        permissionContainer.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 8f)
        permissionTitle.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(permissionTitle, palette, emphasize = true)
        permissionDesc.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(permissionDesc, palette)
        ThemeManager.stylePrimaryButton(btnGrantAccess, palette)

        val subtitle = findViewById<TextView>(R.id.homeSubtitleText)
        subtitle.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(subtitle, palette)

        styleCard(cardDailyScreenTime, R.id.titleDailyScreenTime, R.id.descDailyScreenTime, R.id.tagDailyScreenTime)
        styleCard(cardDailyDataUsage, R.id.titleDailyDataUsage, R.id.descDailyDataUsage, R.id.tagDailyDataUsage)
        styleCard(cardCustomScreenTime, R.id.titleCustomScreenTime, R.id.descCustomScreenTime, R.id.tagCustomScreenTime)
        styleCard(cardCustomDataUsage, R.id.titleCustomDataUsage, R.id.descCustomDataUsage, R.id.tagCustomDataUsage)
    }

    private fun styleCard(card: LinearLayout, titleId: Int, descId: Int, tagId: Int) {
        card.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 8f)
        val t = findViewById<TextView>(titleId)
        val d = findViewById<TextView>(descId)
        val tag = findViewById<TextView>(tagId)

        t.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(t, palette, emphasize = true)
        d.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(d, palette)
        tag.setTextColor(palette.badgeText)
        ThemeManager.styleTextWeight(tag, palette, emphasize = true)
    }
}
