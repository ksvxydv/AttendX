# Project Specification — Personal Attendance Tracker (Offline-First Android)

## 0. Project Identity & Customizations
- **App Name:** BunkMath
- **Package ID:** io.github.ksvxydv.bunkmath
- **Lab/Tutorial Weighting:** Integer units per slot (Lecture = 1, Tutorial = 1, Practical/Lab merges contiguous lab blocks into one slot with a configurable global default of `1x` or `2x` in Settings DataStore + Backup, per-slot `1`/`2`/`3` override in `SlotEditorBottomSheet` & `EditDraftSlotSheet`, and a 1-tap `1x / 2x` toggle on the Scanner Review Screen)
- **Custom Differentiators (Beyond SilverBook Baseline):**
  1. Per-subject target percentage override (falls back to semester default, e.g., 75%).
  2. Excused Leave status (`EXCUSED` for medical/duty leave) with per-semester policy toggle (`COUNT_AS_PRESENT`, `COUNT_AS_ABSENT`, `EXCLUDE`) that updates stats retroactively without data migration.
  3. Semester-End Projection Engine: calculates remaining skippable classes until semester end using the active timetable minus holidays.
  4. Holiday date ranges + one-tap "Mark Whole Day Cancelled".

## 1. Product Scope (Single-User, Offline-First)
Replicate core daily attendance-tracking workflows cleanly from scratch with 100% original UI, code, and branding:
- **Today Dashboard:** Overall attendance summary ring, today's scheduled classes, unmarked past-class catch-up banner, one-tap `Present` / `Absent` / `Cancelled` / `Excused` marking, live safe-skip / must-attend badge per subject, optional one-tap `Join Meeting` link, and "Add Extra Class" bottom sheet.
- **Subjects:** Add/edit/archive subjects with color tag, instructor, optional meeting URL, optional target override, and Mid-Semester Baseline entry (attended/total units logged before app setup).
- **Timetable:** Weekly grid/list editor supporting Lectures, Tutorials, and Labs with integer `units` and room numbers. Editing or removing a slot closes the old slot (`effectiveToEpochDay`) rather than deleting it, while unused future slots (effective today or later with zero recorded attendance) may be replaced or deleted cleanly—preserving all historical attendance records.
- **Calendar History:** Tap any past date to view/edit records, mark whole day cancelled, or manage Holiday ranges.
- **Notifications:** Class-end reminder with inline `Present` / `Absent` / `Cancelled` action buttons (marks directly in DB without launching the app) + direct `Join Meeting` action when URL is set.
- **Home Screen Widget:** Jetpack Glance widget showing overall percentage and today's remaining classes.
- **Analytics:** Per-subject attendance trend line charts (weekly/monthly) + Semester-End Projection breakdown.
- **Semester Archive & Backups:** Switch/archive semesters cleanly; automatic Android Auto Backup + manual versioned JSON export/import via system file picker.
- **Timetable Scanner (Opt-In, v1.2.0):**
  - **Digital PDFs:** Parsed **100% on-device and offline** via `PdfBox-Android` (works in Airplane Mode; PDFs are never uploaded).
  - **Photos / Screenshots:** On-device **ML Kit Document Scanner** (with `TakePicture` fallback) + **ML Kit OCR** paired with pure-Kotlin grid detection and quality gating. Note: Google Play Services ML Kit Document Scanner outputs JPEG/PDF captures (API constraint); screenshots and gallery images remain lossless PNG on-device.
  - **Review & Persistence:** Persistent `ScanSession` cache, side-by-side `PdfRenderer` source preview, confidence chips (`GREEN` / `AMBER` / `RED`), editable column-time map, live `ReviewAnalyzer` overlap/duplicate checks, and 1-tap `1x / 2x` lab weightage toggle.
  - **Optional Cloud Repair:** Strictly user-triggered repair of `RED`-flagged cells/crops via Worker v2 (`repair-cells` / `transcribe-crops`) or a user-provided encrypted BYOK Gemini API key (Android Keystore `AES/GCM/NoPadding`). On-device results are always shown first; Worker failures never discard local results.
- **Out of Scope:** No Firebase, no user accounts, no cloud sync, no analytics/telemetry, no timetable sharing codes.

## 2. Tech Stack & Package Architecture
- **Language & UI:** Kotlin, Jetpack Compose (Material 3, Light & Dark theme), Navigation Compose.
- **SDK Targets:** `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`.
- **DI & Persistence:** Hilt, Room (SQLite with `JournalMode.TRUNCATE`), DataStore Preferences, `kotlinx.serialization`, `java.time`.
- **Opt-In Scanner & Networking:** `PdfBox-Android` (on-device PDF geometry), Play Services ML Kit Document Scanner & OCR (on-device photo/screenshot path), OkHttp (optional Worker v2 repair / BYOK only), Android Keystore `AES/GCM/NoPadding` (`ByokKeyStore`).
- **Background & Widget:** `AlarmManager` (opportunistic exact + inexact fallback), WorkManager, Jetpack Glance.
- **Charts:** Vico (Compose Material 3).
- **Module Structure:** Single `:app` Gradle module with strict package boundaries:
  - `domain/` — PURE Kotlin only. ZERO `android.*`, `androidx.*`, Room, `data.*`, `ui.*`, or `platform.*` imports. Models, `AttendanceCalculator`, `TimetableExpander`, `ProjectionEngine`, policies, and deterministic `domain/scan/` engine + `ReviewAnalyzer`.
  - `data/` — Room database, entities, DAOs, mappers, single `AttendanceRepository`, DataStore, versioned JSON backup serializer, and opt-in `data/scan/` (`PdfBox` adapter, ML Kit OCR / grid pipeline, `ScanSession` store, Worker v2 `ScannerClient`, `ByokKeyStore`).
  - `ui/` — Feature packages (`today/`, `subjects/`, `timetable/`, `calendar/`, `analytics/`, `settings/`, `semester/`), each containing `Screen`, `ViewModel`, `UiState` (scanner import & review live under `timetable/`).
  - `platform/` — `AlarmScheduler`, `NotificationHelper`, `BroadcastReceiver`s, Glance `AttendanceWidget`, WorkManager workers.

