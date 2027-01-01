package com.mastertracker.masterusage

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class AppListAdapter(
    private val context: Context,
    private val palette: ThemePalette,
    private val onTogglePin: (AppItem) -> Unit,
    private val onSelectApp: (AppItem) -> Unit
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var items: List<AppItem> = emptyList()

    fun submitList(newItems: List<AppItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): AppItem = items[position]
    override fun getItemId(position: Int): Long = items[position].packageName.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_app, parent, false)
            holder = Holder(
                view.findViewById(R.id.appRowRoot),
                view.findViewById(R.id.appIcon),
                view.findViewById(R.id.appName),
                view.findViewById(R.id.appPackage),
                view.findViewById(R.id.appResetBadge),
                view.findViewById(R.id.btnTogglePin)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = convertView.tag as Holder
        }

        val item = items[position]
        holder.root.background = ThemeManager.flatBox(context, palette.surface, palette.border, palette.borderWidthDp, 6f)
        holder.name.text = if (item.isSystemApp) context.getString(R.string.app_name_system_suffix, item.appName) else item.appName
        holder.name.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(holder.name, palette, emphasize = true)

        holder.pkg.text = context.getString(R.string.package_uid_format, item.packageName, item.uid)
        holder.pkg.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(holder.pkg, palette)

        if (item.savedResetTime != null) {
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = context.getString(R.string.reset_badge_format, ExactUsageFetcher.formatResetTime(item.savedResetTime))
            holder.badge.setTextColor(palette.badgeText)
            holder.badge.background = ThemeManager.flatBox(context, palette.badgeBg, palette.border, if (palette.mode == ThemeMode.SUNLIGHT) 1f else 0f, 4f)
            ThemeManager.styleTextWeight(holder.badge, palette, emphasize = true)
        } else {
            holder.badge.visibility = View.GONE
        }

        holder.pinBtn.text = if (item.isPinned) context.getString(R.string.pinned_label) else context.getString(R.string.pin_label)
        if (item.isPinned) ThemeManager.stylePrimaryButton(holder.pinBtn, palette) else ThemeManager.styleSecondaryButton(holder.pinBtn, palette)

        IconLoader.loadIcon(context, item.packageName, holder.icon)
        holder.pinBtn.setOnClickListener { onTogglePin(item) }
        holder.root.setOnClickListener { onSelectApp(item) }
        return view
    }

    private class Holder(
        val root: View,
        val icon: ImageView,
        val name: TextView,
        val pkg: TextView,
        val badge: TextView,
        val pinBtn: Button
    )
}

class DailyScreenTimeAdapter(
    private val context: Context,
    private val palette: ThemePalette,
    private val onSelectApp: (AppDailyUsageSummary) -> Unit
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var items: List<AppDailyUsageSummary> = emptyList()
    private var maxDurationMs = 1L

    fun submitList(newItems: List<AppDailyUsageSummary>) {
        items = newItems
        maxDurationMs = newItems.maxOfOrNull { it.totalDurationMs }?.coerceAtLeast(1L) ?: 1L
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): AppDailyUsageSummary = items[position]
    override fun getItemId(position: Int): Long = items[position].packageName.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_daily_usage, parent, false)
            holder = Holder(
                view.findViewById(R.id.dailyUsageRowRoot),
                view.findViewById(R.id.dailyUsageIcon),
                view.findViewById(R.id.dailyUsageName),
                view.findViewById(R.id.dailyUsageDuration),
                view.findViewById(R.id.dailyUsageMeta),
                view.findViewById(R.id.dailyUsageBarTrack),
                view.findViewById(R.id.dailyUsageBarFill),
                view.findViewById(R.id.dailyUsageBarEmpty)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = convertView.tag as Holder
        }

        val item = items[position]
        holder.root.background = ThemeManager.flatBox(context, palette.surface, palette.border, palette.borderWidthDp, 6f)
        holder.name.text = item.appName
        holder.name.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(holder.name, palette, emphasize = true)

        holder.duration.text = ExactUsageFetcher.formatDurationExact(item.totalDurationMs)
        holder.duration.setTextColor(palette.accent)
        ThemeManager.styleTextWeight(holder.duration, palette, emphasize = true)

        val word = if (item.sessionCount == 1) {
            context.getString(R.string.session_singular)
        } else {
            context.getString(R.string.session_plural)
        }
        holder.meta.text = context.getString(R.string.session_share_meta_format, item.sessionCount, word, item.sharePercent)
        holder.meta.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(holder.meta, palette)

        val ratio = (item.totalDurationMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0.02f, 1f)
        holder.barTrack.setBackgroundColor(palette.surfaceAlt)
        holder.barFill.setBackgroundColor(palette.accent)
        (holder.barFill.layoutParams as LinearLayout.LayoutParams).weight = ratio
        (holder.barEmpty.layoutParams as LinearLayout.LayoutParams).weight = (1f - ratio).coerceAtLeast(0f)
        holder.barFill.requestLayout()

        IconLoader.loadIcon(context, item.packageName, holder.icon)
        holder.root.setOnClickListener { onSelectApp(item) }
        return view
    }

    private class Holder(
        val root: View,
        val icon: ImageView,
        val name: TextView,
        val duration: TextView,
        val meta: TextView,
        val barTrack: View,
        val barFill: View,
        val barEmpty: View
    )
}

