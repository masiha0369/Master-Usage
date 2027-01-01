package com.mastertracker.masterusage

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest
import java.util.Locale

data class DecodedProvenance(
    val creatorName: String,
    val originalPackageId: String,
    val githubRepoUrl: String,
    val creationTag: String
)

data class BuildVerificationReport(
    val provenance: DecodedProvenance,
    val currentPackageId: String,
    val currentCertSha256: String,
    val packageMatches: Boolean,
    val certConfigured: Boolean,
    val certMatches: Boolean,
    val isAuthentic: Boolean,
    val statusLabel: String
)

object CreatorProof {
    // Public Creator Configuration (edit Donate / UPI values before release if desired).
    const val APP_DISPLAY_NAME = "Master Usage Tracker"
    const val VERSION_NAME = "1.0.0"
    const val VERSION_CODE = 1
    const val CREATOR_NAME = "Masiha Master"
    const val WEBSITE_URL = "https://masiha-master.vercel.app"
    const val GITHUB_REPO_URL = "https://github.com/masiha0369/Master-Usage"
    const val GITHUB_PROFILE_URL = "https://github.com/masiha0369"

    // Leave blank or keep [PASTE_...] placeholder to cleanly hide Support / Donate buttons.
    const val DONATE_URL = ""
    const val UPI_ID = ""

    // Paste your release keystore SHA-256 fingerprint here (colon-separated or plain hex)
    // to strictly verify APK signing integrity. Tip: tap Version 7 times in About to copy it.
    const val OFFICIAL_CERT_SHA256 = ""

    // SHA-256 digest of the canonical provenance record (matches AndroidManifest meta-data).
    const val ORIGIN_FINGERPRINT_HEX =
        "301BCE5DFC5E9A18F8E74696311D12CC84620E91FAEEB25D769A15D8E281DD36"

    // Distributed authorship provenance shard C (paired with shards A & B in the two fetchers).
    private val ORIGIN_SHARD_C: ByteArray = byteArrayOf(
        0x9B.toByte(), 0x46.toByte(), 0x38.toByte(), 0x85.toByte(), 0x64.toByte(), 0x5A.toByte(),
        0xD3.toByte(), 0xA7.toByte(), 0xA9.toByte(), 0x67.toByte(), 0xF6.toByte(), 0x1B.toByte(),
        0x69.toByte(), 0x92.toByte(), 0xA4.toByte(), 0xF1.toByte(), 0x35.toByte(), 0x71.toByte(),
        0xDA.toByte(), 0x27.toByte(), 0x75.toByte(), 0x84.toByte(), 0xF7.toByte(), 0x45.toByte(),
        0x6D.toByte(), 0xD7.toByte(), 0xF4.toByte(), 0x4C.toByte(), 0xB8.toByte(), 0xDF.toByte(),
        0x99.toByte(), 0x13.toByte(), 0x37.toByte(), 0xC9.toByte(), 0x26.toByte(), 0x8B.toByte(),
        0xC6.toByte()
    )

    private val XOR_MASK: ByteArray = byteArrayOf(
        0x5A.toByte(), 0xA7.toByte(), 0x3C.toByte(), 0x91.toByte(),
        0xE4.toByte(), 0x2F.toByte(), 0x73.toByte(), 0xC8.toByte(),
        0x19.toByte(), 0x6E.toByte(), 0xD2.toByte(), 0x45.toByte()
    )

    fun isConfiguredUrl(raw: String): Boolean {
        val t = raw.trim()
        return t.isNotEmpty() &&
            !t.startsWith("[PASTE_") &&
            (t.startsWith("https://") || t.startsWith("http://"))
    }

    fun isConfiguredValue(raw: String): Boolean {
        val t = raw.trim()
        return t.isNotEmpty() && !t.startsWith("[PASTE_")
    }

    /**
     * Reconstructs the original creator provenance strictly at runtime from the 3 XOR-encoded
     * byte-array shards spread across ExactUsageFetcher, ExactDataFetcher, and CreatorProof.
     */
    fun decodeProvenance(): DecodedProvenance {
        val a = ExactUsageFetcher.ORIGIN_SHARD_A
        val b = ExactDataFetcher.ORIGIN_SHARD_B
        val c = ORIGIN_SHARD_C
        val combined = ByteArray(a.size + b.size + c.size)
        System.arraycopy(a, 0, combined, 0, a.size)
        System.arraycopy(b, 0, combined, a.size, b.size)
        System.arraycopy(c, 0, combined, a.size + b.size, c.size)

        val decoded = ByteArray(combined.size)
        for (i in combined.indices) {
            val raw = combined[i].toInt() and 0xFF
            val mask = XOR_MASK[i % XOR_MASK.size].toInt() and 0xFF
            val salt = (i * 17) and 0xFF
            decoded[i] = (raw xor mask xor salt).toByte()
        }

        val parts = String(decoded, Charsets.UTF_8).split("|")
        return DecodedProvenance(
            creatorName = parts.getOrElse(0) { "Unknown" },
            originalPackageId = parts.getOrElse(1) { "Unknown" },
            githubRepoUrl = parts.getOrElse(2) { "" },
            creationTag = parts.getOrElse(3) { "" }
        )
    }