## 3. Data Model (Room — UUIDs Everywhere)
All primary keys are UUID strings. Every mutable entity carries `updatedAt: Long` (epoch millis). Room must set `exportSchema = true`.
1. `SemesterEntity`: `id`, `name`, `startDateEpochDay`, `endDateEpochDay`, `defaultTargetPercent` (1..100, default 75), `excusedPolicy` (`COUNT_AS_PRESENT`, `COUNT_AS_ABSENT`, `EXCLUDE`), `isActive`, `updatedAt`.
2. `SubjectEntity`: `id`, `semesterId`, `name`, `code?`, `colorArgb`, `targetPercentOverride?`, `instructorName?`, `meetingUrl?`, `isArchived`, `updatedAt`.
3. `SubjectBaselineEntity`: PK `(subjectId, componentType)`, `attendedUnits`, `totalUnits`, `updatedAt`.
4. `TimetableSlotEntity`: `id`, `subjectId`, `componentType`, `units` (>= 1), `dayOfWeek` (1..7), `startTimeMinutes`, `endTimeMinutes`, `roomNumber?`, `effectiveFromEpochDay`, `effectiveToEpochDay?`, `updatedAt`.
5. `AttendanceRecordEntity`: `id`, `subjectId`, `componentType`, `slotId?`, `dateEpochDay`, `status` (`PRESENT`, `ABSENT`, `CANCELLED`, `EXCUSED` — never store `UNMARKED`), `unitsSnapshot`, `note?`, `updatedAt`. Constraint: `UNIQUE(slotId, dateEpochDay)`.
6. `HolidayEntity`: `id`, `semesterId`, `startDateEpochDay`, `endDateEpochDay`, `label`, `updatedAt`.

## 4. Domain Math & Projection Engine (Pure Long Integer Arithmetic)
- `P` = baseline attended + `PRESENT` (+ `EXCUSED` if `COUNT_AS_PRESENT`)
- `A` = baseline missed + `ABSENT` (+ `EXCUSED` if `COUNT_AS_ABSENT`)
- `T` = effective target percent (`1..100`)
- On-track check: `(P * 100L) >= (T.toLong() * (P + A))`
- If `T == 100`: `A == 0` -> `Safe(0)`, `A > 0` -> `ImpossibleToRecover`
- Else if on-track: `canSkipUnits = ((P * 100L) / T) - (P + A)`
- Else: `mustAttendUnits = (((T.toLong() * (P + A)) - (P * 100L)) + (100L - T) - 1L) / (100L - T)`
- `TimetableExpander`: expands active slots over `[fromEpochDay, toEpochDay]` excluding `HolidayEntity` dates.
- `ProjectionEngine`: `E = P + A + remainingScheduledUnits`; `requiredP = (T * E + 99L) / 100L`; `maxPossibleP = P + remainingScheduledUnits`.

## 5. Android Platform Guardrails
1. Single Write Path: All writes go through `AttendanceRepository.mark(...)`, which triggers `AttendanceWidget().updateAll(context)` and `AlarmScheduler.scheduleNextAlarm()`.
2. Single Read Source: Dashboard, Analytics, Widget, and Notifications all read through shared domain calculators.
3. Alarms: Chain only the single next upcoming class-end alarm. Use `setExactAndAllowWhileIdle` if permitted, else `setAndAllowWhileIdle`. NEVER declare `USE_EXACT_ALARM`. Re-arm on app launch, `BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED`, `MY_PACKAGE_REPLACED`, and exact-alarm permission changes.
4. Notification actions: `Present`/`Absent`/`Cancelled` go to a non-exported `BroadcastReceiver` with `goAsync()` (idempotent on `slotId + dateEpochDay`). `Join Meeting` MUST use `PendingIntent.getActivity` with `ACTION_VIEW` directly.
5. Backup: Room `JournalMode.TRUNCATE`, `data_extraction_rules.xml` + `backup_rules.xml` (exclude `androidx.work.workdb`), plus atomic versioned JSON export/import (`schemaVersion = 1`) via SAF.
6. Privacy & Network Boundary: BunkMath's own code contains no analytics or telemetry SDKs. Core attendance tracking makes zero network calls. The Google Data Transport (CCT) backend components pulled in transitively by ML Kit (`com.google.android.datatransport:transport-backend-cct:2.3.3`) — `TransportBackendDiscovery`, `JobInfoSchedulerService`, and `AlarmManagerSchedulerBroadcastReceiver` — are removed from the merged manifest via `tools:node="remove"` (guarded by the `verifyReleaseManifestNoDatatransport` Gradle task). Document Scanner and OCR run through Google Play services under Google's terms. `INTERNET` is declared exclusively for optional, user-triggered cloud repair of `RED`-flagged scanner cells/crops or user-provided encrypted BYOK Gemini API calls; digital PDFs are never uploaded.
   - App-declared permissions: `INTERNET`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`.
   - Library-injected permissions (merged manifest): `WAKE_LOCK` (`androidx.work:work-runtime:2.12.0`), `ACCESS_NETWORK_STATE` (`androidx.work:work-runtime:2.12.0`, `com.google.android.datatransport:transport-backend-cct:2.3.3`), `FOREGROUND_SERVICE` (`androidx.work:work-runtime:2.12.0`), and `io.github.ksvxydv.bunkmath.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (`androidx.core:core:1.18.0`).
