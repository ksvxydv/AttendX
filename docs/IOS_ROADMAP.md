# BunkMath iOS Roadmap (Kotlin Multiplatform)

Branch baseline: `feat/kmp-shared-module` branched from `main` (`d141194`, one test-race fix commit ahead of tag `v1.3.0` at `67f844f`).
Android app behavior and Room schema (`app/schemas/`) remain unchanged.

---

## Phase 1 — `:shared` KMP Module Extraction (Complete)

### Module Setup
- Added `:shared` module using:
  - `org.jetbrains.kotlin.multiplatform` (`2.3.20`)
  - `com.android.kotlin.multiplatform.library` (`9.0.1`) — native AGP 9 KMP library plugin
- Targets: `android` (JVM 21, `compileSdk = 36`, `minSdk = 26`), `iosArm64()`, `iosSimulatorArm64()`
- Outputs a static `XCFramework` named **`BunkMathShared`**:
  `shared/build/XCFrameworks/debug/BunkMathShared.xcframework` (`ios-arm64`, `ios-arm64-simulator`)
- **Zero external runtime dependencies** in `commonMain` (pure Kotlin stdlib only).
- `:app` consumes `implementation(project(":shared"))` with identical package names (`io.github.ksvxydv.bunkmath.domain.*`).

### Moved to `shared/src/commonMain/kotlin/io/github/ksvxydv/bunkmath/domain/` (53 files)
- **Models & enums (`domain/model/`):** `DomainModels.kt`, `Enums.kt`
- **Attendance & planning core:** `AttendanceCalculator.kt`, `OverallSummaryUseCase.kt`, `PercentFormatter.kt`, `ProjectionEngine.kt`, `TimetableExpander.kt`, `DayToneCalculator.kt`, `AttendanceSimulator.kt`, `LeavePlanner.kt`, `AttendanceTrendCalculator.kt`, `AttendanceReportFormatter.kt`, `MeetingUrlParser.kt`, `TimetableImportMapper.kt`, `DomainLayer.kt`
- **Pure-Kotlin date helper (new):** `EpochDayCalendar.kt` — proleptic Gregorian civil-date math (Howard Hinnant's algorithm) with fixed English short month/weekday names (`Locale.US`/`Locale.ENGLISH` parity) and zero `java.time` dependency
- **Scanner models & hygiene (`domain/scan/`):** `AiTimetableModels.kt`, `CellGrid.kt`, `CellRepair.kt`, `ColumnModel.kt`, `Confidence.kt`, `ParsedBlock.kt`, `Provenance.kt`, `ReviewAnalyzer.kt`, `RoomNameSanitizer.kt`, `ScanDiagnosticExporter.kt`, `ScanResult.kt`, `ScannerError.kt`, `SlotKey.kt`, `SubjectNameNormalizer.kt`
- **Deterministic timetable parser (`domain/scan/engine/`):** all 12 engine files (`AiTimetableValidator`, `CellBlockParser`, `ColumnModelBuilder`, `DeterministicTimetableParser`, `GridBuilder`, `HeaderTimeParser`, `HoursInvariantChecker`, `LegendParser`, `LunchDetector`, `PageStitcher`, `SectionFilter`, `SlotAssembler`)
- **PDF geometry models & classifier (`domain/scan/geometry/`):** `PageGeometry.kt`, `PdfPageClassifier.kt`, and `PdfGeometryModels.kt` (new, split from `PdfGeometrySource.kt`: `PdfErrorKind`, `PdfPageMetadata`, `ExtractedPdfPage`, `PdfDocumentGeometry`, `PdfExtractionResult`, `PdfGeometryLimits`)
- **Image grid detectors & pipeline (`domain/scan/image/`):** all 8 files (`BorderlessCardGridDetector`, `CellOcrSource`, `ColorImage`, `GrayscaleImage`, `ImageGridDetector`, `ImageQualityGate`, `ImageTimetablePipeline`, `TransposedTableDetector`)

### JVM-Only Replacements Applied in `commonMain`
| Previous JVM API | Pure-Kotlin Replacement |
|---|---|
| `java.time.LocalDate`, `YearMonth`, `DayOfWeek`, `DateTimeFormatter`, `TemporalAdjusters`, `TextStyle` | `EpochDayCalendar` |
| `java.util.Locale` (`lowercase(Locale.ROOT/US)`, `uppercase(Locale.ROOT)`) | Stdlib locale-independent `.lowercase()` / `.uppercase()` |
| `String.format(...)` (`AttendanceSimulator`, `ReviewAnalyzer`, `HeaderTimeParser`, `ScanDiagnosticExporter`) | String interpolation, `padStart`, integer rounding (`roundToLong`) |
| `java.net.URI` / `URISyntaxException` (`MeetingUrlParser`) | Pure-Kotlin RFC authority / port / IPv6 / char validator |
| `Map.toSortedMap()` (`ScanDiagnosticExporter`) | `.entries.sortedBy { it.key }.associate { it.key to it.value }` |
| `Map.putIfAbsent` (`TimetableImportMapper`, `LegendParser`) | `if (key !in map) map[key] = value` |
| `System.arraycopy` (`ColorImage`, `GrayscaleImage`) | `IntArray.copyInto` / `ByteArray.copyInto` |
| `Math.toRadians` (`ImageGridDetector`) | `deg * (kotlin.math.PI / 180.0)` |

### Verified Phase 1 Baseline
- `:shared:compileKotlinIosSimulatorArm64` + `:shared:linkDebugFrameworkIosSimulatorArm64` — **PASS**
- `:shared:compileKotlinIosArm64` + `:shared:linkDebugFrameworkIosArm64` + `:shared:assembleBunkMathSharedDebugXCFramework` — **PASS**
- `:app:testDebugUnitTest` — **298 / 298 passed** (`0 skipped, 0 failed, 0 errors`), including updated `DomainPurityTest` (guards both `shared/src/commonMain` for zero `java.*`/`javax.*`/`android.*`/`androidx.*` and `app/.../domain` for zero `android.*`/`androidx.*`/`dagger.*`/`javax.inject.*`)
- MNNIT 4-chart scorecard (`DeterministicParserScorecardTest`):
  - `cse_abc` (p.1–2): `63/63 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=58 A=5 R=0`
  - `cse_def` (p.3–4): `63/63 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=48 A=15 R=0`
  - `ee` (p.5): `33/33 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=29 A=4 R=0`
  - `ece` (p.6–7): `62/62 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=51 A=11 R=0`
- `:app:lintDebug`, `:app:assembleRelease`, `:app:verifyReleaseManifestNoDatatransport` — **PASS**
- `app/schemas/` — **untouched** (zero diff)

---

## What Remains Android-Specific (in `:app`)

1. **JVM-bound `domain/` boundary files (2 files, intentionally left in `:app`):**
   - `domain/MidnightDelayCalculator.kt` — uses `java.time.Duration`, `ZoneId`, `ZonedDateTime` (only consumed by Android `MidnightWidgetWorker`).
   - `domain/scan/geometry/PdfGeometrySource.kt` — `java.io.InputStream`-based extractor interface referencing `PdfGeometryLimits` from `:shared`.
2. **Persistence & Data (`data/`):**
   - Room database (`BunkMathDatabase`, entities, DAOs, type converters, `EntityMappers`)
   - DataStore preferences (`SettingsPreferences`)
   - JSON backup codec & SAF document IO (`BunkMathBackupCodec`, `BackupDocumentIO`, `BackupManager`)
   - Hilt DI modules (`DatabaseModule`, `NetworkModule`)
   - `PdfBoxGeometrySource` (on-device digital PDF geometry)
   - `MlKitOcrSource`, `DocumentScannerHelper`, `LocalImageRasterizer`, `AndroidBitmapGrayscale`
   - `ScannerClient` (OkHttp -> Worker v2 / BYOK Gemini), `ByokKeyStore` (Android Keystore `AES/GCM/NoPadding`)
   - `ScanSessionStore`, `MediaPreprocessor`
3. **Platform Services (`platform/`):**
   - `AlarmScheduler`, `ClassEndAlarmReceiver`, `AlarmRescheduleReceiver`, `AlarmWatchdogWorker`, `NextClassEndFinder`
   - `NotificationHelper`, `NotificationActionReceiver` (inline `Present`/`Absent`/`Cancelled` + `Join Meeting`)
   - Glance home-screen widget (`AttendanceWidget`, `MidnightWidgetWorker`, `WidgetSnapshotLoader`, `GlanceWidgetSyncTrigger`)
   - `MonochromeReportRenderer` (Android `PdfDocument` + `Canvas` PNG renderer consuming `AttendanceReportData`)
4. **UI (`ui/`):**
   - All Jetpack Compose Material 3 screens, ViewModels, Navigation Compose, and Vico charts.

---

## Phase 2 — Native iOS Adapters & Persistence (Complete)

Implemented natively in `iosApp/BunkMath/` on top of `:shared` (`BunkMathShared.xcframework`), keeping Android's Room schema (`app/schemas/`), `:app`, and `:shared` untouched.

- [x] **SQLite3 Persistence & Room v1 Parity (`BunkMathDatabase`, `BunkMathRepository`)**
  - [x] Native SQLite3 schema mirroring Android Room v1 tables (`semesters`, `subjects`, `subject_baselines`, `timetable_slots`, `attendance_records`, `holidays`) stored in Application Support.
  - [x] Repository invariants matching Android (`BunkMathRepository`, `BunkMathRepository+Import`) with transactional timetable import, slot replacement/closing, and atomic bulk day undo tokens.
  - [x] Interchangeable v1 `.json` backup/restore codec (`BunkMathBackupCodec`, `IOSBackupManager`) with safety snapshot undo.
- [x] **PDFKit On-Device Vector Extractor (`PDFKitGeometryExtractor`)**
  - [x] Top-left normalized coordinate extraction via `PDFKit` feeding `:shared`'s `DeterministicTimetableParser` offline.
- [x] **Apple Vision OCR & Document Capture (`VisionImageOcrExtractor`, `DocumentCameraPicker`)**
  - [x] On-device `VNRecognizeTextRequest` OCR and native document camera capture.
  - [x] Anonymized diagnostic export reusing `:shared`'s `ScanDiagnosticExporter`.
- [x] **Cloud Repair & BYOK Security (`IOSScannerClient`, `IOSKeychainStore`)**
  - [x] Native `URLSession` client targeting Worker v2 (`parse-timetable-image`) and direct BYOK Gemini (`x-goog-api-key` header only, never URL query).
  - [x] Native iOS Keychain storage for BYOK API keys.
  - [x] All AI-parsed slots validated through `:shared`'s `AiTimetableValidator` (never emits `GREEN`).
- [x] **Local Notifications, WidgetKit & Report Export**
  - [x] `IOSNotificationManager` + `NotificationSchedulePlanner` using `UNUserNotificationCenter` with `Present`/`Absent`/`Cancelled` interactive actions, semester/holiday awareness, and strict iOS 64-pending-notification cap.
  - [x] `BunkMathWidget` (`WidgetKit` extension supporting `.systemSmall` and `.systemMedium`) reading atomic `WidgetSnapshot` JSON via App Group `group.io.github.ksvxydv.bunkmath` when provisioned, with fallback to Application Support / `UserDefaults` so free/Simulator builds work without entitlements.
  - [x] Monochrome `AttendanceReportExporter` backed by `:shared`'s `AttendanceReportFormatter`.

> **Follow-up note (not required for v1 iOS parity):** Consolidating persistence onto `androidx.room:room-runtime` KMP + Ktor remains an optional future refactor; today's native SQLite3 + `URLSession` adapters achieve full data/backup/scanner parity with zero third-party Swift packages.

---

## Phase 3 — Native SwiftUI App & WidgetKit (Complete)

**Chosen path:** Native **SwiftUI** consuming `:shared` via `BunkMathShared.xcframework` (zero third-party Swift packages, zero compiler warnings under `SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`).

| Criterion | SwiftUI (Chosen) | Compose Multiplatform (CMP) |
|---|---|---|
| Native look, haptics, sheets, scroll physics | Best-in-class iOS feel, Dynamic Type, VoiceOver | Good, but requires ongoing platform polish |
| Code reuse from `:shared` | 100% of attendance math, calendar, report & scanner domain logic | High (also shares Compose UI) |
| WidgetKit | Native SwiftUI (`BunkMathWidgetExtension`) | Still requires SwiftUI for WidgetKit |
| Binary size & startup time | Smallest, fastest (zero Skiko/Skia overhead) | Larger iOS binary |

### Completed Phase 3 Steps
- [x] Created `iosApp/BunkMath/BunkMath.xcodeproj` consuming `BunkMathShared.xcframework` with `BunkMath`, `BunkMathWidgetExtension`, `BunkMathTests`, and `BunkMathUITests` targets.
- [x] Built core native SwiftUI screens in **Obsidian Dark** and **Monochrome Light** (`#111215` primary ink, zero blue/cyan tint):
  - Onboarding, Today Dashboard (+ extra class sheet, quick calendar, bulk catch-up & undo), Subjects (+ baseline & editor), Timetable (+ 2-tier scanner import & review UI), Analytics (What-If Simulator + Leave Planner + Trends), and Settings (backup export/import, lab weightage, reminders, appearance, BYOK).
- [x] Built monochrome Home Screen widget (`systemSmall` + `systemMedium`) with automatic timeline reloads on store mutations and app foreground, plus midnight and next-class-end refresh entries.
- [x] Verified cross-platform test gates:
  - iOS (`BunkMathTests`): **36 / 36 passed**, 0 failures, 0 Swift compiler warnings.
  - Android (`:app:testDebugUnitTest`): **298 / 298 passed**, `DomainPurityTest` green, MNNIT 4-chart `F1 = 1.0000` (`drift=0`, `leak=0`, `silentWrong=0`).
  - Worker (`npm --prefix worker test`): **24 / 24 passed**.
  - Android release/lint: `:app:lintDebug`, `:app:assembleRelease`, `:app:verifyReleaseManifestNoDatatransport` — **BUILD SUCCESSFUL**; `app/schemas/` unchanged.

### Remaining Release / Distribution Steps
- [ ] Add macOS GitHub Actions CI job building `:shared:assembleBunkMathSharedDebugXCFramework` and running `iosApp` Simulator build/tests alongside Android CI.
- [ ] Enroll Apple Developer Team & enable App Group `group.io.github.ksvxydv.bunkmath` capability on device builds so the main app and widget share a live App Group container on physical iPhones (Simulator builds work out of the box via the automatic container fallback).
- [ ] TestFlight internal beta verifying offline Airplane Mode PDF scan, backup round-trip (Android → iOS → Android), WidgetKit refresh, and notification actions.

---

## Build & Run Instructions (Xcode / CLI)

1. **Build the KMP XCFramework (required once after changing `:shared`):**
   ```bash
   ./gradlew :shared:assembleBunkMathSharedDebugXCFramework
   ```
2. **Open in Xcode:**
   ```bash
   open iosApp/BunkMath/BunkMath.xcodeproj
   ```
   Select scheme **`BunkMath`** and an iOS Simulator (e.g., **iPhone 18 Pro**), then press **⌘R** to run (or **⌘U** for unit tests). No paid Apple Developer account or App Group entitlement is required for Simulator builds.
3. **CLI Build & Unit Tests:**
   ```bash
   xcodebuild \
     -project iosApp/BunkMath/BunkMath.xcodeproj \
     -scheme BunkMath \
     -destination 'platform=iOS Simulator,name=iPhone 18 Pro' \
     test -only-testing:BunkMathTests
   ```
4. **Full Cross-Platform Verification Gate:**
   ```bash
   npm --prefix worker test
   ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:verifyReleaseManifestNoDatatransport
   git diff main -- app/schemas/   # must be empty
   ```
5. **Validate Xcode project format after structural edits:**
   ```bash
   /Applications/Xcode.app/Contents/Developer/usr/bin/xcprojformatter --update iosApp/BunkMath/BunkMath.xcodeproj
   ```
