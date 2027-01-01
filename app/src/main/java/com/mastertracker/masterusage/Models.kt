package com.mastertracker.masterusage

enum class ThemeMode(val key: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SUNLIGHT("sunlight", "Sunlight"),
    OLIVE("olive", "Olive");

    companion object {
        fun fromKey(raw: String?): ThemeMode {
            return values().firstOrNull { it.key == raw } ?: LIGHT
        }
    }
}

enum class TrackingMode(val key: String) {
    SCREEN_TIME("SCREEN_TIME"),
    DATA_USAGE("DATA_USAGE");

    companion object {
        fun fromKey(raw: String?): TrackingMode {
            return values().firstOrNull { it.key == raw } ?: SCREEN_TIME
        }
    }
}

enum class DataNetworkType(val label: String) {
    MOBILE("Mobile"),
    WIFI("Wi-Fi")
}

enum class DataNetworkFilter {
    ALL,
    MOBILE,
    WIFI
}

enum class DataUsageStatus {
    OK,
    UNSUPPORTED_API,
    MOBILE_PERMISSION_RESTRICTED
}

data class ResetTime(
    val hour: Int,
    val minute: Int
)

data class AppItem(
    val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val isPinned: Boolean,
    val savedResetTime: ResetTime?
)

data class UsageSession(
    val startTime: Long,
    val endTime: Long,
    val durationMs: Long
)

data class UsageResult(
    val totalDurationMs: Long,
    val sessionsNewestFirst: List<UsageSession>,
    val isOlderThanSevenDays: Boolean
)

data class AppDailyUsageSummary(
    val packageName: String,
    val appName: String,
    val totalDurationMs: Long,
    val sessionCount: Int,
    val sharePercent: Float
)

data class AllAppsUsageResult(
    val totalDeviceDurationMs: Long,
    val totalAppsUsed: Int,
    val totalSessionCount: Int,
    val isOlderThanSevenDays: Boolean,
    val appsRanked: List<AppDailyUsageSummary>
)

data class DataBucket(
    val startTime: Long,
    val endTime: Long,
    val networkType: DataNetworkType,
    val rxBytes: Long,
    val txBytes: Long
) {
    val totalBytes: Long get() = rxBytes + txBytes
}

data class DataUsageResult(
    val status: DataUsageStatus,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long,
    val mobileTotalBytes: Long,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val wifiTotalBytes: Long,
    val combinedTotalBytes: Long,
    val bucketsNewestFirst: List<DataBucket>,
    val statusMessage: String? = null
)

data class AppDailyDataSummary(
    val uid: Int,
    val packageName: String?,
    val displayName: String,
    val isSystemApp: Boolean,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long,
    val mobileTotalBytes: Long,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val wifiTotalBytes: Long,
    val combinedTotalBytes: Long
)

data class AllAppsDataUsageResult(
    val status: DataUsageStatus,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long,
    val mobileTotalBytes: Long,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val wifiTotalBytes: Long,
    val combinedTotalBytes: Long,
    val appsRanked: List<AppDailyDataSummary>,
    val statusMessage: String? = null
)
