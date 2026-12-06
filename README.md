# Simple Multi Alarm

[![Build Android APK](https://github.com/Nadhifrhmh/SIMPLE-ALARM/actions/workflows/build.yml/badge.svg)](https://github.com/Nadhifrhmh/SIMPLE-ALARM/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/Nadhifrhmh/SIMPLE-ALARM?color=C84B31&label=Release)](https://github.com/Nadhifrhmh/SIMPLE-ALARM/releases/latest)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026--34)-1B5E20)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202024.09.03-4285F4)

**Simple Multi Alarm** (*Alarm Sekuensial*) is a lightweight, zero-bloat Android alarm app built with Kotlin and Jetpack Compose for heavy sleepers who need deterministic back-to-back wake-up bursts instead of a single easily dismissed alarm.

Set one start time, choose **1 to 15 sequential alarms** with a **1 to 15 minute interval**, and arm the entire sequence in one action. Each slot is scheduled individually through `AlarmManager.setAlarmClock()` for Doze immunity, backed by end-to-end **Direct Boot** persistence, async fail-safe alarm audio, and an anti-accidental-tap lockscreen dismissal interface.

---

## Core Capabilities

### 1. Sequential Burst Scheduling
- **Configurable burst window**: 1--15 repetitions (`AlarmLimits.MIN_REPETITIONS`..`MAX_REPETITIONS`) with 1--15 minute intervals (`1`, `2`, `3`, `5` min quick presets plus custom stepper).
- **Exact wall-clock math**: Handles same-day vs. next-day rollover, midnight crossing (e.g., `23:55` x 10 -> `00:04`), leap years, and year boundaries cleanly in pure Kotlin (`AlarmCalculator`).
- **Collision-free slot isolation**: Up to **20 concurrent active sequences** (`MAX_ACTIVE_SEQUENCES = 20`, capped at 300 scheduled slots -- safely under Android's 500-alarm per-UID ceiling), with unique 20-bit sequence x 5-bit slot `PendingIntent` request codes.
- **Independent cancellation**: Cancel an entire sequence from the home list, dismiss only the currently ringing slot while keeping the remaining burst armed, or deliberately cancel all remaining slots in an active burst.

### 2. Doze, Direct Boot, Reboot & Timezone Resilience
- **Doze-safe firing**: Uses `AlarmManager.setAlarmClock()` as primary scheduler to bypass Doze `_WhileIdle` throttling on 1-minute bursts, with automatic fallback to `setExactAndAllowWhileIdle()`.
- **End-to-end Direct Boot**: `android:directBootAware="true"` is enabled across all four runtime components (`BootReceiver`, `AlarmReceiver`, `AlarmService`, `AlarmRingingActivity`), reading schedules from **Device Protected Storage** (`createDeviceProtectedStorageContext()`), so alarms survive a reboot even before the first PIN/biometric unlock.
- **Automatic recovery**: `BootReceiver` automatically restores and reconciles active sequences on:
  - `BOOT_COMPLETED` and `LOCKED_BOOT_COMPLETED`
  - `MY_PACKAGE_REPLACED`
  - `TIME_SET` and `TIMEZONE_CHANGED` (re-aligning upcoming local wall-clock slots via `realignForWallClock()` without shifting an already-started burst)
  - `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`
- **CPU wake handoff**: `AlarmWakeLock` acquires a bounded partial wake lock (`AlarmReceiver` -> `AlarmService`) and releases cleanly on foreground promotion or teardown.

### 3. Custom Music, Max Loudness Boost & Lockscreen Dismissal
- **Custom music & system tone picker**: Choose any local audio file (MP3, M4A, OGG, WAV, FLAC via Android's Storage Access Framework -- zero storage permission prompt needed) or any system alarm/ringtone. Local tracks up to 25 MB are cached into Direct-Boot-safe Device Protected Storage so custom music survives reboots and revoked URI grants, with an instant live preview button (`Uji Suara`).
- **Maximum loudness engine (+12 dB)**: Default-on max volume mode drives `STREAM_ALARM` to hardware maximum (automatically restored on stop), starts `MediaPlayer` at instant 100% gain, and attaches Android's native `LoudnessEnhancer` (`+1200 mB` / `+12 dB`) with automatic compression. Users can toggle back to gradual 6s crescendo (`20%` -> `100%`) at any time.
- **Non-blocking audio fail-safe**: `AlarmService` runs as a `mediaPlayback` foreground service using `MediaPlayer.prepareAsync()` with a generation guard and a **2.5s watchdog** across local audio -> custom URI -> system `TYPE_ALARM` / `TYPE_RINGTONE` / `TYPE_NOTIFICATION` -> synthesized high-output **880 Hz + 1760 Hz** `AudioTrack` fallback, plus repeating vibration (`0 / 650 / 250 / 650 / 500 ms`) and a **180s auto-stop safety limit**.
- **Android 14-compliant notification actions**: Notification buttons (`Matikan Dering`, `Matikan Semua`) route through `PendingIntent.getBroadcast()` -> `AlarmReceiver` -> `AlarmScheduler.stopActiveRing()` to avoid `BackgroundServiceStartNotAllowedException`.
- **Anti-accidental-tap lockscreen UI**: `AlarmRingingActivity` renders in always-dark obsidian (`showWhenLocked` + `turnScreenOn`, without forcing the system PIN/pattern prompt over the alarm), blocks the system back gesture while ringing, and requires:
  - **1.2s hold** on the center ring (`MATIKAN`) to stop the current ring
  - **2.0s hold** on the bottom escape bar (`MATIKAN SEMUA SISA`) to cancel the rest of the sequence

### 4. Tactile Chronometer Interface
- **Smart launch time**: Opens automatically pre-set to **current device time + 5 minutes** (with clean hour/midnight rollover) so quick alarms require minimal scrolling.
- **Infinite circular time wheels**: Both hour (`00..23`) and minute (`00..59`) snap-wheels wrap seamlessly in both directions (`00 <-> 59` and `00 <-> 23`) with zero dead-ends.
- **Adaptive Material 3 palette**: Light warm-paper and dark obsidian themes (`ChronoPalette`) with crisp contrast, tabular numeric typography, and matching system/splash themes (`values/themes.xml` and `values-night/themes.xml`).
- **Precision controls**: Horizontal Vernier repetition selector with tappable `01 / 05 / 10 / 15` milestones, live burst timeline preview, and minute-aligned countdown updates (avoiding wasteful 1-second recomposition loops).
- **Live runtime awareness**: Displays an instant `"ALARM SEDANG BERBUNYI"` jump banner on `MainActivity` whenever a ring is active, plus a built-in permission health card for Android 12--14 (`POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, and battery optimization).

---

## Architecture & Alarm Lifecycle

```mermaid
flowchart TD
    UI["MainActivity (Compose UI)"] -->|"1. Schedule sequence (1..15 slots)"| SCHED["AlarmScheduler"]
    SCHED -->|"2. Persist in Device Protected Storage"| STORE["AlarmStore + AlarmCodec"]
    SCHED -->|"3. setAlarmClock() per slot"| AM["Android AlarmManager"]

    BOOT["BootReceiver (Direct Boot / Timezone / Reboot)"] -->|"Reschedule & realignWallClock()"| SCHED

    AM -->|"4. ACTION_ALARM_TRIGGER"| RCV["AlarmReceiver (directBootAware)"]
    RCV -->|"5. Acquire WakeLock + startForegroundService()"| SVC["AlarmService (FGS: mediaPlayback)"]

    SVC -->|"6a. prepareAsync() + 2.5s watchdog"| AUDIO["System Ringtone (Crescendo 0.2->1.0) / 880Hz AudioTrack Fallback"]
    SVC -->|"6b. Full-screen high-priority notification"| RING["AlarmRingingActivity (Lockscreen + Direct Boot)"]

    RING -->|"Hold 1.2s (Current) / Hold 2.0s (All)"| STOP["AlarmScheduler.stopActiveRing()"]
    SVC -.->|"Notif actions via BroadcastReceiver"| RCV
    RCV -->|"ACTION_DISMISS_CURRENT / ACTION_DISMISS_ALL"| STOP
    STOP -->|"Stop service, cancel notif, release WakeLock & clean slots"| STORE
```

---

## Tech Stack & Requirements

| Layer | Version / Specification |
| --- | --- |
| **Application ID** | `com.example.simplealarm` |
| **Version** | `2.1.0` (`versionCode = 3`) |
| **Android SDK** | `minSdk = 26` (Android 8.0), `compileSdk = 34`, `targetSdk = 34` (Android 14) |
| **Language** | Kotlin `2.0.21` (JVM target `17`) |
| **Android Gradle Plugin** | `8.7.2` |
| **Gradle** | `8.10.2` (JDK 17 Temurin) |
| **UI Toolkit** | Jetpack Compose BOM `2024.09.03` (`ui`, `ui-graphics`, `foundation`, `animation`, `material3`) |
| **AndroidX** | `activity-compose 1.9.0`, `lifecycle-runtime-compose 2.8.6`, `core-ktx 1.13.1` |
| **Release Optimization** | R8 full-mode minification (`isMinifyEnabled = true`), resource shrinking (`isShrinkResources = true`), stripped Kotlin/coroutine debug metadata |
| **Unit Testing** | JUnit 4 (`junit:4.13.2`) |
| **CI / CD Pipeline** | GitHub Actions (`ubuntu-latest`) running unit tests, `assembleRelease`, `apksigner` verification, SHA-256 generation, and automated GitHub Releases on `v*` tags |

---

## Project Structure

```text
SIMPLE-ALARM/
|-- .github/
|   `-- workflows/
|       `-- build.yml                                 # CI/CD: JDK 17 + Gradle 8.10.2 + tests + R8 Release APK + GitHub Releases
|-- app/
|   |-- build.gradle.kts                              # App module config (SDK 26..34, R8 minify/shrink, Compose BOM 2024.09.03)
|   |-- proguard-rules.pro                            # Minimal R8 rules preserving anonymized stacktrace line numbers
|   `-- src/
|       |-- main/
|       |   |-- AndroidManifest.xml                   # Permissions, Direct Boot flags, FGS mediaPlayback, BootReceiver
|       |   |-- java/com/example/simplealarm/
|       |   |   |-- AlarmModels.kt                    # Data models, AlarmLimits, AlarmCalculator, AlarmCodec
|       |   |   |-- AlarmStore.kt                     # Device-protected SharedPreferences store + AlarmRuntimeState
|       |   |   |-- AlarmScheduler.kt                 # setAlarmClock() scheduling, cancellation, realign, stopActiveRing()
|       |   |   |-- AlarmReceiver.kt                  # Trigger & broadcast-routed notification dismiss receiver
|       |   |   |-- BootReceiver.kt                   # Direct Boot, reboot, package-replace, time/timezone recovery
|       |   |   |-- AlarmWakeLock.kt                  # Bounded partial WakeLock helper
|       |   |   |-- AlarmService.kt                   # Foreground alarm service (async audio, fallback synth, vibration)
|       |   |   |-- AlarmRingingActivity.kt           # Lockscreen full-screen ringing UI (hold-to-dismiss)
|       |   |   |-- MainActivity.kt                   # Primary Compose UI, permission card, active sequences list
|       |   |   `-- ui/
|       |   |       |-- components/
|       |   |       |   `-- AlarmComponents.kt        # Wheel picker, Vernier slider, hold ring/bar, burst timeline
|       |   |       `-- theme/
|       |   |           `-- Theme.kt                  # ChronoPalette (Light & Dark obsidian) + Material 3 typography
|       |   `-- res/
|       |       |-- drawable/
|       |       |   |-- ic_alarm_notif.xml            # Monochrome status-bar notification icon (evenOdd split path)
|       |       |   |-- ic_launcher_background.xml    # Adaptive launcher icon background
|       |       |   `-- ic_launcher_foreground.xml    # Adaptive launcher icon foreground
|       |       |-- mipmap-anydpi-v26/
|       |       |   `-- ic_launcher.xml               # Adaptive icon definition
|       |       |-- values/
|       |       |   |-- strings.xml                   # App display name ("Simple Multi Alarm")
|       |       |   `-- themes.xml                    # Light window splash/theme (#F3F0E8)
|       |       `-- values-night/
|       |           `-- themes.xml                    # Dark window splash/theme (#0B0D11)
|       `-- test/
|           `-- java/com/example/simplealarm/
|               `-- AlarmLogicTest.kt                 # 13 JUnit4 unit tests covering scheduling, rollover, codec & TZ
|-- build.gradle.kts                                  # Root plugin versions (AGP 8.7.2, Kotlin 2.0.21)
|-- gradle.properties                                 # JVM args, AndroidX & non-transitive R class flags
|-- settings.gradle.kts                               # Root project name ("SimpleAlarm") and :app include
`-- README.md                                         # Project documentation
```

---

## Getting Started

### Option A: Download Optimized APK (GitHub Releases -- Recommended)
Every tagged release (`v*`) publishes a verified, R8-minified, resource-shrunk APK with a `SHA256SUMS.txt` integrity file:
1. Open the [**Latest Release**](https://github.com/Nadhifrhmh/SIMPLE-ALARM/releases/latest) page.
2. Download `SimpleMultiAlarm-v2.0.0.apk` from the **Assets** section.
3. Optional integrity check: `sha256sum -c SHA256SUMS.txt`.
4. Install the APK on an Android 8.0+ device.

### Option B: Download Latest CI Build (GitHub Actions)
Every push to `main` automatically runs all unit tests and builds an R8 release APK:
1. Open the [**Actions**](https://github.com/Nadhifrhmh/SIMPLE-ALARM/actions) tab in this repository.
2. Select the latest green **Build Android APK** run.
3. Download the **`SimpleMultiAlarm-Release-APK`** artifact, extract the APK, and install it on an Android 8.0+ device.

### Option C: Build & Test Locally
**Prerequisites:** JDK 17, Gradle 8.10.2 (or Android Studio Ladybug / Jellyfish+), and Android SDK Platform 34 (`ANDROID_HOME` configured).

```bash
# 1. Clone the repository
git clone https://github.com/Nadhifrhmh/SIMPLE-ALARM.git
cd SIMPLE-ALARM

# 2. Run unit tests and assemble the R8-optimized release APK
gradle testDebugUnitTest assembleRelease --stacktrace

# 3. Install directly to a connected device via ADB
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## Permissions & OEM Reliability Guide

### Declared Permissions (`AndroidManifest.xml`)

| Permission | Purpose |
| --- | --- |
| `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | Guarantees exact minute-level firing for sequential slots on Android 12--14 |
| `USE_FULL_SCREEN_INTENT` | Launches `AlarmRingingActivity` over the lockscreen on Android 14+ |
| `POST_NOTIFICATIONS` | Posts the high-priority foreground alarm notification on Android 13+ |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keeps alarm audio and vibration alive in a typed foreground service |
| `WAKE_LOCK` | Holds CPU awake briefly during `AlarmReceiver` -> `AlarmService` handoff |
| `VIBRATE` | Plays repeating alarm vibration waveform alongside audio |
| `RECEIVE_BOOT_COMPLETED` | Restores pending alarm sequences after normal reboot or Direct Boot |

### Recommended Device Settings (Android 12--14 & Aggressive OEMs)
On first launch, follow the in-app permission banner to ensure zero missed rings:
1. **Notifications (`POST_NOTIFICATIONS`)**: Allow notifications and keep the high-priority alarm channel enabled.
2. **Alarms & Reminders (`SCHEDULE_EXACT_ALARM`)**: Allow exact alarms if revoked by the OS.
3. **Full-Screen Notifications (`USE_FULL_SCREEN_INTENT`)**: On Android 14+, verify **Manage full screen intents** is enabled in App Info if lockscreen pop-up is blocked.
4. **Battery Optimization**: Set **Simple Multi Alarm** to **Unrestricted / No restrictions**.
   - **Xiaomi (HyperOS / MIUI)**: Enable *Autostart*, allow *Show on Lock screen* and *Display pop-up windows while running in the background*, and set Battery Saver to *No restrictions*.
   - **Samsung (One UI)**: Remove the app from *Sleeping / Deep sleeping apps* and set Battery to *Unrestricted*.
   - **OPPO / Realme / OnePlus / Vivo**: Enable *Auto-launch* / *Background activity* and disable battery optimization.

---

## Testing & Verification

### Automated Unit Tests (`AlarmLogicTest.kt`)
Executed automatically on every push and pull request via `gradle testDebugUnitTest`:
- Same-day vs. next-day trigger calculation (`computeBaseTriggerMillis`)
- Hour boundary and midnight rollover (`05:59 + 1 -> 06:00`, `23:55 x 10 -> 00:04`)
- Leap year (`2028-02-28 -> 2028-02-29`) and year rollover (`2026-12-31 -> 2027-01-01`)
- Exact slot generation and interval spacing (`buildSlots`)
- Request-code collision freedom across 200 sequences x 15 slots and max sequence ID (`0x0FFFF0`)
- Elapsed-slot pruning (`remainingSlots`) and midnight-safe time shifting (`shiftTime`)
- Input clamping bounds and label sanitization (`sanitizeLabel`)
- Persistence round-trip and corrupted-line resilience (`AlarmCodec`)
- Countdown label boundary formatting (`formatCountdown`)
- Timezone wall-clock realignment without disrupting already-started bursts (`realignForWallClock`)

### Recommended Physical Device QA Checklist
- [ ] Schedule a 3-slot burst (1-minute interval), lock the screen, and confirm slot 1 wakes the screen over a PIN/biometric lockscreen without prompting for unlock.
- [ ] Dismiss slot 1 via **1.2s hold** (`MATIKAN`) and verify slot 2 fires on schedule 1 minute later.
- [ ] On slot 2, use **2.0s hold** (`MATIKAN SEMUA SISA`) or notification action **`Matikan Semua`** and confirm slot 3 does not fire.
- [ ] Reboot the phone with an active sequence and confirm it fires accurately after reboot (and test Direct Boot before unlocking if supported by the device).
- [ ] Change the device timezone while an upcoming sequence is armed and verify the wall-clock target adjusts automatically.

---

## Current Scope & Notes
- **Sequence capacity**: Up to 20 concurrent active sequences (max 15 slots each = 300 scheduled alarms) to stay well within Android's 500-alarm per-UID limit.
- **Ringtone selection**: Automatically uses the device's default alarm sound with multi-tier fallback to a synthesized 880 Hz tone; per-alarm custom audio file picking is not currently included.
- **CI build signing**: Releases built without repository Play Store secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) are R8-minified/shrunk and signed with a debug keystore for immediate open-source sideloading. Configure those four GitHub Secrets to switch automatically to production Play Store signing without editing code.