class DailyDataUsageAdapter(
    private val context: Context,
    private val palette: ThemePalette,
    private val onSelectApp: (AppDailyDataSummary) -> Unit
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var items: List<AppDailyDataSummary> = emptyList()
    private var filter = DataNetworkFilter.ALL
    private var maxBytes = 1L

    fun submitList(newItems: List<AppDailyDataSummary>, activeFilter: DataNetworkFilter) {
        items = newItems
        filter = activeFilter
        maxBytes = newItems.maxOfOrNull { bytesForFilter(it) }?.coerceAtLeast(1L) ?: 1L
        notifyDataSetChanged()
    }

    private fun bytesForFilter(item: AppDailyDataSummary): Long {
        return when (filter) {
            DataNetworkFilter.ALL -> item.combinedTotalBytes
            DataNetworkFilter.MOBILE -> item.mobileTotalBytes
            DataNetworkFilter.WIFI -> item.wifiTotalBytes
        }
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): AppDailyDataSummary = items[position]
    override fun getItemId(position: Int): Long = items[position].uid.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_daily_data, parent, false)
            holder = Holder(
                view.findViewById(R.id.dailyDataRowRoot),
                view.findViewById(R.id.dailyDataIcon),
                view.findViewById(R.id.dailyDataName),
                view.findViewById(R.id.dailyDataTotal),
                view.findViewById(R.id.dailyDataBreakdown),
                view.findViewById(R.id.dailyDataBarTrack),
                view.findViewById(R.id.dailyDataBarFill),
                view.findViewById(R.id.dailyDataBarEmpty)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = convertView.tag as Holder
        }

        val item = items[position]
        val activeTotal = bytesForFilter(item)
        val rx = when (filter) {
            DataNetworkFilter.ALL -> item.mobileRxBytes + item.wifiRxBytes
            DataNetworkFilter.MOBILE -> item.mobileRxBytes
            DataNetworkFilter.WIFI -> item.wifiRxBytes
        }
        val tx = when (filter) {
            DataNetworkFilter.ALL -> item.mobileTxBytes + item.wifiTxBytes
            DataNetworkFilter.MOBILE -> item.mobileTxBytes
            DataNetworkFilter.WIFI -> item.wifiTxBytes
        }

        holder.root.background = ThemeManager.flatBox(context, palette.surface, palette.border, palette.borderWidthDp, 6f)
        holder.name.text = if (item.isSystemApp && item.packageName != null) {
            context.getString(R.string.app_name_system_suffix, item.displayName)
        } else {
            item.displayName
        }
        holder.name.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(holder.name, palette, emphasize = true)

        holder.total.text = ExactDataFetcher.formatBytes(activeTotal)
        holder.total.setTextColor(palette.accent)
        ThemeManager.styleTextWeight(holder.total, palette, emphasize = true)

        holder.breakdown.text = context.getString(
            R.string.bucket_rx_tx_format,
            ExactDataFetcher.formatBytes(rx),
            ExactDataFetcher.formatBytes(tx)
        )
        holder.breakdown.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(holder.breakdown, palette)

        val ratio = (activeTotal.toFloat() / maxBytes.toFloat()).coerceIn(0.02f, 1f)
        holder.barTrack.setBackgroundColor(palette.surfaceAlt)
        holder.barFill.setBackgroundColor(palette.accent)
        (holder.barFill.layoutParams as LinearLayout.LayoutParams).weight = ratio
        (holder.barEmpty.layoutParams as LinearLayout.LayoutParams).weight = (1f - ratio).coerceAtLeast(0f)
        holder.barFill.requestLayout()

        if (item.packageName != null) {
            IconLoader.loadIcon(context, item.packageName, holder.icon)
            holder.root.setOnClickListener { onSelectApp(item) }
        } else {
            holder.icon.setImageDrawable(null)
            holder.root.setOnClickListener(null)
        }
        return view
    }

    private class Holder(
        val root: View,
        val icon: ImageView,
        val name: TextView,
        val total: TextView,
        val breakdown: TextView,
        val barTrack: View,
        val barFill: View,
        val barEmpty: View
    )
}

