<div align="center">

# BunkMath

**100% offline-first student attendance tracker for Android and iOS, sharing pure-Kotlin math and deterministic timetable parsing via Kotlin Multiplatform.**

[![Latest Release](https://img.shields.io/github/v/release/ksvxydv/BunkMath?style=for-the-badge&color=2E7D32&label=Download)](https://github.com/ksvxydv/BunkMath/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B-000000?style=for-the-badge&logo=android&logoColor=3DDC84)](https://github.com/ksvxydv/BunkMath/releases/latest)
[![iOS](https://img.shields.io/badge/iOS-SwiftUI%20%2B%20WidgetKit-111215?style=for-the-badge&logo=apple&logoColor=white)](docs/IOS_ROADMAP.md)
[![KMP](https://img.shields.io/badge/Shared-Kotlin%20Multiplatform-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)
[![Offline First](https://img.shields.io/badge/Core-100%25%20Offline%20%26%20Private-111215?style=for-the-badge)](https://github.com/ksvxydv/BunkMath)

[**Latest Release**](https://github.com/ksvxydv/BunkMath/releases/latest) · [**All Releases**](https://github.com/ksvxydv/BunkMath/releases) · [**iOS Roadmap**](docs/IOS_ROADMAP.md)

</div>

---

## Overview

BunkMath tracks attendance for lectures (`L`), tutorials (`T`), and practicals (`P`) with exact integer math, zero accounts, and zero telemetry. **BunkMath v2.0.0** expands to both platforms:

- **Android** — Jetpack Compose (Material 3), Room (`JournalMode.TRUNCATE`), DataStore, Hilt, AlarmManager/WorkManager, and Jetpack Glance.
- **iOS** — Native SwiftUI, SQLite3 (Room v1 table parity), Apple PDFKit + Vision OCR, `UNUserNotificationCenter`, and WidgetKit (`systemSmall` & `systemMedium`).
- **Shared Core (`:shared`)** — Pure-Kotlin Multiplatform module powering attendance math, projections, simulations, leave planning, report formatting, and the deterministic timetable parser on both platforms with **zero external runtime dependencies**.

---

## Architecture

| Module | Stack | Responsibility |
| --- | --- | --- |
| `:shared` | Kotlin Multiplatform (`android`, `iosArm64`, `iosSimulatorArm64`) | Pure-Kotlin domain models, exact attendance/projection math, `EpochDayCalendar`, What-If Simulator, Leave Planner, report formatter, deterministic timetable parser, image grid detectors, and redacted diagnostic exporter. Exports static `BunkMathShared.xcframework`. Zero runtime dependencies. |
| `app/` | Kotlin, Jetpack Compose, Room, Hilt, WorkManager, Glance | Android UI (Obsidian Dark & Monochrome Light), Room persistence, SAF JSON backup/restore, `PdfBox-Android` + ML Kit Document Scanner/OCR, Keystore-encrypted BYOK, class-end alarms/notifications, PDF/PNG renderer, and Glance home screen widget. |
| `iosApp/` | SwiftUI, SQLite3, PDFKit, Vision, WidgetKit | Native iOS app & `BunkMathWidgetExtension` consuming `BunkMathShared.xcframework`. Zero third-party Swift packages. Mirrors Room v1 schema and v1 JSON backups, supports Keychain BYOK, interactive notifications (capped at iOS's 64 pending limit), and automatic App Group / container fallback for Simulator builds. |
| `worker/` | Cloudflare Worker v2 (JavaScript, Vitest) | Optional, stateless AI Vision proxy (`schemaVersion = 2`) for user-triggered `transcribe-crops`, `repair-cells`, and `parse-timetable-image` requests with strict error taxonomy, rate limits, and a daily circuit breaker. |

---

## Features

- **Today & Bulk Catch-Up with Undo** — Daily schedule with one-tap **Present / Absent / Cancelled / Excused**, orbital summary ring, unmarked past-class catch-up sheet, extra class logging, whole-day cancellation, and atomic Undo.
- **Subjects, Timetable & Lab Weightage** — `L`/`T`/`P` organization, mid-semester baselines, per-subject target overrides, priority pinning, global `1x / 2x` lab weightage with per-slot overrides (`1`/`2`/`3`), optional meeting links, and history-preserving timetable edits.
- **What-If Simulator** — Hypothetical attendance scenarios using exact integer math before skipping or attending upcoming classes.
- **Read-Only Leave Planner** — Multi-day leave impact preview across scheduled classes and holidays without mutating attendance records.
- **Monochrome PDF & PNG Report Export** — Clean printable attendance summaries generated on-device from shared `AttendanceReportFormatter` output.
- **Cross-Platform Backup & Restore (`schemaVersion = 1`)** — Interchangeable versioned JSON export/import across Android and iOS with strict validation, atomic replacement, and **Undo Last Restore** via a safety snapshot.
- **2-Tier Timetable Scanner** —
  1. **On-Device & Offline:** Digital PDFs parsed locally (`PdfBox-Android` on Android, `PDFKit` on iOS) with ruling-line grids, lunch-column detection, multi-page stitching, and legend parsing; photos/screenshots use on-device OCR (ML Kit on Android, Apple Vision on iOS) plus shared grid detection.
  2. **Opt-In Cloud Repair / BYOK:** Optional, user-triggered AI Vision fallback for flagged cells/images through Cloudflare Worker v2 or your own Gemini API key.
- **Class-End Reminder Actions** — Local notifications with inline **Present / Absent / Cancelled** actions (plus **Join Meeting** on Android).
- **Home Screen Widgets** — Monochrome **Jetpack Glance** widget (Android) and **WidgetKit** extension (`systemSmall` / `systemMedium`, iOS) kept in sync on mutations, class ends, and midnight rollovers.
- **Themes & Craft** — Obsidian Dark (`#000000`) and Monochrome Light (`#111215` ink), switchable (`System` / `Light` / `Dark`), with physics-driven motion and reduced-motion fallbacks on Android.

---

## Build & Test

### 1. Shared KMP XCFramework (required before building iOS)

```bash
./gradlew :shared:assembleBunkMathSharedDebugXCFramework
```

Outputs `shared/build/XCFrameworks/debug/BunkMathShared.xcframework`.

### 2. Android

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

CI also runs `:app:bundleRelease` and `:app:verifyReleaseManifestNoDatatransport` to confirm Google Data Transport components stay stripped from the release manifest.

### 3. iOS

Open the Xcode project (no paid Apple Developer account or App Group entitlement required for Simulator builds):

```bash
open iosApp/BunkMath/BunkMath.xcodeproj
```

Select scheme **`BunkMath`** and an available iOS Simulator, then press **⌘R** to run or **⌘U** for unit tests.

Run unit tests from the CLI (replace `<SIM_UDID>` with an available iPhone Simulator UDID from `xcrun simctl list devices available`):

```bash
xcodebuild \
  -project iosApp/BunkMath/BunkMath.xcodeproj \
  -scheme BunkMath \
  -destination "platform=iOS Simulator,id=<SIM_UDID>" \
  CODE_SIGNING_ALLOWED=NO \
  test -only-testing:BunkMathTests
```

### 4. Cloudflare Worker v2

```bash
npm --prefix worker test
```

---

## Installation (Android)

1. Download the latest APK from the [Latest Release](https://github.com/ksvxydv/BunkMath/releases/latest) page (Android 8.0+).
2. Open the `.apk` and allow **Install unknown apps** if prompted.
3. *(Optional)* Set **App Info → Battery → Unrestricted** on aggressive battery-saving ROMs for reliable class-end reminders.

For iOS Simulator and device builds, follow the Xcode instructions above or see [docs/IOS_ROADMAP.md](docs/IOS_ROADMAP.md).

---

## Privacy & Security Guarantees

- **Offline-First Core:** All attendance records, subjects, timetables, baselines, holidays, and preferences live locally on-device (Room + DataStore on Android, SQLite3 on iOS). Core features never require network access.
- **Zero Analytics or Telemetry:** No user accounts, no ads, and no analytics/crash-reporting SDKs. On Android, transitive ML Kit Google Data Transport (`transport-backend-cct`) components are stripped from the merged release manifest and enforced by `:app:verifyReleaseManifestNoDatatransport`.
- **On-Device PDF Parsing:** Digital PDF timetables are parsed locally and never uploaded.
- **Encrypted BYOK Key Storage:** Optional user-provided Gemini API keys are stored in **Android Keystore (`AES/GCM/NoPadding`)** on Android and **iOS Keychain** on iOS. BYOK keys are **never included in JSON backups** or URL query strings (sent via `x-goog-api-key` header only).
- **Redacted Diagnostic Export:** Scanner diagnostics exported via `:shared`'s `ScanDiagnosticExporter` redact personal/sensitive values before sharing.
- **Android Permissions:** App declares `INTERNET` (solely for opt-in cloud repair/BYOK), `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, and `RECEIVE_BOOT_COMPLETED`. Transitive library permissions: `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, and `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
- **Backups:** Manual cross-platform `schemaVersion = 1` JSON export/import is fully user-controlled (Android also supports OS-managed Auto Backup excluding WorkManager state).
