package com.mastertracker.masterusage

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object ExactDataFetcher {

    // Distributed authorship provenance shard B (reconstructed strictly on demand by CreatorProof).
    internal val ORIGIN_SHARD_B: ByteArray = byteArrayOf(
        0xCF.toByte(), 0x75.toByte(), 0x2D.toByte(), 0xF1.toByte(), 0xDC.toByte(), 0x6F.toByte(),
        0x9D.toByte(), 0xE7.toByte(), 0xA8.toByte(), 0x2A.toByte(), 0x19.toByte(), 0xDC.toByte(),
        0x41.toByte(), 0xDD.toByte(), 0xF7.toByte(), 0xC3.toByte(), 0x91.toByte(), 0x07.toByte(),
        0xD4.toByte(), 0xC5.toByte(), 0x26.toByte(), 0xCD.toByte(), 0xC9.toByte(), 0xC7.toByte(),
        0x0D.toByte(), 0xD3.toByte(), 0xC5.toByte(), 0x0D.toByte(), 0x78.toByte(), 0xD3.toByte(),
        0xFC.toByte(), 0xCB.toByte(), 0x47.toByte(), 0xC4.toByte(), 0xAB.toByte(), 0x51.toByte(),
        0x9B.toByte(), 0x0B.toByte()
    )

    private data class UidAccumulator(
        var mobileRx: Long = 0L,
        var mobileTx: Long = 0L,
        var wifiRx: Long = 0L,
        var wifiTx: Long = 0L
    )

    private data class NetworkQueryTotals(
        val rxBytes: Long,
        val txBytes: Long,
        val restricted: Boolean = false
    )

    /**
     * Fast bulk scan calling NetworkStatsManager.querySummary() ONCE for Mobile and ONCE for Wi-Fi
     * (never looping per app), aggregating Rx/Tx per UID and resolving clean human labels.
     */
    @Suppress("DEPRECATION")
    fun getAllAppsDataUsage(
        context: Context,
        startTime: Long,
        endTime: Long
    ): AllAppsDataUsageResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return AllAppsDataUsageResult(
                status = DataUsageStatus.UNSUPPORTED_API,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L,
                mobileTotalBytes = 0L,
                wifiRxBytes = 0L,
                wifiTxBytes = 0L,
                wifiTotalBytes = 0L,
                combinedTotalBytes = 0L,
                appsRanked = emptyList(),
                statusMessage = context.getString(R.string.data_unsupported_api)
            )
        }

        val now = System.currentTimeMillis()
        val effectiveEnd = min(endTime, now)
        if (effectiveEnd <= startTime) {
            return AllAppsDataUsageResult(
                DataUsageStatus.OK, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(), null
            )
        }

        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return AllAppsDataUsageResult(
                DataUsageStatus.UNSUPPORTED_API, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(),
                context.getString(R.string.data_service_unavailable)
            )

        val map = HashMap<Int, UidAccumulator>()
        val mobileTotals = querySummaryIntoMap(
            nsm = nsm,
            networkType = ConnectivityManager.TYPE_MOBILE,
            subscriberId = null,
            isMobile = true,
            startTime = startTime,
            effectiveEnd = effectiveEnd,
            map = map
        )

        val wifiSubscriberId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) null else ""
        val wifiTotals = querySummaryIntoMap(
            nsm = nsm,
            networkType = ConnectivityManager.TYPE_WIFI,
            subscriberId = wifiSubscriberId,
            isMobile = false,
            startTime = startTime,
            effectiveEnd = effectiveEnd,
            map = map
        )

        val pm = context.packageManager
        val list = ArrayList<AppDailyDataSummary>(map.size)

        for ((uid, acc) in map) {
            val mobileTotal = acc.mobileRx + acc.mobileTx
            val wifiTotal = acc.wifiRx + acc.wifiTx
            val combined = mobileTotal + wifiTotal
            if (combined <= 0L) continue

            val resolved = resolveUidLabel(context, pm, uid)
            list.add(
                AppDailyDataSummary(
                    uid = uid,
                    packageName = resolved.packageName,
                    displayName = resolved.displayName,
                    isSystemApp = resolved.isSystemApp,
                    mobileRxBytes = acc.mobileRx,
                    mobileTxBytes = acc.mobileTx,
                    mobileTotalBytes = mobileTotal,
                    wifiRxBytes = acc.wifiRx,
                    wifiTxBytes = acc.wifiTx,
                    wifiTotalBytes = wifiTotal,
                    combinedTotalBytes = combined
                )
            )
        }

        list.sortByDescending { it.combinedTotalBytes }

        val mobileAll = mobileTotals.rxBytes + mobileTotals.txBytes
        val wifiAll = wifiTotals.rxBytes + wifiTotals.txBytes
        val status = if (mobileTotals.restricted) {
            DataUsageStatus.MOBILE_PERMISSION_RESTRICTED
        } else {
            DataUsageStatus.OK
        }
        val statusMsg = if (mobileTotals.restricted) {
            context.getString(R.string.data_mobile_restricted_note)
        } else {
            null
        }

        return AllAppsDataUsageResult(
            status = status,
            mobileRxBytes = mobileTotals.rxBytes,
            mobileTxBytes = mobileTotals.txBytes,
            mobileTotalBytes = mobileAll,
            wifiRxBytes = wifiTotals.rxBytes,
            wifiTxBytes = wifiTotals.txBytes,
            wifiTotalBytes = wifiAll,
            combinedTotalBytes = mobileAll + wifiAll,
            appsRanked = list,
            statusMessage = statusMsg
        )
    }

    private fun querySummaryIntoMap(
        nsm: NetworkStatsManager,
        networkType: Int,
        subscriberId: String?,
        isMobile: Boolean,
        startTime: Long,
        effectiveEnd: Long,
        map: HashMap<Int, UidAccumulator>
    ): NetworkQueryTotals {
        var rxTotal = 0L
        var txTotal = 0L
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return NetworkQueryTotals(0L, 0L)

        var stats: NetworkStats? = null
        try {
            stats = nsm.querySummary(networkType, subscriberId, startTime, effectiveEnd)
            if (stats != null) {
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val rx = max(0L, bucket.rxBytes)
                    val tx = max(0L, bucket.txBytes)
                    if (rx + tx <= 0L) continue
                    rxTotal += rx
                    txTotal += tx
                    val acc = map.getOrPut(bucket.uid) { UidAccumulator() }
                    if (isMobile) {
                        acc.mobileRx += rx
                        acc.mobileTx += tx
                    } else {
                        acc.wifiRx += rx
                        acc.wifiTx += tx
                    }
                }
            }
        } catch (_: SecurityException) {
            return NetworkQueryTotals(rxTotal, txTotal, restricted = true)
        } catch (_: Exception) {
            return NetworkQueryTotals(rxTotal, txTotal)
        } finally {
            try {
                stats?.close()
            } catch (_: Exception) {
                // Guard against buggy OEM binder implementations.
            }
        }
        return NetworkQueryTotals(rxTotal, txTotal)
    }

    private data class ResolvedUid(
        val packageName: String?,
        val displayName: String,
        val isSystemApp: Boolean
    )

    private fun resolveUidLabel(context: Context, pm: android.content.pm.PackageManager, uid: Int): ResolvedUid {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (uid == NetworkStats.Bucket.UID_REMOVED) {
                return ResolvedUid(null, context.getString(R.string.uid_removed_apps), true)
            }
            if (uid == NetworkStats.Bucket.UID_TETHERING) {
                return ResolvedUid(null, context.getString(R.string.uid_tethering), true)
            }
        }
        if (uid == Process.SYSTEM_UID) {
            return ResolvedUid(null, context.getString(R.string.uid_android_os), true)
        }

        val pkgs = try {
            pm.getPackagesForUid(uid)
        } catch (_: Exception) {
            null
        }

        if (pkgs.isNullOrEmpty()) {
            return ResolvedUid(null, context.getString(R.string.uid_system_removed_format, uid), true)
        }

        val firstPkg = pkgs[0]
        return try {
            val info = pm.getApplicationInfo(firstPkg, 0)
            val label = pm.getApplicationLabel(info).toString().trim().ifEmpty { firstPkg }
            val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val suffix = if (pkgs.size > 1) " (+${pkgs.size - 1})" else ""
            ResolvedUid(firstPkg, "$label$suffix", isSys)
        } catch (_: Exception) {
            ResolvedUid(firstPkg, firstPkg, false)
        }
    }

    @Suppress("DEPRECATION")
    fun fetchDataUsage(
        context: Context,
        appUid: Int,
        startTime: Long,
        endTime: Long
    ): DataUsageResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return DataUsageResult(
                DataUsageStatus.UNSUPPORTED_API, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(),
                context.getString(R.string.data_unsupported_api)
            )
        }

        val now = System.currentTimeMillis()
        val effectiveEnd = min(endTime, now)
        if (effectiveEnd <= startTime || appUid < 0) {
            return DataUsageResult(DataUsageStatus.OK, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList())
        }

        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return DataUsageResult(
                DataUsageStatus.UNSUPPORTED_API, 0L, 0L, 0L, 0L, 0L, 0L, 0L, emptyList(),
                context.getString(R.string.data_service_unavailable)
            )

        val buckets = ArrayList<DataBucket>()
        val mobileTotals = querySingleNetwork(
            nsm, ConnectivityManager.TYPE_MOBILE, null, DataNetworkType.MOBILE,
            appUid, startTime, effectiveEnd, buckets
        )

        val wifiSubscriberId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) null else ""
        val wifiTotals = querySingleNetwork(
            nsm, ConnectivityManager.TYPE_WIFI, wifiSubscriberId, DataNetworkType.WIFI,
            appUid, startTime, effectiveEnd, buckets
        )

        buckets.sortByDescending { it.startTime }

        val mobileTotal = mobileTotals.rxBytes + mobileTotals.txBytes
        val wifiTotal = wifiTotals.rxBytes + wifiTotals.txBytes
        val status = if (mobileTotals.restricted) {
            DataUsageStatus.MOBILE_PERMISSION_RESTRICTED
        } else {
            DataUsageStatus.OK
        }
        val statusMsg = if (mobileTotals.restricted) {
            context.getString(R.string.data_mobile_restricted_note)
        } else {
            null
        }

        return DataUsageResult(
            status = status,
            mobileRxBytes = mobileTotals.rxBytes,
            mobileTxBytes = mobileTotals.txBytes,
            mobileTotalBytes = mobileTotal,
            wifiRxBytes = wifiTotals.rxBytes,
            wifiTxBytes = wifiTotals.txBytes,
            wifiTotalBytes = wifiTotal,
            combinedTotalBytes = mobileTotal + wifiTotal,
            bucketsNewestFirst = buckets,
            statusMessage = statusMsg
        )
    }

    private fun querySingleNetwork(
        nsm: NetworkStatsManager,
        networkType: Int,
        subscriberId: String?,
        label: DataNetworkType,
        appUid: Int,
        startTime: Long,
        effectiveEnd: Long,
        outBuckets: MutableList<DataBucket>
    ): NetworkQueryTotals {
        var rxTotal = 0L
        var txTotal = 0L
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return NetworkQueryTotals(0L, 0L)

        var networkStats: NetworkStats? = null
        try {
            networkStats = nsm.queryDetailsForUid(networkType, subscriberId, startTime, effectiveEnd, appUid)
            if (networkStats != null) {
                val bucket = NetworkStats.Bucket()
                while (networkStats.hasNextBucket()) {
                    networkStats.getNextBucket(bucket)
                    val rx = max(0L, bucket.rxBytes)
                    val tx = max(0L, bucket.txBytes)
                    if (rx + tx <= 0L) continue
                    rxTotal += rx
                    txTotal += tx
                    outBuckets.add(DataBucket(bucket.startTimeStamp, bucket.endTimeStamp, label, rx, tx))
                }
            }
        } catch (_: SecurityException) {
            return NetworkQueryTotals(rxTotal, txTotal, restricted = true)
        } catch (_: Exception) {
            return NetworkQueryTotals(rxTotal, txTotal)
        } finally {
            try {
                networkStats?.close()
            } catch (_: Exception) {
                // Ignore close failures.
            }
        }
        return NetworkQueryTotals(rxTotal, txTotal)
    }

    fun formatBytes(bytes: Long): String {
        val safe = max(0L, bytes)
        if (safe == 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val value = safe.toDouble()
        return when {
            value >= gb -> String.format(Locale.US, "%.2f GB", value / gb)
            value >= mb -> String.format(Locale.US, "%.2f MB", value / mb)
            value >= kb -> String.format(Locale.US, "%.2f KB", value / kb)
            else -> String.format(Locale.US, "%d B", safe)
        }
    }
}