    /**
     * Computes the running APK's SHA-256 signing certificate fingerprint safely on API 21–35.
     */
    @Suppress("DEPRECATION")
    fun getSigningCertSha256(context: Context): String {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val signers = if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                    else signingInfo.signingCertificateHistory
                } else null
                signers?.firstOrNull()?.toByteArray()
            } else {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                info.signatures?.firstOrNull()?.toByteArray()
            }

            if (certBytes == null || certBytes.isEmpty()) {
                "Unavailable"
            } else {
                val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
                digest.joinToString(":") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
            }
        } catch (_: Exception) {
            "Unavailable"
        }
    }

    fun verify(context: Context): BuildVerificationReport {
        val provenance = decodeProvenance()
        val currentPkg = context.packageName
        val currentCert = getSigningCertSha256(context)
        val packageMatches = currentPkg == provenance.originalPackageId

        val expectedCertNorm = OFFICIAL_CERT_SHA256.replace(":", "").trim().uppercase(Locale.US)
        val currentCertNorm = currentCert.replace(":", "").trim().uppercase(Locale.US)
        val certConfigured = expectedCertNorm.isNotEmpty()
        val certMatches = !certConfigured || (currentCertNorm == expectedCertNorm)
        val isAuthentic = packageMatches && certMatches

        val status = if (isAuthentic) {
            context.getString(R.string.verify_status_authentic)
        } else {
            context.getString(R.string.verify_status_unofficial)
        }

        return BuildVerificationReport(
            provenance = provenance,
            currentPackageId = currentPkg,
            currentCertSha256 = currentCert,
            packageMatches = packageMatches,
            certConfigured = certConfigured,
            certMatches = certMatches,
            isAuthentic = isAuthentic,
            statusLabel = status
        )
    }

    fun copyToClipboard(context: Context, label: String, text: String, toastMessage: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun showVerificationDialog(activity: Activity, palette: ThemePalette) {
        val report = verify(activity)
        val pad = ThemeManager.dpToPx(activity, 18f)
        val gap = ThemeManager.dpToPx(activity, 8f)

        val scroll = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(palette.surface)
        }

        fun addField(label: String, value: String, mono: Boolean = false) {
            val l = TextView(activity).apply {
                text = label
                textSize = 11f
                setTextColor(palette.textMuted)
                ThemeManager.styleTextWeight(this, palette, emphasize = true)
                setPadding(0, gap, 0, 2)
            }
            val v = TextView(activity).apply {
                text = value
                textSize = if (mono) 11f else 13f
                setTextColor(palette.textPrimary)
                if (mono) typeface = Typeface.MONOSPACE
                else ThemeManager.styleTextWeight(this, palette)
                setTextIsSelectable(true)
            }
            container.addView(l)
            container.addView(v)
        }

        val statusBanner = TextView(activity).apply {
            text = report.statusLabel
            textSize = 13f
            setTextColor(if (report.isAuthentic) palette.badgeText else palette.noteText)
            background = ThemeManager.flatBox(
                activity,
                if (report.isAuthentic) palette.badgeBg else palette.noteBg,
                palette.border,
                palette.borderWidthDp,
                6f
            )
            setPadding(ThemeManager.dpToPx(activity, 10f), ThemeManager.dpToPx(activity, 8f), ThemeManager.dpToPx(activity, 10f), ThemeManager.dpToPx(activity, 8f))
            ThemeManager.styleTextWeight(this, palette, emphasize = true)
        }
        container.addView(statusBanner)

        addField(activity.getString(R.string.verify_field_author), report.provenance.creatorName)
        addField(activity.getString(R.string.verify_field_repo), report.provenance.githubRepoUrl, mono = true)
        addField(activity.getString(R.string.verify_field_orig_pkg), report.provenance.originalPackageId, mono = true)
        addField(activity.getString(R.string.verify_field_curr_pkg), report.currentPackageId, mono = true)
        addField(activity.getString(R.string.verify_field_tag), report.provenance.creationTag, mono = true)
        addField(activity.getString(R.string.verify_field_cert), report.currentCertSha256, mono = true)
        if (!report.certConfigured) {
            val hint = TextView(activity).apply {
                text = activity.getString(R.string.verify_cert_unpinned_note)
                textSize = 11f
                setTextColor(palette.textMuted)
                setPadding(0, gap, 0, 0)
            }
            container.addView(hint)
        }

        scroll.addView(container)

        AlertDialog.Builder(activity)
            .setTitle(R.string.verification_dialog_title)
            .setView(scroll)
            .setPositiveButton(R.string.copy_sha256) { _, _ ->
                copyToClipboard(
                    activity,
                    "APK SHA-256",
                    report.currentCertSha256,
                    activity.getString(R.string.sha256_copied_toast)
                )
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }
}
