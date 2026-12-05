# Building

## Configured toolchain

| Component | Repository configuration |
|-----------|--------------------------|
| Android Gradle Plugin | 9.4.1 |
| Gradle wrapper | 9.7.1 |
| Kotlin Compose plugin | 2.4.20 |
| KSP | 2.3.12 |
| Java/JVM target | 17 |
| Android compile / target SDK | 37 / 37 |
| Minimum Android SDK | 26 (Android 8.0) |
| App version | 0.5.0 (`versionCode` 17) |

Use JDK 17 and an Android Studio version compatible with the configured Android
Gradle Plugin. Install Android SDK platform 37 and let Gradle resolve dependencies.
These are repository settings, not a claim that a build has been verified on every host.

## Android Studio

1. Open the repository folder containing `settings.gradle.kts`.
2. Let Gradle sync; first-time dependency downloads require internet access.
3. Build the debug APK using **Build > Build Bundle(s) / APK(s) > Build APK(s)**
   (menu wording may vary by Studio version).
4. Find it at `app/build/outputs/apk/debug/app-debug.apk`.
5. Install on a device/emulator, launch once, configure the username, and grant
   notification/exact-alarm access. Use Settings' test notification to check delivery.
6. For a signed release use **Build > Generate Signed Bundle / APK** and supply
   your signing configuration through Android Studio.

## Command line

