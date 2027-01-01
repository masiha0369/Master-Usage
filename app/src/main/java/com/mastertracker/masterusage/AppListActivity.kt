package com.mastertracker.masterusage

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Future

class AppListActivity : BaseActivity() {

    companion object {
        const val EXTRA_MODE = "extra_mode"
    }

    private lateinit var palette: ThemePalette
    private lateinit var rootContainer: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var titleText: TextView
    private lateinit var btnLang: ImageButton
    private lateinit var btnTheme: Button
    private lateinit var btnAbout: Button
    private lateinit var searchInput: EditText
    private lateinit var checkShowSystem: CheckBox
    private lateinit var statusText: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: AppListAdapter

    private var activeFuture: Future<*>? = null
    private var allInstalledApps: List<AppItem> = emptyList()
    private var isLoadingApps = false
    private var currentQuery = ""
    private var currentMode = TrackingMode.SCREEN_TIME
    private var showSystemApps = false

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = ThemeManager.applyBaseTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_list)

        currentMode = TrackingMode.fromKey(intent.getStringExtra(EXTRA_MODE))
        showSystemApps = PrefsHelper.getShowSystemApps(this)

        rootContainer = findViewById(R.id.appListRoot)
        topBar = findViewById(R.id.appListTopBar)
        btnBack = findViewById(R.id.btnAppListBack)
        titleText = findViewById(R.id.appListTitle)
        btnLang = findViewById(R.id.btnAppListLang)
        btnTheme = findViewById(R.id.btnAppListTheme)
        btnAbout = findViewById(R.id.btnAppListAbout)
        searchInput = findViewById(R.id.searchAppsInput)
        checkShowSystem = findViewById(R.id.checkShowSystemApps)
        statusText = findViewById(R.id.appsStatusText)
        listView = findViewById(R.id.appsListView)

        titleText.text = if (currentMode == TrackingMode.SCREEN_TIME) {
            getString(R.string.section_custom_st_title)
        } else {
            getString(R.string.section_custom_data_title)
        }

        applyThemeColors()
        ThemeManager.applySystemBars(this, palette)
        ThemeManager.applyEdgeToEdgeInsets(rootContainer)

        checkShowSystem.isChecked = showSystemApps

        adapter = AppListAdapter(
            context = this,
            palette = palette,
            onTogglePin = { item ->
                PrefsHelper.togglePinned(this, item.packageName)
                SafeStateManager.commitLkgUiState(this, palette.mode, "AppListActivity")
                refreshAppsMetadataFromPrefs()
            },
            onSelectApp = { item ->
                val intent = Intent(this, AppDetailActivity::class.java).apply {
                    putExtra(AppDetailActivity.EXTRA_PACKAGE_NAME, item.packageName)
                    putExtra(AppDetailActivity.EXTRA_APP_NAME, item.appName)
                    putExtra(AppDetailActivity.EXTRA_APP_UID, item.uid)
                    putExtra(AppDetailActivity.EXTRA_MODE, currentMode.key)
                }
                SafeGuards.safeStartActivity(this, intent)
            }
        )
        listView.adapter = adapter

        btnBack.setOnClickListener { finish() }
        btnLang.setOnClickListener { LocaleHelper.showLanguageDialog(this) }
        btnTheme.setOnClickListener { ThemeManager.showThemeSelectorDialog(this) }
        btnAbout.setOnClickListener {
            SafeGuards.safeStartActivity(this, Intent(this, AboutActivity::class.java))
        }

        checkShowSystem.setOnCheckedChangeListener { _, isChecked ->
            showSystemApps = isChecked
            PrefsHelper.setShowSystemApps(this, isChecked)
            renderFilteredList()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                renderFilteredList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    override fun onResume() {
        super.onResume()
        if (allInstalledApps.isEmpty() && !isLoadingApps) {
            loadInstalledAppsAsync()
        } else {
            refreshAppsMetadataFromPrefs()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            activeFuture?.cancel(true)
        } catch (_: Throwable) {
            // Safe no-op.
        }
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

        searchInput.background = ThemeManager.flatBox(this, palette.surface, palette.border, palette.borderWidthDp, 6f)
        searchInput.setTextColor(palette.textPrimary)
        searchInput.setHintTextColor(palette.textMuted)
        checkShowSystem.setTextColor(palette.textPrimary)
        statusText.setTextColor(palette.textMuted)
    }

    private fun loadInstalledAppsAsync() {
        isLoadingApps = true
        statusText.visibility = View.VISIBLE
        statusText.text = getString(R.string.loading_apps)
        activeFuture?.cancel(true)

        activeFuture = SafeExecutor.executeWithTimeout(
            timeoutMs = SafeExecutor.DEFAULT_TIMEOUT_MS,
            activity = this,
            task = {
                val appContext = applicationContext
                val pm = appContext.packageManager
                val installed = pm.getInstalledApplications(0)
                val pinnedSet = PrefsHelper.getPinnedPackages(appContext)
                val seen = HashSet<String>()
                val list = ArrayList<AppItem>(installed.size)

                for (appInfo in installed) {
                    if (Thread.currentThread().isInterrupted) break
                    val pkg = appInfo.packageName ?: continue
                    if (!seen.add(pkg)) continue
                    val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    val label = try {
                        pm.getApplicationLabel(appInfo).toString().trim().ifEmpty { pkg }
                    } catch (_: Throwable) {
                        pkg
                    }
                    list.add(
                        AppItem(pkg, label, appInfo.uid, isSystem, pinnedSet.contains(pkg), PrefsHelper.getResetTime(appContext, pkg))
                    )
                }

                list.sortedWith(
                    compareByDescending<AppItem> { it.isPinned }.thenBy { it.appName.lowercase(Locale.US) }
                )
            },
            onSuccess = { sorted ->
                isLoadingApps = false
                allInstalledApps = sorted
                renderFilteredList()
            },
            onRollbackFallback = {
                isLoadingApps = false
                renderFilteredList()
            }
        )
    }

    private fun refreshAppsMetadataFromPrefs() {
        if (allInstalledApps.isEmpty()) return
        val pinnedSet = PrefsHelper.getPinnedPackages(this)
        allInstalledApps = allInstalledApps.map {
            it.copy(isPinned = pinnedSet.contains(it.packageName), savedResetTime = PrefsHelper.getResetTime(this, it.packageName))
        }.sortedWith(
            compareByDescending<AppItem> { it.isPinned }.thenBy { it.appName.lowercase(Locale.US) }
        )
        renderFilteredList()
    }

    private fun renderFilteredList() {
        val q = currentQuery.lowercase(Locale.US)
        val filtered = allInstalledApps.filter { app ->
            val sysOk = showSystemApps || !app.isSystemApp
            val searchOk = q.isEmpty() || app.appName.lowercase(Locale.US).contains(q) || app.packageName.lowercase(Locale.US).contains(q)
            sysOk && searchOk
        }
        adapter.submitList(filtered)
        if (filtered.isEmpty() && !isLoadingApps) {
            statusText.visibility = View.VISIBLE
            statusText.text = if (q.isEmpty()) getString(R.string.no_apps_found) else getString(R.string.no_search_matches)
        } else {
            statusText.visibility = View.GONE
        }
    }
}
