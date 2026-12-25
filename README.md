<div align="center">

<!-- App Icon Placeholder
<img src="docs/assets/icon.png" alt="BunkMath" width="88" height="88" />
-->

# BunkMath

**Cross-platform college attendance tracker and safe-bunk calculator built with Kotlin Multiplatform, Jetpack Compose, and native SwiftUI.**

[![CI](https://github.com/ksvxydv/BunkMath/actions/workflows/ci.yml/badge.svg)](https://github.com/ksvxydv/BunkMath/actions/workflows/ci.yml)
[![Kotlin Multiplatform](https://img.shields.io/badge/KMP-Kotlin%202.3.20-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)
[![Android](https://img.shields.io/badge/Android-8.0%2B-000000?style=flat-square&logo=android&logoColor=3DDC84)](https://github.com/ksvxydv/BunkMath/releases)
[![iOS](https://img.shields.io/badge/iOS-18.0%2B%20%7C%20SwiftUI-111215?style=flat-square&logo=apple&logoColor=white)](iosApp/BunkMath)

[Releases](https://github.com/ksvxydv/BunkMath/releases) · [Architecture](#architecture) · [Build & Run](#build--run) · [Config](#configuration)

</div>

<!-- Screenshots Placeholder
<p align="center">
  <img src="docs/assets/today-dark.png" alt="Today view in Obsidian Dark" width="240" />
  <img src="docs/assets/today-light.png" alt="Today view in Monochrome Light" width="240" />
  <img src="docs/assets/scanner.png" alt="Timetable Scanner" width="240" />
</p>
-->

---

## Features

- **Obsidian Liquid Glass UI** — Monochrome light/dark design system (`#000000` Obsidian Dark / `#111215` ink in Light Mode) driven by `EclipseThemeToggle`, with matching motion choreography across Android and iOS.
- **Safe-Bunk Math & What-If Simulator** — Exact integer math across lectures (`L`), tutorials (`T`), and practicals (`P`), mid-semester baselines, per-subject target overrides, `1x` / `2x` lab weightage (plus per-slot overrides), and hypothetical scenario previews before skipping or attending.
- **Leave Planner** — Read-only multi-day leave impact preview across scheduled classes and holidays without mutating attendance history.
- **2-Tier AI Timetable Scanner** —
  1. **On-device parsing:** Digital PDFs (`PdfBox-Android` / `PDFKit`) and image OCR (`ML Kit` / `Apple Vision`) with ruling-line/grid detection, lunch-column detection, multi-page stitching, and legend parsing.
  2. **Optional AI repair / BYOK:** User-triggered Vision fallback for flagged cells or timetable images via the Cloudflare Worker v2 proxy (`transcribe-crops`, `repair-cells`, `parse-timetable-image`) or your own Gemini API key.
- **Home Screen Widgets** — Monochrome **Jetpack Glance** widget (Android) and **WidgetKit** extension (`systemSmall` & `systemMedium`, iOS) synced on mutations, class ends, and day rollovers.
- **Local Storage & Portable Backups** — Room (Android) and SQLite3 (iOS, Room v1 table parity) with interchangeable `schemaVersion = 1` JSON export/import, atomic restore, and pre-restore Undo.
- **Class-End Notifications** — Local reminders with inline **Present / Absent / Cancelled** actions (plus **Join Meeting** on Android).
- **Report Export** — Monochrome PDF and PNG summaries rendered from the shared `AttendanceReportFormatter`.

---

## Architecture

```text
BunkMath/
├── shared/               # Kotlin Multiplatform domain core (BunkMathShared.xcframework)
├── app/                  # Android app (Jetpack Compose, Material 3, Room, Hilt, Glance)
├── iosApp/BunkMath/      # Native SwiftUI app, BunkMathWidget (WidgetKit), SharedWidget/
├── worker/               # Cloudflare Worker v2 ("bunkmath-scanner", JS + Vitest)
└── contract/             # JSON schemas for Worker v2 requests & responses
```

| Module | Stack | Responsibility |
| --- | --- | --- |
| `:shared` | Kotlin Multiplatform (`android`, `iosArm64`, `iosSimulatorArm64`) | Pure-Kotlin attendance math, projections, What-If Simulator, Leave Planner, report formatting, deterministic timetable parser, image grid detectors, and redacted scan diagnostics. Zero external runtime dependencies. |
| `:app` | Kotlin, Jetpack Compose, Room, DataStore, Hilt, WorkManager, Glance, Vico | Android UI (`io.github.ksvxydv.bunkmath`, minSdk 26 / targetSdk 36), Room persistence, SAF JSON backup/restore, `PdfBox-Android` + ML Kit scanner/OCR, Keystore-encrypted BYOK, class-end alarms, PDF/PNG export, and Glance widget. |
| `iosApp/BunkMath/` | SwiftUI, SQLite3, PDFKit, Vision, `UNUserNotificationCenter`, WidgetKit | Native iOS app (iOS 18.0+) and `BunkMathWidget` consuming static `BunkMathShared.xcframework`. Zero third-party Swift packages. Mirrors Room v1 schema and JSON backups, stores BYOK keys in Keychain, and falls back cleanly without App Group entitlements on Simulator. |
| `worker/` | Cloudflare Worker v2 (JavaScript, Vitest) | Optional stateless AI Vision proxy (`bunkmath-scanner`, `schemaVersion = 2`) supporting `transcribe-crops`, `repair-cells`, and `parse-timetable-image` with rate limits and a daily circuit breaker. |

---

## Build & Run

### Shared KMP XCFramework

Build this before opening or testing the iOS project:

```bash
./gradlew :shared:assembleBunkMathSharedDebugXCFramework
```

Outputs `shared/build/XCFrameworks/debug/BunkMathShared.xcframework`.

### Android

```bash
# Debug APK
./gradlew :app:assembleDebug

# Full CI verification suite
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:bundleRelease :app:verifyReleaseManifestNoDatatransport
```

`:app:verifyReleaseManifestNoDatatransport` enforces that transitive ML Kit Google Data Transport components remain stripped from the merged release manifest.

### iOS

Open the Xcode project (no paid Apple Developer account or App Group entitlement required for Simulator):

```bash
open iosApp/BunkMath/BunkMath.xcodeproj
```

Select the **`BunkMath`** scheme and an iPhone Simulator, then press **⌘R** to run or **⌘U** to test.

Run unit tests from the CLI (substitute `<SIM_UDID>` from `xcrun simctl list devices available`):

```bash
xcodebuild \
  -project iosApp/BunkMath/BunkMath.xcodeproj \
  -scheme BunkMath \
  -destination "platform=iOS Simulator,id=<SIM_UDID>" \
  CODE_SIGNING_ALLOWED=NO \
  test -only-testing:BunkMathTests
```

### Cloudflare Worker

```bash
# Run unit tests (Vitest)
npm --prefix worker test

# Deploy to Cloudflare Workers
cd worker && npx wrangler deploy
```

---

## Configuration

All keys below are optional for local debug builds and tests. Never commit real credentials or keystores.

### Android

- **Release signing** (`local.properties` or environment variables):
  - `BUNKMATH_KEYSTORE_PATH`
  - `BUNKMATH_KEYSTORE_PASSWORD`
  - `BUNKMATH_KEY_ALIAS`
  - `BUNKMATH_KEY_PASSWORD`
- **Optional Worker app token** (Gradle property or environment variable):
  - `bunkmath.appToken` (Gradle property) or `BUNKMATH_APP_TOKEN` (env var)

### Cloudflare Worker (`worker/wrangler.toml`)

Configure secrets via the Cloudflare Dashboard or `npx wrangler secret put <NAME>`:

- `GEMINI_API_KEY` — required for Gemini requests handled by the Worker.
- `APP_CLIENT_SECRET` — optional shared token check (`X-BunkMath-App-Token`).
- `FALLBACK_API_KEY`, `FALLBACK_BASE_URL`, `FALLBACK_MODEL` — optional OpenAI-compatible fallback provider.

### BYOK Gemini Key (In-App)

Optional user-supplied Gemini API keys are stored encrypted in **Android Keystore (`AES/GCM/NoPadding`)** or **iOS Keychain**, sent only via the `x-goog-api-key` header, and excluded from JSON backups.

---

## Notes & Docs

- **Releases:** Prebuilt Android APKs will be published on [GitHub Releases](https://github.com/ksvxydv/BunkMath/releases).
- **Android permissions:** `INTERNET` (used only for opt-in cloud repair/BYOK), `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, and `RECEIVE_BOOT_COMPLETED`.
- **More docs:** See [docs/PROJECT_SPEC.md](docs/PROJECT_SPEC.md), [docs/IOS_ROADMAP.md](docs/IOS_ROADMAP.md), and [docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md).
