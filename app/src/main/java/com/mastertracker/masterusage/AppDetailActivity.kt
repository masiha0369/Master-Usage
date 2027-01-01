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
import java.util.Calendar
import java.util.concurrent.Future

class AppDetailActivity : BaseActivity() {

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_APP_UID = "extra_app_uid"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_START_TIME = "extra_start_time"
        const val EXTRA_END_TIME = "extra_end_time"
        const val EXTRA_RANGE_LABEL = "extra_range_label"
    }

    private lateinit var palette: ThemePalette
    private lateinit var rootContainer: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var titleText: TextView
    private lateinit var btnLang: ImageButton
    private lateinit var btnTheme: Button
    private lateinit var btnAbout: Button
    private lateinit var rollbackBanner: TextView

    private lateinit var packageLabel: TextView
    private lateinit var detailModeRow: LinearLayout
    private lateinit var btnTabScreenTime: Button
    private lateinit var btnTabDataUsage: Button

    private lateinit var resetCard: LinearLayout
    private lateinit var resetHeaderText: TextView
    private lateinit var resetValueText: TextView
    private lateinit var btnSetReset: Button
    private lateinit var btnToday: Button
    private lateinit var btnYesterday: Button

    private lateinit var customCard: LinearLayout
    private lateinit var customHeaderText: TextView
    private lateinit var boundsNoteText: TextView
    private lateinit var btnFromDate: Button
    private lateinit var btnToDate: Button
    private lateinit var btnSetToNow: Button
    private lateinit var btnCalculate: Button
    private lateinit var errorText: TextView

    private lateinit var resultCard: LinearLayout
    private lateinit var totalValueText: TextView
    private lateinit var resultMetaText: TextView
    private lateinit var dataSplitContainer: LinearLayout
    private lateinit var mobileSplitText: TextView
    private lateinit var wifiSplitText: TextView
    private lateinit var retentionNoteText: TextView

    private lateinit var breakdownHeaderText: TextView
    private lateinit var breakdownEmptyText: TextView
    private lateinit var sessionListView: ListView
    private lateinit var dataBucketListView: ListView

    private lateinit var sessionAdapter: SessionListAdapter
    private lateinit var bucketAdapter: DataBucketListAdapter

    private var activeFuture: Future<*>? = null
    private var cachedBounds: LogBounds = LogBounds.empty()

    private var targetPackage = ""
    private var appName = ""
    private var appUid = -1
    private var currentMode = TrackingMode.SCREEN_TIME
    private var currentReset = ResetTime(0, 0)
    private var selectedStartMs = 0L
    private var selectedEndMs = 0L
    private var activeRangeLabel = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_detail)

        targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        appName = intent.getStringExtra(EXTRA_APP_NAME).orEmpty().ifEmpty { targetPackage }
        appUid = intent.getIntExtra(EXTRA_APP_UID, -1)
        currentMode = TrackingMode.fromKey(intent.getStringExtra(EXTRA_MODE))
        cachedBounds = LogBoundsManager.getCachedBounds(this)

        if (targetPackage.isEmpty()) {
            finish()
            return
        }
        if (appUid < 0) {
            appUid = SafeGuards.safeGetAppUid(packageManager, targetPackage)
        }

        currentReset = PrefsHelper.getResetTime(this, targetPackage) ?: ResetTime(0, 0)
        val preStart = intent.getLongExtra(EXTRA_START_TIME, -1L)
        val preEnd = intent.getLongExtra(EXTRA_END_TIME, -1L)
        if (preStart > 0L && preEnd > preStart) {
            selectedStartMs = preStart
            selectedEndMs = preEnd
            activeRangeLabel = intent.getStringExtra(EXTRA_RANGE_LABEL).orEmpty()
                .ifEmpty { getString(R.string.custom_range_label) }
        } else {
            val initialWindow = ExactUsageFetcher.computeTodayWindow(currentReset)
            selectedStartMs = initialWindow.first
            selectedEndMs = initialWindow.second
            activeRangeLabel = getString(R.string.today_since_format, ExactUsageFetcher.formatResetTime(currentReset))
        }

        bindViews()
        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(rootContainer)

        sessionAdapter = SessionListAdapter(this, palette)
        sessionListView.adapter = sessionAdapter

        bucketAdapter = DataBucketListAdapter(this, palette)
        dataBucketListView.adapter = bucketAdapter

        titleText.text = appName
        packageLabel.text = getString(R.string.package_uid_format, targetPackage, appUid)

        refreshModeTabs()
        clampSelectionToActiveBounds()
        refreshResetLabels()
        refreshDateButtons()
        wireClicks()
        runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            activeFuture?.cancel(true)
        } catch (_: Throwable) {
            // Safe no-op.
        }
    }

    private fun activeEarliestBoundMs(): Long? {
        return if (currentMode == TrackingMode.SCREEN_TIME) {
            cachedBounds.earliestUsageMillis
        } else {
            cachedBounds.earliestDataMillis
        }
    }

    private fun clampSelectionToActiveBounds() {
        val now = System.currentTimeMillis()
        val earliest = activeEarliestBoundMs()
        selectedStartMs = LogBoundsManager.clampToBounds(selectedStartMs, earliest, now)
        selectedEndMs = LogBoundsManager.clampToBounds(selectedEndMs, earliest, now)
        if (selectedEndMs < selectedStartMs) {
            selectedEndMs = now
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.detailRoot)
        topBar = findViewById(R.id.detailTopBar)
        btnBack = findViewById(R.id.btnDetailBack)
        titleText = findViewById(R.id.detailTitle)
        btnLang = findViewById(R.id.btnDetailLang)
        btnTheme = findViewById(R.id.btnDetailTheme)
        btnAbout = findViewById(R.id.btnDetailAbout)
        rollbackBanner = findViewById(R.id.detailRollbackBanner)

        packageLabel = findViewById(R.id.detailPackageLabel)
        detailModeRow = findViewById(R.id.detailModeRow)
        btnTabScreenTime = findViewById(R.id.btnTabScreenTime)
        btnTabDataUsage = findViewById(R.id.btnTabDataUsage)

        resetCard = findViewById(R.id.resetSectionCard)
        resetHeaderText = findViewById(R.id.resetSectionHeader)
        resetValueText = findViewById(R.id.savedResetValue)
        btnSetReset = findViewById(R.id.btnSetResetTime)
        btnToday = findViewById(R.id.btnQuickToday)
        btnYesterday = findViewById(R.id.btnQuickYesterday)

        customCard = findViewById(R.id.customRangeCard)
        customHeaderText = findViewById(R.id.customRangeHeader)
        boundsNoteText = findViewById(R.id.detailBoundsNote)
        btnFromDate = findViewById(R.id.btnPickFrom)
        btnToDate = findViewById(R.id.btnPickTo)
        btnSetToNow = findViewById(R.id.btnSetToNow)
        btnCalculate = findViewById(R.id.btnCalculateUsage)
        errorText = findViewById(R.id.detailErrorText)

        resultCard = findViewById(R.id.resultSummaryCard)
        totalValueText = findViewById(R.id.resultTotalDuration)
        resultMetaText = findViewById(R.id.resultMetaLine)
        dataSplitContainer = findViewById(R.id.dataSplitContainer)
        mobileSplitText = findViewById(R.id.mobileSplitText)
        wifiSplitText = findViewById(R.id.wifiSplitText)
        retentionNoteText = findViewById(R.id.retentionInfoNote)

        breakdownHeaderText = findViewById(R.id.sessionsSectionHeader)
        breakdownEmptyText = findViewById(R.id.sessionsEmptyText)
        sessionListView = findViewById(R.id.sessionsListView)
        dataBucketListView = findViewById(R.id.dataBucketsListView)
    }

    private fun applyThemeColors() {
        rootContainer.setBackgroundColor(palette.bg)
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

        packageLabel.setTextColor(palette.textMuted)
        detailModeRow.background = ThemeManager.flatBox(this, palette.surfaceAlt, palette.border, palette.borderWidthDp, 6f)

        resetCard.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 6f)
        customCard.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 6f)
        resultCard.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 6f)

        resetHeaderText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(resetHeaderText, palette, emphasize = true)
        resetValueText.setTextColor(palette.textMuted)
        ThemeManager.styleSecondaryButton(btnSetReset, palette)
        ThemeManager.stylePrimaryButton(btnToday, palette)
        ThemeManager.styleSecondaryButton(btnYesterday, palette)

        customHeaderText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(customHeaderText, palette, emphasize = true)
        boundsNoteText.setTextColor(palette.textMuted)
        ThemeManager.styleSecondaryButton(btnFromDate, palette)
        ThemeManager.styleSecondaryButton(btnToDate, palette)
        ThemeManager.styleSecondaryButton(btnSetToNow, palette)
        ThemeManager.stylePrimaryButton(btnCalculate, palette)

        errorText.setTextColor(palette.noteText)
        errorText.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 4f)

        totalValueText.setTextColor(palette.textPrimary)
        totalValueText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        resultMetaText.setTextColor(palette.textMuted)
        mobileSplitText.setTextColor(palette.textPrimary)
        mobileSplitText.background = ThemeManager.flatBox(this, palette.surfaceAlt, palette.border, palette.borderWidthDp, 4f)
        wifiSplitText.setTextColor(palette.textPrimary)
        wifiSplitText.background = ThemeManager.flatBox(this, palette.surfaceAlt, palette.border, palette.borderWidthDp, 4f)

        retentionNoteText.setTextColor(palette.noteText)
        retentionNoteText.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 4f)
        breakdownHeaderText.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(breakdownHeaderText, palette, emphasize = true)
        breakdownEmptyText.setTextColor(palette.textMuted)
    }

    private fun refreshModeTabs() {
        if (currentMode == TrackingMode.SCREEN_TIME) {
            ThemeManager.stylePrimaryButton(btnTabScreenTime, palette)
            ThemeManager.styleSecondaryButton(btnTabDataUsage, palette)
            dataSplitContainer.visibility = View.GONE
            sessionListView.visibility = View.VISIBLE
            dataBucketListView.visibility = View.GONE
            breakdownHeaderText.text = getString(R.string.sessions_header)
            btnCalculate.text = getString(R.string.calculate_usage)
        } else {
            ThemeManager.styleSecondaryButton(btnTabScreenTime, palette)
            ThemeManager.stylePrimaryButton(btnTabDataUsage, palette)
            dataSplitContainer.visibility = View.VISIBLE
            sessionListView.visibility = View.GONE
            dataBucketListView.visibility = View.VISIBLE
            breakdownHeaderText.text = getString(R.string.data_buckets_header)
            btnCalculate.text = getString(R.string.calculate_data_usage)
        }

        val earliest = activeEarliestBoundMs()
        if (earliest != null) {
            boundsNoteText.visibility = View.VISIBLE
            boundsNoteText.text = getString(R.string.available_since_format, LogBoundsManager.formatSinceDateTime(earliest))
        } else {
            boundsNoteText.visibility = View.GONE
        }

        val yest = ExactUsageFetcher.computeYesterdayWindow(currentReset)
        val allowYesterday = earliest == null || yest.second >= earliest
        btnYesterday.visibility = if (allowYesterday) View.VISIBLE else View.GONE
    }

    private fun wireClicks() {
        btnBack.setOnClickListener { finish() }
        btnLang.setOnClickListener { LocaleHelper.showLanguageDialog(this) }
        btnTheme.setOnClickListener { ThemeManager.showThemeSelectorDialog(this) }
        btnAbout.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, AboutActivity::class.java))
        }

        btnTabScreenTime.setOnClickListener {
            if (currentMode != TrackingMode.SCREEN_TIME) {
                currentMode = TrackingMode.SCREEN_TIME
                refreshModeTabs()
                clampSelectionToActiveBounds()
                refreshDateButtons()
                runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
            }
        }
        btnTabDataUsage.setOnClickListener {
            if (currentMode != TrackingMode.DATA_USAGE) {
                currentMode = TrackingMode.DATA_USAGE
                refreshModeTabs()
                clampSelectionToActiveBounds()
                refreshDateButtons()
                runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
            }
        }

        btnSetReset.setOnClickListener {
            SafeGuards.safeTimePicker(
                activity = this,
                initialHour = currentReset.hour,
                initialMinute = currentReset.minute
            ) { hourOfDay, minute ->
                currentReset = ResetTime(hourOfDay, minute)
                PrefsHelper.setResetTime(this, targetPackage, hourOfDay, minute)
                SafeStateManager.commitLkgUiState(this, palette.mode, "AppDetailActivity")
                refreshResetLabels()
                refreshModeTabs()
                val window = ExactUsageFetcher.computeTodayWindow(currentReset)
                val earliest = activeEarliestBoundMs()
                selectedStartMs = LogBoundsManager.clampToBounds(window.first, earliest, window.second)
                selectedEndMs = window.second
                activeRangeLabel = getString(R.string.today_since_format, ExactUsageFetcher.formatResetTime(currentReset))
                refreshDateButtons()
                runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
            }
        }

        btnToday.setOnClickListener {
            val window = ExactUsageFetcher.computeTodayWindow(currentReset)
            val earliest = activeEarliestBoundMs()
            selectedStartMs = LogBoundsManager.clampToBounds(window.first, earliest, window.second)
            selectedEndMs = window.second
            activeRangeLabel = getString(R.string.today_since_format, ExactUsageFetcher.formatResetTime(currentReset))
            refreshDateButtons()
            runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
        }

        btnYesterday.setOnClickListener {
            val window = ExactUsageFetcher.computeYesterdayWindow(currentReset)
            val earliest = activeEarliestBoundMs()
            selectedStartMs = LogBoundsManager.clampToBounds(window.first, earliest, window.second)
            selectedEndMs = window.second
            activeRangeLabel = getString(R.string.yesterday_prev_24h)
            refreshDateButtons()
            runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
        }

        btnFromDate.setOnClickListener {
            pickDateThenTime(selectedStartMs) { pickedMs ->
                selectedStartMs = pickedMs
                activeRangeLabel = getString(R.string.custom_range_label)
                refreshDateButtons()
            }
        }
        btnToDate.setOnClickListener {
            pickDateThenTime(selectedEndMs) { pickedMs ->
                selectedEndMs = pickedMs
                activeRangeLabel = getString(R.string.custom_range_label)
                refreshDateButtons()
            }
        }
        btnSetToNow.setOnClickListener {
            selectedEndMs = System.currentTimeMillis()
            activeRangeLabel = getString(R.string.custom_range_label)
            refreshDateButtons()
        }
        btnCalculate.setOnClickListener {
            if (selectedEndMs <= selectedStartMs) {
                errorText.visibility = View.VISIBLE
                errorText.text = getString(R.string.invalid_date_range)
                return@setOnClickListener
            }
            errorText.visibility = View.GONE
            runCalculation(selectedStartMs, selectedEndMs, activeRangeLabel)
        }
    }

    private fun refreshResetLabels() {
        val formatted = ExactUsageFetcher.formatResetTime(currentReset)
        resetValueText.text = getString(R.string.saved_reset_format, formatted)
        btnToday.text = getString(R.string.today_since_format, formatted)
        btnYesterday.text = getString(R.string.yesterday_prev_24h)
    }

    private fun refreshDateButtons() {
        btnFromDate.text = getString(R.string.from_button_format, ExactUsageFetcher.formatDateTimeButton(selectedStartMs))
        btnToDate.text = getString(R.string.to_button_format, ExactUsageFetcher.formatDateTimeButton(selectedEndMs))
    }

    private fun pickDateThenTime(initialMs: Long, onPicked: (Long) -> Unit) {
        val now = System.currentTimeMillis()
        val earliest = activeEarliestBoundMs()
        val minDate = earliest?.let { LogBoundsManager.startOfDay(it) }

        SafeGuards.safeDatePicker(
            activity = this,
            initialMs = initialMs,
            minMs = minDate,
            maxMs = now
        ) { year, month, dayOfMonth ->
            val pickedDayCal = Calendar.getInstance().apply {
                timeInMillis = initialMs
                set(year, month, dayOfMonth)
            }
            val dayStartMs = LogBoundsManager.startOfDay(pickedDayCal.timeInMillis)
            val isEarliestDay = earliest != null && LogBoundsManager.isSameDay(dayStartMs, earliest)
            val isToday = LogBoundsManager.isSameDay(dayStartMs, now)

            SafeGuards.safeTimePicker(
                activity = this,
                initialHour = pickedDayCal.get(Calendar.HOUR_OF_DAY),
                initialMinute = pickedDayCal.get(Calendar.MINUTE),
                minMsBound = if (isEarliestDay) earliest else null,
                maxMsBound = if (isToday) now else null,
                selectedDayStartMs = dayStartMs
            ) { hourOfDay, minute ->
                pickedDayCal.set(Calendar.HOUR_OF_DAY, hourOfDay)
                pickedDayCal.set(Calendar.MINUTE, minute)
                pickedDayCal.set(Calendar.SECOND, 0)
                pickedDayCal.set(Calendar.MILLISECOND, 0)
                onPicked(LogBoundsManager.clampToBounds(pickedDayCal.timeInMillis, earliest, now))
            }
        }
    }

    private fun runCalculation(startMs: Long, endMs: Long, rangeLabel: String) {
        errorText.visibility = View.GONE
        rollbackBanner.visibility = View.GONE
        totalValueText.text = getString(R.string.calculating_placeholder)
        resultMetaText.text = rangeLabel
        activeFuture?.cancel(true)

        val requestedMode = currentMode
        if (requestedMode == TrackingMode.SCREEN_TIME) {
            activeFuture = SafeExecutor.executeWithTimeout(
                timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
                activity = this,
                task = {
                    val res = ExactUsageFetcher.fetchUsage(applicationContext, targetPackage, startMs, endMs)
                    SafeStateManager.commitLkgCustomUsage(applicationContext, targetPackage, res)
                    res
                },
                onSuccess = { result ->
                    if (currentMode != TrackingMode.SCREEN_TIME) return@executeWithTimeout
                    renderUsageResult(result, rangeLabel, fromRollback = false)
                },
                onRollbackFallback = {
                    if (currentMode != TrackingMode.SCREEN_TIME) return@executeWithTimeout
                    val fallback = SafeStateManager.rollbackCustomUsage(applicationContext, targetPackage)
                        ?: UsageResult(0L, emptyList(), false)
                    renderUsageResult(fallback, rangeLabel, fromRollback = true)
                }
            )
        } else {
            activeFuture = SafeExecutor.executeWithTimeout(
                timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
                activity = this,
                task = {
                    val res = ExactDataFetcher.fetchDataUsage(applicationContext, appUid, startMs, endMs)
                    SafeStateManager.commitLkgCustomData(applicationContext, targetPackage, res)
                    res
                },
                onSuccess = { result ->
                    if (currentMode != TrackingMode.DATA_USAGE) return@executeWithTimeout
                    renderDataResult(result, rangeLabel, fromRollback = false)
                },
                onRollbackFallback = {
                    if (currentMode != TrackingMode.DATA_USAGE) return@executeWithTimeout
                    val fallback = SafeStateManager.rollbackCustomData(applicationContext, targetPackage)
                        ?: DataUsageResult(DataUsageStatus.OK, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(), null)
                    renderDataResult(fallback, rangeLabel, fromRollback = true)
                }
            )
        }
    }

    private fun renderUsageResult(result: UsageResult, rangeLabel: String, fromRollback: Boolean) {
        rollbackBanner.visibility = if (fromRollback) View.VISIBLE else View.GONE
        if (fromRollback) rollbackBanner.text = getString(R.string.rollback_banner_text)
        totalValueText.text = ExactUsageFetcher.formatDurationExact(result.totalDurationMs)
        val count = result.sessionsNewestFirst.size
        val word = if (count == 1) getString(R.string.session_singular) else getString(R.string.session_plural)
        resultMetaText.text = getString(R.string.result_meta_format, count, word, rangeLabel)
        if (result.isOlderThanSevenDays) {
            retentionNoteText.visibility = View.VISIBLE
            retentionNoteText.text = getString(R.string.seven_day_retention_note)
        } else {
            retentionNoteText.visibility = View.GONE
        }
        sessionAdapter.submitList(result.sessionsNewestFirst)
        breakdownEmptyText.text = getString(R.string.no_sessions_found)
        breakdownEmptyText.visibility = if (count == 0) View.VISIBLE else View.GONE
    }

    private fun renderDataResult(result: DataUsageResult, rangeLabel: String, fromRollback: Boolean) {
        rollbackBanner.visibility = if (fromRollback) View.VISIBLE else View.GONE
        if (fromRollback) rollbackBanner.text = getString(R.string.rollback_banner_text)
        totalValueText.text = ExactDataFetcher.formatBytes(result.combinedTotalBytes)
        val count = result.bucketsNewestFirst.size
        val word = if (count == 1) getString(R.string.bucket_singular) else getString(R.string.bucket_plural)
        resultMetaText.text = getString(R.string.result_meta_format, count, word, rangeLabel)
        mobileSplitText.text = getString(
            R.string.mobile_split_format,
            ExactDataFetcher.formatBytes(result.mobileTotalBytes),
            ExactDataFetcher.formatBytes(result.mobileRxBytes),
            ExactDataFetcher.formatBytes(result.mobileTxBytes)
        )
        wifiSplitText.text = getString(
            R.string.wifi_split_format,
            ExactDataFetcher.formatBytes(result.wifiTotalBytes),
            ExactDataFetcher.formatBytes(result.wifiRxBytes),
            ExactDataFetcher.formatBytes(result.wifiTxBytes)
        )
        retentionNoteText.visibility = View.VISIBLE
        retentionNoteText.text = result.statusMessage ?: getString(R.string.data_bucket_info_note)
        bucketAdapter.submitList(result.bucketsNewestFirst)
        breakdownEmptyText.text = if (result.status == DataUsageStatus.UNSUPPORTED_API) {
            getString(R.string.data_unsupported_api)
        } else {
            getString(R.string.no_data_buckets_found)
        }
        breakdownEmptyText.visibility = if (count == 0) View.VISIBLE else View.GONE
    }
}