From the repository root with Java and the Android SDK configured:

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
```

On macOS/Linux use `./gradlew` instead. An unsigned release bundle can be built
with `bundleRelease`; a distributable release must be signed.

## CI and dependency verification

The Android workflow validates the Gradle wrapper, installs Android platform 37,
and runs unit tests, Android lint, and debug and release builds with strict
SHA-256 checksums for JAR and AAR artifacts. The initial checksums come from the existing Windows Gradle cache. Maven descriptor signatures and hashes are outside this baseline. Review the expected hashes against upstream artifacts when updating dependencies.

## Assets and release notes

### Audit patch verification for 0.5.0 (2026-12-02)

JBR 21 and SDK 37 built the debug APK, unsigned release APK, and both optimized
QA APKs. Android lint reported no issues, and all 87 unit tests passed in each
of the debug and optimized QA variants. SQLite migration checks also passed
for duplicate days and streak gaps. The optimized instrumentation was built
and signed, with device execution pending.

This offline build used cached Gradle artifacts. Strict verification was
blocked by unavailable Android plugin resolution metadata. The cached
JAR and AAR files matched all 264 recorded SHA-256 entries.

### Earlier repository validation for 0.5.0 (2026-11-26)

The debug APK, all 78 unit tests, and Android lint passed. Lint reported zero
errors. A Pixel 10a emulator running API 37 rendered both Today cards with
their reminder settings enabled. The contest card showed a future weekly
contest in local time and a placeholder for a missing biweekly schedule.

### Repository validation for 0.4.8 (2026-11-15)

Version **0.4.8** (`versionCode` **16**) passed `testDebugUnitTest`, `assembleDebug`,
and `lintDebug`: **78 tests, zero failures, and zero errors**. The optimized QA
variant also built successfully. On an I2127 device, the isolated QA install
accepted an existing username with empty public submissions, showed the separate
Today warning after saving, rejected a nonexistent username, and cleared the
warning after switching to a readable profile. The warning's privacy action
reached LeetCode's privacy page in Chrome; the installed LeetCode app does not
resolve that URL. A successful native-app privacy deep link remains unverified.
The signed-in privacy page lacked a submission-history toggle, so an actual
privacy off/on recovery test was not possible and no account settings were changed.
The ordinary app was updated in place, preserving its account and history.

### Previous repository validation (2026-11-05)

For version **0.4.7** (`versionCode` **15**), `testDebugUnitTest`, `assembleDebug`,
and `lintDebug` completed successfully using JBR 21.0.11. Gradle reused up-to-date
outputs; the unit-test reports contain **66 tests, zero failures, and zero errors**.
Lint reports **zero errors, 27 warnings, and one hint**. Local Markdown links were
also checked for missing targets.

The username tests cover invalid-profile rejection, cache reset on account save,
offline pending validation, recovery, and stale-revision rejection. Profile-response
and Today-warning tests are included. This validation did not run a device/emulator;
the new username dialogs, LeetCode app-opening fallback, and startup permission
navigation still need device checks. Earlier device results below apply to the
versions and flows recorded at the time. Ringing remains disabled.

### Release configuration

- Fonts and the bundled alarm sound are tracked under `app/src/main/res/`.
  A normal checkout should include them; no manual font-copy step is required.
  Font and icon notices are included in `res/raw/`.
- Release builds enable R8 optimization/obfuscation and resource shrinking using
  `proguard-android-optimize.txt` and the narrow project rules in `app/proguard-rules.pro`.
  Worker names remain stable for work persisted before an app upgrade; Room and
  WorkManager consumer rules protect reflective entry points.
- Keep the exact release's `app/build/outputs/mapping/release/mapping.txt` with
  its APK/AAB. `assembleRelease` and `bundleRelease` also archive mapping and
  shrinker reports under `app/build/outputs/release-symbols/`, named by version/code.
  App Bundles include the R8 mapping for Play crash deobfuscation. Do not substitute
  a later build's mapping, even if its version number is the same.
- Edge-to-edge uses AndroidX `enableEdgeToEdge`, light system icons, a safe-drawing
  Scaffold, consumed content padding, and inset-safe splash content. Layout checks
  on Android 15 and supported older OS versions remain part of release validation.
  Build success alone does not verify background delivery or alarm playback.
- Alarm ringing must remain disabled with `AlarmFeature.ENABLED = false`.
  Ordinary reminder notifications and retries remain active.
- If a launcher icon remains stale after reinstalling, a clean reinstall may help;
  uninstalling also removes the installed app's local data.
- Before changing the app version, follow [Versioning](versioning.md): propose the
  exact new version and obtain confirmation unless that version is already approved.

Settings V2 validation: debug APK, all 21 unit tests, and Android lint completed successfully using the installed JBR 21 runtime. A temporary API 37 Pixel emulator verified the popup, minute entry, saved 18:25 UTC after app restart, 12/24-hour switching, alarm-disabled UI, footer background, and two-tab navigation. Lint retains existing warnings. The installed Java 26 runtime triggered an internal lint analyzer crash; use JBR 21 for these checks on this host.

## Optimized device smoke test

Build the isolated, debug-signed `.qa` package with the release optimization rules:

```powershell
.\gradlew.bat assembleOptimizedTest assembleOptimizedTestAndroidTest testOptimizedTestUnitTest -PoptimizedSmoke
```

Install both APKs from `app/build/outputs/apk/optimizedTest/` and
`app/build/outputs/apk/androidTest/optimizedTest/` on a test emulator, then run:

```powershell
adb shell am instrument -w com.streakguard.app.qa.test/com.streakguard.app.OptimizedSmokeRunner
adb shell am force-stop com.streakguard.app.qa
adb shell am instrument -w -e restart true com.streakguard.app.qa.test/com.streakguard.app.OptimizedSmokeRunner
```

The smoke runner refuses production packages. It checks real Room persistence,
persisted solved-day suppression, manual refresh, account changes, expired UTC-day
markers, retry/poll cancellation, stale delivery, and reflective WorkManager startup
without calling a live API. Never publish the `.qa` build. Verify Play Console's
DEX optimization metrics only after uploading the signed production bundle.

Validation on 2026-10-18: debug APK, optimized release APK/AAB, symbol archive,
24 unit tests, and lint passed (0 errors, 24 existing warnings, 1 hint). The AAB
contains `BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`.
The API 37 optimized QA smoke test and a second run after process termination passed.
Today, Settings, and footer layouts were checked with gesture and three-button
navigation; the original gesture mode was restored. Android 15/older OS and splash
visual checks, plus Play Console metric confirmation after a signed upload, remain pending.
