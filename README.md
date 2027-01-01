# Master Usage Tracker (Native Android)

Created by **Masiha Master** · [Official Website](https://masiha-master.vercel.app) · [GitHub Repo](https://github.com/masiha0369/Master-Usage) · [More Tools](https://github.com/masiha0369)

4-module, 100% offline native Android utility combining **Midnight-to-Midnight Daily Overviews** with **Per-App Custom Reset Trackers** for both Screen Time (`UsageStatsManager`) and Internet Data Usage (`NetworkStatsManager`). Written in pure Kotlin with **zero external dependencies**.

- **Package / applicationId:** `com.mastertracker.masterusage`
- **SDK Support:** `minSdk = 21` (Android 5.0 Lollipop) to `compileSdk / targetSdk = 35` (Android 15+)
- **Toolchain:** AGP `8.7.2`, Kotlin `2.0.21`, Gradle `8.9`, JDK 17
- **Permissions:** `PACKAGE_USAGE_STATS`, `ACCESS_NETWORK_STATE`, `QUERY_ALL_PACKAGES` (no `INTERNET`, no `READ_PHONE_STATE`, no persistent `Service`, no `BroadcastReceiver`, no `WorkManager`)
- **Reliability Modules:** `LogBoundsManager.kt` + `LogRescanJobService.kt` (native `JobScheduler` 3-day auto-rescan with on-open OEM fallback), `SafeStateManager.kt` (Git-style LKG rollback + 8s `SafeExecutor` timeout guard), and `ExactUsageApp.kt` (global crash-loop breaker)
- **Languages (100% Offline):** 12 bundled native `strings.xml` locales (`en`, `hi`, `es`, `ar` RTL, `pt`, `in`/`id`, `fr`, `ru`, `de`, `bn`, `ja`, `zh-rCN`) + `System Default` + Android 13+ `locales_config.xml` per-app language sync + native `Intent.ACTION_TRANSLATE` device translator bridge
- **Themes:** Light, Dark, Sunlight (ultra high-contrast outdoor mode), Olive (persisted in `SharedPreferences`)
- **About & Verification:** Tap the `Info` button in the top bar (right after Language and Theme) for creator credits, links, share action, **Auto-Rescan Logs Every 3 Days** toggle, and optional support/donate buttons. Tap the Version line **7 times within 3 seconds** to open the **Original Build Verification** dialog (decoded live from distributed XOR shards + SHA-256 signing certificate check).

## Four Modules

1. **Daily Screen Time (12:00 AM Standard):** Single-pass `ExactUsageFetcher.getAllAppsUsage()` ranked list with flat XML percentage bars, day arrows, date picker locked to `earliestUsageMillis`, partial-day start tag, and tap-to-detail pre-fill.
2. **Daily Data Usage (12:00 AM Standard):** Bulk `ExactDataFetcher.getAllAppsDataUsage()` via single `querySummary()` per network type, `All / Mobile / Wi-Fi` filters, `Show System Apps` toggle, presets capped to `earliestDataMillis`, and grouped special UIDs (Android OS / Removed Apps / Hotspot & Tethering).
3. **Custom App Usage:** Per-app custom daily reset time (e.g., 1:00 PM / 5:30 AM) + arbitrary From/To Date & Time range clamped strictly to device log bounds.
4. **Custom Data Usage:** Per-app custom daily reset time + arbitrary From/To Date & Time range for Mobile & Wi-Fi Rx/Tx buckets clamped strictly to device log bounds.

## Optional Release Keystore Pinning

Before publishing a signed release APK, tap the Version text 7 times on the About screen to copy your APK's **SHA-256 signing certificate fingerprint**, then paste it into `CreatorProof.OFFICIAL_CERT_SHA256`.

## Build Commands & GitHub Actions

This ZIP includes `.github/workflows/build-apk.yml` which automatically builds the APK on JDK 17 with Gradle 8.9 and uploads it as a downloadable GitHub artifact.

```bash
# Debug APK
gradle assembleDebug

# Minified & resource-shrunk release APK
gradle assembleRelease
```