class SessionListAdapter(
    private val context: Context,
    private val palette: ThemePalette
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var sessions: List<UsageSession> = emptyList()

    fun submitList(newSessions: List<UsageSession>) {
        sessions = newSessions
        notifyDataSetChanged()
    }

    override fun getCount(): Int = sessions.size
    override fun getItem(position: Int): UsageSession = sessions[position]
    override fun getItemId(position: Int): Long = sessions[position].startTime

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_session, parent, false)
            holder = Holder(
                view.findViewById(R.id.sessionRowRoot),
                view.findViewById(R.id.sessionRangeText),
                view.findViewById(R.id.sessionDurationText)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = convertView.tag as Holder
        }

        val session = sessions[position]
        holder.root.background = ThemeManager.flatBox(context, palette.surface, palette.border, palette.borderWidthDp, 4f)
        holder.range.text = ExactUsageFetcher.formatSessionRange(session.startTime, session.endTime)
        holder.range.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(holder.range, palette)
        holder.duration.text = ExactUsageFetcher.formatDurationCompact(session.durationMs)
        holder.duration.setTextColor(palette.accent)
        ThemeManager.styleTextWeight(holder.duration, palette, emphasize = true)
        return view
    }

    private class Holder(val root: View, val range: TextView, val duration: TextView)
}

class DataBucketListAdapter(
    private val context: Context,
    private val palette: ThemePalette
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var buckets: List<DataBucket> = emptyList()

    fun submitList(newBuckets: List<DataBucket>) {
        buckets = newBuckets
        notifyDataSetChanged()
    }

    override fun getCount(): Int = buckets.size
    override fun getItem(position: Int): DataBucket = buckets[position]
    override fun getItemId(position: Int): Long = buckets[position].startTime * 31L + buckets[position].networkType.ordinal

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_data_bucket, parent, false)
            holder = Holder(
                view.findViewById(R.id.bucketRowRoot),
                view.findViewById(R.id.bucketRangeText),
                view.findViewById(R.id.bucketNetworkText),
                view.findViewById(R.id.bucketBytesText),
                view.findViewById(R.id.bucketTotalText)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = convertView.tag as Holder
        }

        val bucket = buckets[position]
        holder.root.background = ThemeManager.flatBox(context, palette.surface, palette.border, palette.borderWidthDp, 4f)
        holder.range.text = ExactUsageFetcher.formatBucketRangeShort(bucket.startTime, bucket.endTime)
        holder.range.setTextColor(palette.textPrimary)
        ThemeManager.styleTextWeight(holder.range, palette)
        holder.network.text = if (bucket.networkType == DataNetworkType.MOBILE) {
            context.getString(R.string.net_label_mobile)
        } else {
            context.getString(R.string.net_label_wifi)
        }
        holder.network.setTextColor(palette.badgeText)
        holder.network.background = ThemeManager.flatBox(context, palette.badgeBg, palette.border, if (palette.mode == ThemeMode.SUNLIGHT) 1f else 0f, 4f)
        ThemeManager.styleTextWeight(holder.network, palette, emphasize = true)
        holder.bytes.text = context.getString(R.string.bucket_rx_tx_format, ExactDataFetcher.formatBytes(bucket.rxBytes), ExactDataFetcher.formatBytes(bucket.txBytes))
        holder.bytes.setTextColor(palette.textMuted)
        ThemeManager.styleTextWeight(holder.bytes, palette)
        holder.total.text = ExactDataFetcher.formatBytes(bucket.totalBytes)
        holder.total.setTextColor(palette.accent)
        ThemeManager.styleTextWeight(holder.total, palette, emphasize = true)
        return view
    }

    private class Holder(
        val root: View,
        val range: TextView,
        val network: TextView,
        val bytes: TextView,
        val total: TextView
    )
}
