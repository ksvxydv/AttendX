# BunkMath v1.2.0 Release Checklist

- **Branch:** `feat/scanner-v2` (do **not** merge into `main` until all manual physical-device checks below pass)
- **Version:** `versionName = "1.2.0"`, `versionCode = 3` (`app/build.gradle.kts`)
- **Base `main` commit:** `af87ef7` (untouched)
- **Pre-Phase-9 HEAD:** `14d80b9` (Phase 8)

---

## 1. Automated Release Gates (Verified)

| Gate | Command | Result | Status |
|---|---|---|---|
| **Worker v2 Vitest suite** | `npm --prefix worker test` | `11 passed (11)` (`worker.test.mjs`, 1 test file) | PASS |
| **Kotlin unit tests** | `./gradlew testDebugUnitTest assembleRelease` | `187 tests, 0 failures, 0 errors, 0 skipped` | PASS |
| **R8 production release build** | `./gradlew assembleRelease` | `BUILD SUCCESSFUL`; clean `minifyReleaseWithR8` & `lintVitalRelease` | PASS |
| **R8 instrumented suite** | `./gradlew -Pbunkmath.testBuildType=release connectedReleaseAndroidTest` | `6/6 passed` on `Medium_Phone_API_36(AVD) - 16` (`37.214s`) | PASS |
| **Room schema guardrail** | `git diff main -- app/schemas/` | Empty diff (schema `1.json` unchanged) | PASS |

### Key Unit Test Suites

- `DomainPurityTest`: `1/1` passed
- `FixtureIntegrityTest`: `5/5` passed
- `DeterministicParserScorecardTest`: `3/3` passed
- `PdfBoxGeometrySourceParityTest`: `2/2` passed
- `Phase6ScannerSessionAndReviewTest`: `5/5` passed
- `ImageGridDetectorTest`: `6/6` passed
- `ScannerClientContractTest`: `7/7` passed
- `ByokKeyStoreTest`: `2/2` passed

> **Test-only stabilization applied during Phase 9:** In `Phase6ScannerSessionAndReviewTest.kt`, added `awaitPhase { it.activeSemester != null }` before closing the in-memory Room DB to avoid a teardown race with `loadSemesterContextAsync()`, and initialized `PDFBoxResourceLoader.init(appContext)` in `setUp()` (passing `ApplicationContext` to `PdfBoxGeometrySource`) so test ordering cannot poison `GlyphList`. No production code was modified.

### MNNIT Deterministic Parser Scorecard

```text
SCORECARD | cse_abc | pages=[1, 2] | expected=63 | predicted=63 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=58 A=5 R=0
SCORECARD | cse_def | pages=[3, 4] | expected=63 | predicted=63 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=48 A=15 R=0
SCORECARD | ee      | pages=[5]    | expected=33 | predicted=33 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=29 A=4 R=0
SCORECARD | ece     | pages=[6, 7] | expected=62 | predicted=62 | F1=1.0000 | drift=0 | leak=0 | silentWrong=0 | G=51 A=11 R=0
```

### R8 Instrumented Tests (`Medium_Phone_API_36` / Android 16)

- `BunkMathReleaseSmokeTest#coldStart_initializesHiltGraphAndDarkModeShell` (`4.47s`) — PASS
- `BunkMathReleaseSmokeTest#subjectEditor_preservesInProgressInputAcrossRecreate` (`15.079s`) — PASS
- `BunkMathReleaseSmokeTest#glanceWidget_resolvesEntryPointSnapshotAndProvider` (`0.0s`) — PASS
- `BunkMathReleaseSmokeTest#backupCodec_roundTripsFullPayloadUnderR8Minification` (`0.001s`) — PASS
- `ImageOcrReleaseSmokeTest#mnnitRenderedImagesAndDegradedVariants_zeroSilentWrongUnderR8` (`16.873s`) — PASS
- `PdfBoxParityReleaseSmokeTest#mnnitPdf_parsesWithExactParityUnderR8MinificationWithinLatencyBudget` (`0.245s`) — PASS

---

## 2. Release APK Size Report

| Build Artifact | Exact Size | Notes |
|---|---|---|
| `app/build/outputs/apk/release/app-release.apk` (production R8) | **6,214,693 bytes (5.93 MiB)** | `versionCode = 3`, `versionName = "1.2.0"`, built via `./gradlew assembleRelease` (without `release-test-compat-rules.pro`) |
| `app/build/outputs/apk/release/app-release.apk` (test-compat R8) | 7,203,720 bytes (6.87 MiB) | Temporary output from `-Pbunkmath.testBuildType=release` (overwritten by clean production `assembleRelease` afterward) |

### Phase-by-Phase Size Summary

