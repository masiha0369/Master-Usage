package com.mastertracker.masterusage

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.Calendar
import java.util.concurrent.Future

class DailyDataUsageActivity : BaseActivity() {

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
    private lateinit var btn7Days: Button
    private lateinit var btn30Days: Button
    private lateinit var btnPickDate: Button
    private lateinit var boundsNoteText: TextView

    private lateinit var btnFilterAll: Button
    private lateinit var btnFilterMobile: Button
    private lateinit var btnFilterWifi: Button
    private lateinit var checkShowSystem: CheckBox

    private lateinit var summaryCard: LinearLayout
    private lateinit var totalBytesText: TextView
    private lateinit var activePeriodLabel: TextView
    private lateinit var mobileSplitText: TextView
    private lateinit var wifiSplitText: TextView
    private lateinit var statusNote: TextView
    private lateinit var emptyText: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: DailyDataUsageAdapter

    private var activeFuture: Future<*>? = null
    private var earliestDataMs: Long? = null
    private var currentStartMs = 0L
    private var currentEndMs = 0L
    private var currentPeriodLabel = ""
    private var activeFilter = DataNetworkFilter.ALL
    private var showSystemApps = false
    private var latestResult: AllAppsDataUsageResult? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daily_data_usage)

        showSystemApps = PrefsHelper.getShowSystemApps(this)
        earliestDataMs = LogBoundsManager.getCachedBounds(this).earliestDataMillis
        bindViews()
        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(root)

        checkShowSystem.isChecked = showSystemApps
        applyLogBoundsToPresets()

        adapter = DailyDataUsageAdapter(this, palette) { item ->
            val pkg = item.packageName ?: return@DailyDataUsageAdapter
            val intent = Intent(this, AppDetailActivity::class.java).apply {
                putExtra(AppDetailActivity.EXTRA_PACKAGE_NAME, pkg)
                putExtra(AppDetailActivity.EXTRA_APP_NAME, item.displayName)
                putExtra(AppDetailActivity.EXTRA_APP_UID, item.uid)
                putExtra(AppDetailActivity.EXTRA_MODE, TrackingMode.DATA_USAGE.key)
                putExtra(AppDetailActivity.EXTRA_START_TIME, currentStartMs)
                putExtra(AppDetailActivity.EXTRA_END_TIME, currentEndMs)
                putExtra(AppDetailActivity.EXTRA_RANGE_LABEL, currentPeriodLabel)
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

        btnToday.setOnClickListener { selectPresetPeriod(0, getString(R.string.daily_data_today_window)) }
        btnYesterday.setOnClickListener { selectPresetPeriod(-1, getString(R.string.daily_data_yesterday_window)) }
        btn7Days.setOnClickListener { selectRollingDays(7, getString(R.string.daily_data_7d)) }
        btn30Days.setOnClickListener { selectRollingDays(30, getString(R.string.daily_data_30d)) }
        btnPickDate.setOnClickListener { openDatePicker() }

        btnFilterAll.setOnClickListener {
            activeFilter = DataNetworkFilter.ALL
            refreshFilterButtons()
            renderFilteredList()
        }
        btnFilterMobile.setOnClickListener {
            activeFilter = DataNetworkFilter.MOBILE
            refreshFilterButtons()
            renderFilteredList()
        }
        btnFilterWifi.setOnClickListener {
            activeFilter = DataNetworkFilter.WIFI
            refreshFilterButtons()
            renderFilteredList()
        }

        checkShowSystem.setOnCheckedChangeListener { _, isChecked ->
            showSystemApps = isChecked
            PrefsHelper.setShowSystemApps(this, isChecked)
            renderFilteredList()
        }

        SafeStateManager.commitLkgUiState(this, palette.mode, "DailyDataUsageActivity")
        refreshFilterButtons()
        selectPresetPeriod(0, getString(R.string.daily_data_today_window))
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
        root = findViewById(R.id.dailyDataRoot)
        topBar = findViewById(R.id.dailyDataTopBar)
        btnBack = findViewById(R.id.btnDailyDataBack)
        titleText = findViewById(R.id.dailyDataTitle)
        btnLang = findViewById(R.id.btnDailyDataLang)
        btnTheme = findViewById(R.id.btnDailyDataTheme)
        btnAbout = findViewById(R.id.btnDailyDataAbout)
        rollbackBanner = findViewById(R.id.dailyDataRollbackBanner)

        btnToday = findViewById(R.id.btnDataToday)
        btnYesterday = findViewById(R.id.btnDataYesterday)
        btn7Days = findViewById(R.id.btnData7Days)
        btn30Days = findViewById(R.id.btnData30Days)
        btnPickDate = findViewById(R.id.btnDataPickDate)
        boundsNoteText = findViewById(R.id.dailyDataBoundsNote)

        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterMobile = findViewById(R.id.btnFilterMobile)
        btnFilterWifi = findViewById(R.id.btnFilterWifi)
        checkShowSystem = findViewById(R.id.checkDailyDataSystem)

        summaryCard = findViewById(R.id.dailyDataSummaryCard)
        totalBytesText = findViewById(R.id.dailyDataTotalBytes)
        activePeriodLabel = findViewById(R.id.dailyDataPeriodLabel)
        mobileSplitText = findViewById(R.id.dailyDataMobileSplit)
        wifiSplitText = findViewById(R.id.dailyDataWifiSplit)
        statusNote = findViewById(R.id.dailyDataStatusNote)
        emptyText = findViewById(R.id.dailyDataEmptyText)
        listView = findViewById(R.id.dailyDataListView)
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

        boundsNoteText.setTextColor(palette.textMuted)
        checkShowSystem.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(checkShowSystem, palette)

        summaryCard.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 8f)
        totalBytesText.setTextColor(palette.textPrimary)
        totalBytesText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        activePeriodLabel.setTextColor(palette.textMuted)

        mobileSplitText.setTextColor(palette.textPrimary)
        mobileSplitText.background = ThemeManager.flatBox(this, palette.surfaceAlt, palette.border, palette.borderWidthDp, 4f)
        wifiSplitText.setTextColor(palette.textPrimary)
        wifiSplitText.background = ThemeManager.flatBox(this, palette.surfaceAlt, palette.border, palette.borderWidthDp, 4f)

        statusNote.setTextColor(palette.noteText)
        statusNote.background = ThemeManager.flatBox(this, palette.noteBg, palette.border, palette.borderWidthDp, 4f)
        emptyText.setTextColor(palette.textMuted)
    }

    private fun applyLogBoundsToPresets() {
        val earliest = earliestDataMs
        if (earliest != null) {
            boundsNoteText.visibility = View.VISIBLE
            boundsNoteText.text = getString(R.string.available_since_format, LogBoundsManager.formatSinceDateTime(earliest))
            val now = System.currentTimeMillis()
            val spanDays = ((now - LogBoundsManager.startOfDay(earliest)) / (24L * 3600L * 1000L)).toInt() + 1

            val yesterdayEnd = ExactUsageFetcher.getMidnightDayWindow(-1).second
            btnYesterday.visibility = if (yesterdayEnd >= earliest) View.VISIBLE else View.GONE
            btn7Days.visibility = if (spanDays >= 2) View.VISIBLE else View.GONE
            btn30Days.visibility = if (spanDays >= 8) View.VISIBLE else View.GONE
        } else {
            boundsNoteText.visibility = View.GONE
            btnYesterday.visibility = View.VISIBLE
            btn7Days.visibility = View.VISIBLE
            btn30Days.visibility = View.VISIBLE
        }
    }

    private fun highlightPeriodButton(activeBtn: Button) {
        val all = listOf(btnToday, btnYesterday, btn7Days, btn30Days, btnPickDate)
        for (btn in all) {
            if (btn == activeBtn) ThemeManager.stylePrimaryButton(btn, palette)
            else ThemeManager.styleSecondaryButton(btn, palette)
        }
    }

    private fun refreshFilterButtons() {
        if (activeFilter == DataNetworkFilter.ALL) ThemeManager.stylePrimaryButton(btnFilterAll, palette)
        else ThemeManager.styleSecondaryButton(btnFilterAll, palette)

        if (activeFilter == DataNetworkFilter.MOBILE) ThemeManager.stylePrimaryButton(btnFilterMobile, palette)
        else ThemeManager.styleSecondaryButton(btnFilterMobile, palette)

        if (activeFilter == DataNetworkFilter.WIFI) ThemeManager.stylePrimaryButton(btnFilterWifi, palette)
        else ThemeManager.styleSecondaryButton(btnFilterWifi, palette)
    }

    private fun selectPresetPeriod(dayOffset: Int, label: String) {
        val win = ExactUsageFetcher.getMidnightDayWindow(dayOffset)
        val earliest = earliestDataMs
        currentStartMs = if (earliest != null) LogBoundsManager.clampToBounds(win.first, earliest, win.second) else win.first
        currentEndMs = win.second
        currentPeriodLabel = label
        highlightPeriodButton(if (dayOffset == 0) btnToday else btnYesterday)
        fetchAndRender()
    }

    private fun selectRollingDays(days: Int, label: String) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -(days - 1))
        }
        val earliest = earliestDataMs
        currentStartMs = if (earliest != null && cal.timeInMillis < earliest) earliest else cal.timeInMillis
        currentEndMs = now
        currentPeriodLabel = if (earliest != null && cal.timeInMillis < earliest) {
            getString(R.string.daily_data_capped_format, label)
        } else {
            label
        }
        highlightPeriodButton(if (days == 7) btn7Days else btn30Days)
        fetchAndRender()
    }

    private fun openDatePicker() {
        val minMs = earliestDataMs?.let { LogBoundsManager.startOfDay(it) }
        SafeGuards.safeDatePicker(
            activity = this,
            initialMs = currentStartMs,
            minMs = minMs,
            maxMs = System.currentTimeMillis()
        ) { year, month, dayOfMonth ->
            val win = ExactUsageFetcher.getMidnightWindowForDate(year, month, dayOfMonth)
            val earliest = earliestDataMs
            currentStartMs = if (earliest != null) LogBoundsManager.clampToBounds(win.first, earliest, win.second) else win.first
            currentEndMs = win.second
            currentPeriodLabel = ExactUsageFetcher.formatDayLabel(this, currentStartMs)
            highlightPeriodButton(btnPickDate)
            fetchAndRender()
        }
    }

    private fun fetchAndRender() {
        totalBytesText.text = getString(R.string.calculating_placeholder)
        activePeriodLabel.text = currentPeriodLabel
        emptyText.visibility = View.GONE
        rollbackBanner.visibility = View.GONE
        activeFuture?.cancel(true)

        val start = currentStartMs
        val end = currentEndMs
        activeFuture = SafeExecutor.executeWithTimeout(
            timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
            activity = this,
            task = {
                val result = ExactDataFetcher.getAllAppsDataUsage(applicationContext, start, end)
                SafeStateManager.commitLkgDailyData(applicationContext, result)
                result
            },
            onSuccess = { result ->
                renderResult(result, fromRollback = false)
            },
            onRollbackFallback = {
                val fallback = SafeStateManager.rollbackDailyData(applicationContext)
                if (fallback != null) {
                    renderResult(fallback, fromRollback = true)
                } else {
                    renderResult(
                        AllAppsDataUsageResult(DataUsageStatus.OK, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(), null),
                        fromRollback = true
                    )
                }
            }
        )
    }

    private fun renderResult(result: AllAppsDataUsageResult, fromRollback: Boolean) {
        latestResult = result
        rollbackBanner.visibility = if (fromRollback) View.VISIBLE else View.GONE
        if (fromRollback) {
            rollbackBanner.text = getString(R.string.rollback_banner_text)
        }
        totalBytesText.text = ExactDataFetcher.formatBytes(result.combinedTotalBytes)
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
        statusNote.visibility = View.VISIBLE
        statusNote.text = result.statusMessage ?: getString(R.string.data_bucket_info_note)
        renderFilteredList()
    }

    private fun renderFilteredList() {
        val result = latestResult ?: return
        val filtered = result.appsRanked.filter { app ->
            val sysOk = showSystemApps || !app.isSystemApp
            val netOk = when (activeFilter) {
                DataNetworkFilter.ALL -> app.combinedTotalBytes > 0L
                DataNetworkFilter.MOBILE -> app.mobileTotalBytes > 0L
                DataNetworkFilter.WIFI -> app.wifiTotalBytes > 0L
            }
            sysOk && netOk
        }.sortedByDescending {
            when (activeFilter) {
                DataNetworkFilter.ALL -> it.combinedTotalBytes
                DataNetworkFilter.MOBILE -> it.mobileTotalBytes
                DataNetworkFilter.WIFI -> it.wifiTotalBytes
            }
        }

        adapter.submitList(filtered, activeFilter)
        emptyText.text = if (result.status == DataUsageStatus.UNSUPPORTED_API) {
            getString(R.string.data_unsupported_api)
        } else {
            getString(R.string.no_data_buckets_found)
        }
        emptyText.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }
}
