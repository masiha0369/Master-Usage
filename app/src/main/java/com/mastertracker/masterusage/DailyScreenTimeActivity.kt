package com.mastertracker.masterusage

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Future

class DailyScreenTimeActivity : BaseActivity() {

    private lateinit var palette: ThemePalette
    private lateinit var root: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var titleText: TextView
    private lateinit var btnLang: ImageButton
    private lateinit var btnTheme: Button
    private lateinit var btnAbout: Button
    private lateinit var rollbackBanner: TextView

    private lateinit var btnToday: Button
    private lateinit var btnYesterday: Button
    private lateinit var btnPickDate: Button
    private lateinit var btnPrevDay: Button
    private lateinit var btnNextDay: Button
    private lateinit var activeDayLabel: TextView
    private lateinit var boundsNoteText: TextView

    private lateinit var summaryCard: LinearLayout
    private lateinit var totalTimeText: TextView
    private lateinit var summaryMetaText: TextView
    private lateinit var partialDayNote: TextView
    private lateinit var retentionNote: TextView
    private lateinit var emptyText: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: DailyScreenTimeAdapter

    private var activeFuture: Future<*>? = null
    private var earliestUsageMs: Long? = null
    private var currentStartMs = 0L
    private var currentEndMs = 0L
    private var dayOffset = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daily_screen_time)

        bindViews()
        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(root)

        earliestUsageMs = LogBoundsManager.getCachedBounds(this).earliestUsageMillis
        updateBoundsLabel()

        adapter = DailyScreenTimeAdapter(this, palette) { item ->
            val rangeLabel = ExactUsageFetcher.formatDayLabel(this, currentStartMs)
            val intent = Intent(this, AppDetailActivity::class.java).apply {
                putExtra(AppDetailActivity.EXTRA_PACKAGE_NAME, item.packageName)
                putExtra(AppDetailActivity.EXTRA_APP_NAME, item.appName)
                putExtra(AppDetailActivity.EXTRA_MODE, TrackingMode.SCREEN_TIME.key)
                putExtra(AppDetailActivity.EXTRA_START_TIME, currentStartMs)
                putExtra(AppDetailActivity.EXTRA_END_TIME, currentEndMs)
                putExtra(AppDetailActivity.EXTRA_RANGE_LABEL, rangeLabel)
            }
            SafeGuards.safeStartActivity(this, intent)
        }
        listView.adapter = adapter

        btnBack.setOnClickListener { finish() }
        btnLang.setOnClickListener { LocaleHelper.showLanguageDialog(this) }
        btnTheme.setOnClickListener { ThemeManager.showThemeSelectorDialog(this) }
        btnAbout.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, AboutActivity::class.java))
        }

        btnToday.setOnClickListener { loadDayOffset(0) }
        btnYesterday.setOnClickListener { loadDayOffset(-1) }
        btnPrevDay.setOnClickListener {
            if (canStepEarlier()) loadDayOffset(dayOffset - 1)
        }
        btnNextDay.setOnClickListener {
            if (dayOffset < 0) loadDayOffset(dayOffset + 1)
        }
        btnPickDate.setOnClickListener { openDatePicker() }

        SafeStateManager.commitLkgUiState(this, palette.mode, "DailyScreenTimeActivity")
        loadDayOffset(0)
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            activeFuture?.cancel(true)
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    private fun bindViews() {
        root = findViewById(R.id.dailyStRoot)
        topBar = findViewById(R.id.dailyStTopBar)
        btnBack = findViewById(R.id.btnDailyStBack)
        titleText = findViewById(R.id.dailyStTitle)
        btnLang = findViewById(R.id.btnDailyStLang)
        btnTheme = findViewById(R.id.btnDailyStTheme)
        btnAbout = findViewById(R.id.btnDailyStAbout)
        rollbackBanner = findViewById(R.id.dailyStRollbackBanner)

        btnToday = findViewById(R.id.btnStToday)
        btnYesterday = findViewById(R.id.btnStYesterday)
        btnPickDate = findViewById(R.id.btnStPickDate)
        btnPrevDay = findViewById(R.id.btnStPrevDay)
        btnNextDay = findViewById(R.id.btnStNextDay)
        activeDayLabel = findViewById(R.id.dailyStActiveDayLabel)
        boundsNoteText = findViewById(R.id.dailyStBoundsNote)

        summaryCard = findViewById(R.id.dailyStSummaryCard)
        totalTimeText = findViewById(R.id.dailyStTotalTime)
        summaryMetaText = findViewById(R.id.dailyStSummaryMeta)
        partialDayNote = findViewById(R.id.dailyStPartialDayNote)
        retentionNote = findViewById(R.id.dailyStRetentionNote)
        emptyText = findViewById(R.id.dailyStEmptyText)
        listView = findViewById(R.id.dailyStListView)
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
        ThemeManager.styleSecondaryButton(btnAbout, palette)

        rollbackBanner.setTextColor(palette.noteText)
        rollbackBanner.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 4f)
        ThemeManager.styleTextWeight(rollbackBanner, palette, emphasize = true)

        ThemeManager.stylePrimaryButton(btnToday, palette)
        ThemeManager.styleSecondaryButton(btnYesterday, palette)
        ThemeManager.styleSecondaryButton(btnPickDate, palette)
        ThemeManager.styleSecondaryButton(btnPrevDay, palette)
        ThemeManager.styleSecondaryButton(btnNextDay, palette)
        activeDayLabel.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(activeDayLabel, palette, emphasize = true)
        boundsNoteText.setTextColor(palette.textMuted)

        summaryCard.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 8f)
        totalTimeText.setTextColor(palette.textPrimary)
        totalTimeText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        summaryMetaText.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(summaryMetaText, palette)

        partialDayNote.setTextColor(palette.badgeText)
        partialDayNote.background = ThemeManager.flatBox(this, palette.badgeBg, palette.border, if (palette.mode == ThemeMode.SUNLIGHT) 1f else 0f, 4f)
        retentionNote.setTextColor(palette.noteText)
        retentionNote.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 4f)
        emptyText.setTextColor(palette.textMuted)
    }

    private fun updateBoundsLabel() {
        val earliest = earliestUsageMs
        if (earliest != null) {
            boundsNoteText.visibility = View.VISIBLE
            boundsNoteText.text = getString(R.string.available_since_format, LogBoundsManager.formatSinceDateTime(earliest))
        } else {
            boundsNoteText.visibility = View.GONE
        }
        val yesterdayStart = ExactUsageFetcher.getMidnightDayWindow(-1).first
        val allowYesterday = earliest == null || LogBoundsManager.endOfDay(yesterdayStart) >= earliest
        btnYesterday.visibility = if (allowYesterday) View.VISIBLE else View.GONE
    }

    private fun canStepEarlier(): Boolean {
        val earliest = earliestUsageMs ?: return true
        return currentStartMs > LogBoundsManager.startOfDay(earliest)
    }

    private fun updateNavButtons() {
        val allowPrev = canStepEarlier()
        btnPrevDay.isEnabled = allowPrev
        btnPrevDay.alpha = if (allowPrev) 1f else 0.4f

        val allowNext = dayOffset < 0
        btnNextDay.isEnabled = allowNext
        btnNextDay.alpha = if (allowNext) 1f else 0.4f
    }

    private fun updatePartialDayTag() {
        val earliest = earliestUsageMs
        if (earliest != null && LogBoundsManager.isSameDay(currentStartMs, earliest)) {
            partialDayNote.visibility = View.VISIBLE
            partialDayNote.text = getString(R.string.logs_started_at_format, LogBoundsManager.formatTimeOnly(earliest))
        } else {
            partialDayNote.visibility = View.GONE
        }
    }

    private fun loadDayOffset(offset: Int) {
        val earliest = earliestUsageMs
        val rawWin = ExactUsageFetcher.getMidnightDayWindow(offset.coerceAtMost(0))
        val clampedStart = if (earliest != null && rawWin.first < LogBoundsManager.startOfDay(earliest)) {
            LogBoundsManager.startOfDay(earliest)
        } else {
            rawWin.first
        }

        currentStartMs = clampedStart
        currentEndMs = if (clampedStart != rawWin.first) {
            LogBoundsManager.endOfDay(clampedStart).coerceAtMost(System.currentTimeMillis())
        } else {
            rawWin.second
        }

        val todayStart = ExactUsageFetcher.getMidnightDayWindow(0).first
        dayOffset = ((currentStartMs - todayStart) / (24L * 3600L * 1000L)).toInt().coerceAtMost(0)

        if (dayOffset == 0) {
            ThemeManager.stylePrimaryButton(btnToday, palette)
            ThemeManager.styleSecondaryButton(btnYesterday, palette)
        } else if (dayOffset == -1) {
            ThemeManager.styleSecondaryButton(btnToday, palette)
            ThemeManager.stylePrimaryButton(btnYesterday, palette)
        } else {
            ThemeManager.styleSecondaryButton(btnToday, palette)
            ThemeManager.styleSecondaryButton(btnYesterday, palette)
        }

        updateNavButtons()
        updatePartialDayTag()
        activeDayLabel.text = ExactUsageFetcher.formatDayLabel(this, currentStartMs)
        fetchAndRender(currentStartMs, currentEndMs)
    }

    private fun openDatePicker() {
        val minMs = earliestUsageMs?.let { LogBoundsManager.startOfDay(it) }
        SafeGuards.safeDatePicker(
            activity = this,
            initialMs = currentStartMs,
            minMs = minMs,
            maxMs = System.currentTimeMillis()
        ) { year, month, dayOfMonth ->
            val win = ExactUsageFetcher.getMidnightWindowForDate(year, month, dayOfMonth)
            val safeStart = if (minMs != null && win.first < minMs) minMs else win.first
            currentStartMs = safeStart
            currentEndMs = if (safeStart != win.first) {
                LogBoundsManager.endOfDay(safeStart).coerceAtMost(System.currentTimeMillis())
            } else {
                win.second
            }
            val todayStart = ExactUsageFetcher.getMidnightDayWindow(0).first
            dayOffset = ((currentStartMs - todayStart) / (24L * 3600L * 1000L)).toInt().coerceAtMost(0)
            ThemeManager.styleSecondaryButton(btnToday, palette)
            ThemeManager.styleSecondaryButton(btnYesterday, palette)
            updateNavButtons()
            updatePartialDayTag()
            activeDayLabel.text = ExactUsageFetcher.formatDayLabel(this, currentStartMs)
            fetchAndRender(currentStartMs, currentEndMs)
        }
    }

    private fun fetchAndRender(startMs: Long, endMs: Long) {
        totalTimeText.text = getString(R.string.calculating_placeholder)
        emptyText.visibility = View.GONE
        rollbackBanner.visibility = View.GONE
        activeFuture?.cancel(true)

        activeFuture = SafeExecutor.executeWithTimeout(
            timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
            activity = this,
            task = {
                val result = ExactUsageFetcher.getAllAppsUsage(applicationContext, startMs, endMs)
                SafeStateManager.commitLkgDailyUsage(applicationContext, result)
                result
            },
            onSuccess = { result ->
                renderResult(result, fromRollback = false)
            },
            onRollbackFallback = {
                val fallback = SafeStateManager.rollbackDailyUsage(applicationContext)
                if (fallback != null) {
                    renderResult(fallback, fromRollback = true)
                } else {
                    renderResult(AllAppsUsageResult(0L, 0, 0, false, emptyList()), fromRollback = true)
                }
            }
        )
    }

    private fun renderResult(result: AllAppsUsageResult, fromRollback: Boolean) {
        rollbackBanner.visibility = if (fromRollback) View.VISIBLE else View.GONE
        if (fromRollback) {
            rollbackBanner.text = getString(R.string.rollback_banner_text)
        }
        totalTimeText.text = ExactUsageFetcher.formatDurationExact(result.totalDeviceDurationMs)
        summaryMetaText.text = getString(
            R.string.daily_st_meta_format,
            result.totalAppsUsed,
            result.totalSessionCount
        )
        retentionNote.visibility = if (result.isOlderThanSevenDays) View.VISIBLE else View.GONE
        adapter.submitList(result.appsRanked)
        emptyText.visibility = if (result.appsRanked.isEmpty()) View.VISIBLE else View.GONE
    }
}