- **Phase 0 – Phase 7:** Per-phase APK sizes were not persisted in git history or repo documentation, so no historical byte figures are claimed here.
- **Phase 8 (`14d80b9`):** `6,214,693 bytes (5.93 MiB)` observed in workspace prior to the v1.2.0 version bump.
- **Phase 9 (v1.2.0 RC):** `6,214,693 bytes (5.93 MiB)` — **0-byte delta** vs. Phase 8.

---

## 3. Manual Physical-Device Checklist (Required Before Merging to `main`)

- [ ] **Install v1.2.0 release APK** (`app/build/outputs/apk/release/app-release.apk`, signed release build) over v1.1.0 and verify existing Room data, DataStore preferences, Glance widget, and scheduled alarms migrate cleanly.
- [ ] **Airplane-Mode Digital PDF Scan:**
  - Enable Airplane Mode (Wi-Fi + mobile data off).
  - Open Timetable Scanner and import the MNNIT digital PDF (and optionally a second vector PDF).
  - Confirm multi-chart/section detection completes on-device with zero network errors.
  - Confirm `PdfRenderer` source preview, `GREEN`/`AMBER`/`RED` chips, column-time editor (`HEADER_GAP`), and 1-tap `1x / 2x` lab weightage toggle work smoothly.
  - Confirm importing a selected section persists merged labs with the chosen weightage and leaves existing history intact.
- [ ] **Live Play Services ML Kit Photo / Screenshot Test:**
  - Disable Airplane Mode on a device with Google Play Services.
  - Test capturing a printed timetable via **ML Kit Document Scanner** (and verify fallback camera/gallery path works).
  - Test importing a crisp PNG timetable screenshot and a slightly degraded photo.
  - Confirm clean cells parse on-device and degraded/ambiguous cells are flagged `AMBER`/`RED` (never silently wrong `GREEN`).
  - Optional: trigger cloud repair on a `RED` cell and verify either Worker v2 response or encrypted BYOK Gemini key flow behaves accurately and surfaces degraded/429 messages without discarding on-device results.
- [ ] **Dark & Light Theme Cold-Start Check:**
  - Force-stop BunkMath in **Dark Mode** and cold-start from launcher — verify zero white flash (`Theme.BunkMath.Starting` + `values-night`).
  - Switch to **Light Mode**, force-stop, and cold-start — verify clean monochrome light launch and readable contrast across Today, Subjects, Timetable, Scanner Review, Calendar, Analytics, and Settings.
- [ ] **Rotation & Alarm Sanity:**
  - Rotate mid-edit inside `SubjectEditorScreen`, `SlotEditorBottomSheet`, and Scanner Review — confirm edits survive recreation.
  - Confirm Settings global lab weightage (`1x / 2x`) and per-slot (`1`/`2`/`3`) overrides round-trip through JSON Backup export/import.

---

## 4. Cloudflare Worker v2 Deploy Steps

From `worker/` (`worker/wrangler.toml`, `worker/worker.js`):

1. **Create Workers KV namespace (one-time):**
   ```bash
   cd worker
   npx wrangler kv namespace create BUNKMATH_CACHE
   ```
   Uncomment the `[[kv_namespaces]]` block in `worker/wrangler.toml` and insert the returned namespace `id`.
2. **Configure Wrangler secrets (never commit keys):**
   ```bash
   npx wrangler secret put GEMINI_API_KEY
   # Optional (do NOT enable on production until a build sending X-BunkMath-App-Token is released;
   # the token ships inside the APK and acts as an abuse speed bump, not authentication):
   npx wrangler secret put APP_CLIENT_SECRET
   npx wrangler secret put FALLBACK_API_KEY
   npx wrangler secret put FALLBACK_BASE_URL
   npx wrangler secret put FALLBACK_MODEL
   ```
3. **Verify `[vars]` in `worker/wrangler.toml`:**
   - `GEMINI_PRIMARY_MODEL`, `GEMINI_FALLBACK_MODEL`, `GEMINI_BASE_URL`
   - `CACHE_TTL_SECONDS`, `RATE_LIMIT_IP_PER_MIN`, `RATE_LIMIT_INSTALL_PER_MIN`, `DAILY_CIRCUIT_BREAKER_LIMIT`
   - Rate-limit and daily circuit-breaker counters are **best-effort** because Workers KV is not atomic (concurrent edge isolates can slightly exceed the configured threshold).
4. **Run tests and deploy:**
   ```bash
   npm test
   npx wrangler deploy
   ```
5. **Post-deploy smoke check:**
   - Confirm a request with `mode: "detect"` returns HTTP `400` (`invalid`).
   - Confirm a request carrying a PDF MIME/magic bytes is rejected.
   - Confirm `repair-cells` / `transcribe-crops` return the v2 envelope (`schemaVersion: 2`) and cache hits set `meta.cached: true`.

---

## 5. Final Merge Gate

Only after **all items in Section 3** pass on a physical device:
1. Merge `feat/scanner-v2` into `main`.
2. Tag `v1.2.0` and attach the signed `BunkMath-v1.2.0.apk`.
