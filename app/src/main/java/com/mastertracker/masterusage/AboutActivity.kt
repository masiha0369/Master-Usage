package com.mastertracker.masterusage

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class AboutActivity : BaseActivity() {

    private lateinit var palette: ThemePalette
    private lateinit var root: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var titleText: TextView
    private lateinit var btnLang: ImageButton
    private lateinit var btnTheme: Button

    private lateinit var identityCard: LinearLayout
    private lateinit var appNameText: TextView
    private lateinit var versionText: TextView
    private lateinit var descText: TextView
    private lateinit var badgeNoInternet: TextView
    private lateinit var badgeZeroBg: TextView
    private lateinit var badgeNoAds: TextView

    private lateinit var reliabilityCard: LinearLayout
    private lateinit var reliabilityHeader: TextView
    private lateinit var checkAutoRescan: CheckBox
    private lateinit var boundsStatusText: TextView
    private lateinit var btnRescanNow: Button

    private lateinit var creatorCard: LinearLayout
    private lateinit var creatorHeader: TextView
    private lateinit var creatorNameText: TextView
    private lateinit var creatorNoteText: TextView

    private lateinit var linksCard: LinearLayout
    private lateinit var linksHeader: TextView
    private lateinit var btnRepo: Button
    private lateinit var btnProfile: Button
    private lateinit var btnWebsite: Button
    private lateinit var btnShare: Button

    private lateinit var supportCard: LinearLayout
    private lateinit var supportHeader: TextView
    private lateinit var supportNoteText: TextView
    private lateinit var btnDonate: Button
    private lateinit var btnCopyUpi: Button

    private var versionTapCount = 0
    private var lastTapElapsedMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        bindViews()
        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(root)

        appNameText.text = CreatorProof.APP_DISPLAY_NAME
        versionText.text = getString(
            R.string.about_version_format,
            CreatorProof.VERSION_NAME,
            CreatorProof.VERSION_CODE
        )
        creatorNameText.text = CreatorProof.CREATOR_NAME

        checkAutoRescan.isChecked = SafeStateManager.isAutoRescanEnabled(this)
        refreshBoundsSummary(LogBoundsManager.getCachedBounds(this))

        checkAutoRescan.setOnCheckedChangeListener { _, isChecked ->
            SafeStateManager.setAutoRescanEnabled(this, isChecked)
            if (isChecked) {
                LogRescanJobService.scheduleIfEnabled(this)
                Toast.makeText(this, getString(R.string.auto_rescan_on_toast), Toast.LENGTH_SHORT).show()
            } else {
                LogRescanJobService.cancel(this)
                Toast.makeText(this, getString(R.string.auto_rescan_off_toast), Toast.LENGTH_SHORT).show()
            }
        }

        btnRescanNow.setOnClickListener {
            btnRescanNow.isEnabled = false
            btnRescanNow.text = getString(R.string.calculating_placeholder)
            LogBoundsManager.rescanSafely(this, this) { bounds, rolledBack ->
                btnRescanNow.isEnabled = true
                btnRescanNow.text = getString(R.string.btn_rescan_now)
                refreshBoundsSummary(bounds)
                val toastText = if (rolledBack) {
                    getString(R.string.rollback_banner_text)
                } else {
                    getString(R.string.rescan_complete_toast)
                }
                Toast.makeText(this, toastText, Toast.LENGTH_SHORT).show()
            }
        }

        val hasDonate = CreatorProof.isConfiguredUrl(CreatorProof.DONATE_URL)
        val hasUpi = CreatorProof.isConfiguredValue(CreatorProof.UPI_ID)
        btnDonate.visibility = if (hasDonate) View.VISIBLE else View.GONE
        btnCopyUpi.visibility = if (hasUpi) View.VISIBLE else View.GONE
        supportCard.visibility = if (hasDonate || hasUpi) View.VISIBLE else View.GONE

        btnBack.setOnClickListener { finish() }
        btnLang.setOnClickListener { LocaleHelper.showLanguageDialog(this) }
        btnTheme.setOnClickListener { ThemeManager.showThemeSelectorDialog(this) }

        btnRepo.setOnClickListener { openExternalUrl(CreatorProof.GITHUB_REPO_URL) }
        btnProfile.setOnClickListener { openExternalUrl(CreatorProof.GITHUB_PROFILE_URL) }
        btnWebsite.setOnClickListener { openExternalUrl(CreatorProof.WEBSITE_URL) }
        btnShare.setOnClickListener { shareRepoLink() }

        btnDonate.setOnClickListener {
            if (hasDonate) openExternalUrl(CreatorProof.DONATE_URL)
        }
        btnCopyUpi.setOnClickListener {
            if (hasUpi) {
                CreatorProof.copyToClipboard(
                    this,
                    "UPI ID",
                    CreatorProof.UPI_ID,
                    getString(R.string.upi_copied_toast)
                )
            }
        }

        // Hidden 7-tap Easter egg (within 3 seconds) revealing Original Build Verification.
        versionText.setOnClickListener { handleVersionTap() }
    }

    private fun bindViews() {
        root = findViewById(R.id.aboutRoot)
        topBar = findViewById(R.id.aboutTopBar)
        btnBack = findViewById(R.id.btnAboutBack)
        titleText = findViewById(R.id.aboutTitle)
        btnLang = findViewById(R.id.btnAboutLang)
        btnTheme = findViewById(R.id.btnAboutTheme)

        identityCard = findViewById(R.id.aboutIdentityCard)
        appNameText = findViewById(R.id.aboutAppName)
        versionText = findViewById(R.id.aboutVersionText)
        descText = findViewById(R.id.aboutAppDesc)
        badgeNoInternet = findViewById(R.id.badgeNoInternet)
        badgeZeroBg = findViewById(R.id.badgeZeroBg)
        badgeNoAds = findViewById(R.id.badgeNoAds)

        reliabilityCard = findViewById(R.id.aboutReliabilityCard)
        reliabilityHeader = findViewById(R.id.aboutReliabilityHeader)
        checkAutoRescan = findViewById(R.id.checkAutoRescan)
        boundsStatusText = findViewById(R.id.aboutBoundsStatus)
        btnRescanNow = findViewById(R.id.btnRescanLogsNow)

        creatorCard = findViewById(R.id.aboutCreatorCard)
        creatorHeader = findViewById(R.id.aboutCreatorHeader)
        creatorNameText = findViewById(R.id.aboutCreatorName)
        creatorNoteText = findViewById(R.id.aboutCreatorNote)

        linksCard = findViewById(R.id.aboutLinksCard)
        linksHeader = findViewById(R.id.aboutLinksHeader)
        btnRepo = findViewById(R.id.btnOpenRepo)
        btnProfile = findViewById(R.id.btnOpenProfile)
        btnWebsite = findViewById(R.id.btnOpenWebsite)
        btnShare = findViewById(R.id.btnShareRepo)

        supportCard = findViewById(R.id.aboutSupportCard)
        supportHeader = findViewById(R.id.aboutSupportHeader)
        supportNoteText = findViewById(R.id.aboutSupportNote)
        btnDonate = findViewById(R.id.btnDonateSupport)
        btnCopyUpi = findViewById(R.id.btnCopyUpi)
    }

    private fun refreshBoundsSummary(bounds: LogBounds) {
        val usageStr = bounds.earliestUsageMillis?.let { LogBoundsManager.formatSinceDateTime(it) } ?: getString(R.string.bounds_not_scanned)
        val dataStr = bounds.earliestDataMillis?.let { LogBoundsManager.formatSinceDateTime(it) } ?: getString(R.string.bounds_unavailable_api)
        val lastStr = if (bounds.lastScannedMillis > 0L) LogBoundsManager.formatSinceDateTime(bounds.lastScannedMillis) else getString(R.string.bounds_never)
        boundsStatusText.text = getString(R.string.bounds_status_format, usageStr, dataStr, lastStr)
    }

    private fun applyThemeColors() {
        root.setBackgroundColor(palette.bg)
        topBar.setBackgroundColor(palette.surface)
        ThemeManager.styleSecondaryButton(btnBack, palette)
        titleText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(titleText, palette, emphasize = true)
        ThemeManager.styleIconButton(btnLang, palette)
        btnTheme.text = ThemeManager.getLocalizedThemeShortLabel(this, palette.mode)
        ThemeManager.styleSecondaryButton(btnTheme, palette)

        val cardBg = { ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 8f) }
        identityCard.background = cardBg()
        reliabilityCard.background = cardBg()
        creatorCard.background = cardBg()
        linksCard.background = cardBg()
        supportCard.background = cardBg()

        appNameText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(appNameText, palette, emphasize = true)
        versionText.setTextColor(palette.accent)
        ThemeManager.styleTextWeight(versionText, palette, emphasize = true)
        descText.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(descText, palette)

        val badgeStroke = if (palette.mode == ThemeMode.SUNLIGHT) 1f else 0f
        for (badge in listOf(badgeNoInternet, badgeZeroBg, badgeNoAds)) {
            badge.setTextColor(palette.badgeText)
            badge.background = ThemeManager.flatBox(this, palette.badgeBg, palette.border, badgeStroke, 4f)
            ThemeManager.styleTextWeight(badge, palette, emphasize = true)
        }

        reliabilityHeader.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(reliabilityHeader, palette, emphasize = true)
        checkAutoRescan.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(checkAutoRescan, palette)
        boundsStatusText.setTextColor(palette.textMuted)
        ThemeManager.styleSecondaryButton(btnRescanNow, palette)

        creatorHeader.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(creatorHeader, palette, emphasize = true)
        creatorNameText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(creatorNameText, palette, emphasize = true)
        creatorNoteText.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(creatorNoteText, palette)

        linksHeader.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(linksHeader, palette, emphasize = true)
        ThemeManager.stylePrimaryButton(btnRepo, palette)
        ThemeManager.styleSecondaryButton(btnProfile, palette)
        ThemeManager.styleSecondaryButton(btnWebsite, palette)
        ThemeManager.styleSecondaryButton(btnShare, palette)

        supportHeader.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(supportHeader, palette, emphasize = true)
        supportNoteText.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(supportNoteText, palette)
        ThemeManager.stylePrimaryButton(btnDonate, palette)
        ThemeManager.styleSecondaryButton(btnCopyUpi, palette)
    }

    private fun handleVersionTap() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapElapsedMs > 3000L) {
            versionTapCount = 1
        } else {
            versionTapCount += 1
        }
        lastTapElapsedMs = now

        if (versionTapCount >= 7) {
            versionTapCount = 0
            lastTapElapsedMs = 0L
            CreatorProof.showVerificationDialog(this, palette)
        }
    }

    private fun openExternalUrl(url: String) {
        if (!CreatorProof.isConfiguredUrl(url)) return
        SafeGuards.safeStartActivity(this, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun shareRepoLink() {
        val shareText = getString(
            R.string.share_repo_message,
            CreatorProof.APP_DISPLAY_NAME,
            CreatorProof.GITHUB_REPO_URL
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, CreatorProof.APP_DISPLAY_NAME)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        SafeGuards.safeStartActivity(
            this,
            Intent.createChooser(intent, getString(R.string.share_repo_chooser))
        )
    }
}
