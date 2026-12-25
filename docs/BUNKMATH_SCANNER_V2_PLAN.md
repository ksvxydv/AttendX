# BunkMath Scanner v2: Root-Cause Review and Execution Plan

Hand this file to Antigravity one phase at a time. Do not start phase N+1 until phase N's gate is green.

## 0. Measured facts about the MNNIT PDF (probed with pdfplumber)

- The PDF is a vector PDF (Google Docs/Skia). It has embedded fonts, 7 pages, 0 images, and 24 to 40 ruling lines per page. It has a real text layer and exact geometry.
- The lunch column is a tall merged cell with no horizontal rules between day rows. This is detectable from geometry:
  - CSE A/B/C (page 1): lunch is x 339.5 to 374.5, header "12:00-13:00", only 35 pt wide.
  - CSE D/E/F (page 3): lunch is x 337.5 to 391.5, header "12:00-13:00".
  - ECE (page 6): lunch is x 369.5 to 409.5, header "12:00-13:00".
  - EE (page 5): lunch is x 452.5 to 517.5, which is **13:00 to 14:00**. It is not 12:00 to 13:00 as in the other charts. Never hardcode the lunch hour.
- Column widths are non-uniform. This is why a vision model drifts.
- Stacked sections are plain text lines inside one cell. There are no inner rules.
- Friday overflows to the next page in both CSE charts. The code lines are on the first page and the section/room/instructor tails are on the next. Pairing orphan codes with tails first-in-first-out, then checking the legend, resolved every case in the draft run.
- Source defects the parser must flag and not hide:
  - `CSEGS6`, `CSF CSNB2.`, `CSN13400(L))`, `ECASEW10`.
  - Legend key `RAM` vs cell `RAMA`.
  - The ECE header labels the last column `18:00-19:00`, but it sits at the 17:00 position after 16:00-17:00.
  - The legend is two-column and its text interleaves. Parse it by coordinates, not by text order. `IND: Dr. Indu / Dohare` is split across lines.
  - The EE and ECE legends have no keys for `RT` and `HIN`.
- Draft run on the geometry-based prototype:
  - 63 slots for CSE A/B/C and 63 for CSE D/E/F.
  - 32 for EE and 62 for ECE.
  - Weekly-hours invariant (legend `(nL,mP)` vs counted hours): 0 mismatches for CSE A/B/C and ECE. Three mismatches need human checks (see Phase 0).

## 1. Why a free-tier vision LLM on raw PDFs cannot reach about 100%

1. Column identity is positional, and the model has no ruler. A narrow lunch column or one blank cell shifts the rest of the row by one hour. A shifted slot is still a valid time, so no regex can catch it.
2. Exact glyph coordinates and rules are thrown away. The Android client also re-encodes crisp PNGs as lossy JPEG (85, 72, 60, 68 at 2048 then 1600 px).
3. One call does OCR, grid localization, section filtering, legend join and normalization together. Errors multiply.
4. Stacked-section ownership is a line-grouping problem. Text parsing solves it. Vision does not.
5. Free-tier quota and silent model fallback make the target move, so a golden test cannot be stable.
6. There is no uncertainty channel. Slots carry no cell text, bbox, page or confidence.

## 2. Scanner flaws found

### worker.js

- `dailyGrid` is never validated. `postProcessExtract` ignores it, so the anchoring in the prompt is unenforced.
- If `JSON.parse` fails, the catch returns raw model text with HTTP 200. Post-processing, including the section-leak filter, is skipped.
- `finishReason` is never checked, so truncated JSON passes through.
- The leak filter only drops slots and works on model-written text. A cell containing both `CSA` and `CSB` lines passes.
- A fallback to flash-lite returns 200 with an `X-BunkMath-Model` header the app never reads.
- A 429 does not parse Google's retry or quota details, so minute and daily limits are indistinguishable.
- Detect and extract both send the full PDF, which doubles quota use.
- The API key is in the URL query string.
- Auth is a static header, so anyone with the APK can drain the quota.
- There is no cache, even though a whole branch uploads the same PDF.
- Lab merging keys on subject only, and no `units` are emitted.
- There is no telemetry.

### Android

- **P0:**
  - Process death re-runs `startScan` and burns 2 Worker calls.
  - A silent route-decode failure leaves an infinite spinner.
  - The fake 2.2 s progress ticker.
  - JSON encoding of up to 12 MB on `Dispatchers.Main`.
  - A PDF of 9 to 12 MiB allocates about 40 MiB and always fails.
  - The scanner is uncommitted.
- **P1:**
  - An unknown `componentType` silently becomes `LECTURE`.
  - Overlap and duplicate warnings are hardcoded after edits.
  - `units = 1` is hardcoded and labs are not merged.
  - Three different duplicate keys exist.
  - `domain` imports `data`, and `DomainPurityTest` misses it.
  - There is no source preview in Review.
  - A 429 says "wait a minute" even when the daily quota is gone.
- **P2:**
  - The mislabeled "Try Again" button.
  - "Import 0 Classes" copy.
  - Palette drift.
  - 12 stream opens per image.
  - The 480 ms pop delay.

## 3. Rest of the app by severity

### P0

- A frozen `todayEpochDay` in 6 ViewModels.
- Alarm chain:
  - `ClassEndAlarmReceiver` has no `try/catch`, so one exception kills all future reminders.
  - `NextClassEndFinder`'s strict `<` skips a second class that ends at the same minute.
- Archived subjects inflate overall % on Today, Analytics and the Widget, and the three disagree on semester bounds and formatting.
- `markDayCancelled` overwrites real marks with no undo.
- Backup restore is non-atomic. DataStore is restored after the Room transaction commits. Backup also omits `themeMode` and favorites, allows 0 active semesters, and rejects unknown keys.
- There are no instrumented tests and no R8-minified verification.

### P1

- `remember` instead of `rememberSaveable` in the editors and dialogs, so rotation wipes edits.
- `saveSubject` makes 4 non-transactional writes with no double-tap guard and no `try/catch`.
- A duplicate `SettingsViewModel`.
- No `values-night` theme, so Dark Mode flashes white at cold start.
- Lab weighting drift (`PROJECT_SPEC` says 2, the enum says 1).
- The `DomainPurityTest` hole.
- Case-sensitive meeting-URL parsing duplicated in 3 places.
- The `favoriteToggles` race and `delay(80)` optimistic clearing.
- Partial days shown as green.
- The README claims "100% offline" while `INTERNET` is declared.
- The Worker can be drained by anyone.

### P2

- Invisible `#0F1011` swatch.
- Hardcoded colors.
- Locale formatters.
- `hashCode` notification IDs.
- `HoldToConfirmButton` in a dialog.
- Unused marker files.

## 4. Target architecture: geometry first, grammar second, LLM last

```
Source -> classify -> vector PDF -> words + ruling lines --\
                   -> image/scan -> rectify -> grid -> OCR -+--> CellGrid
CellGrid -> CellBlockParser (closed vocabulary) -> LegendParser (by coordinates)
         -> validators (legend instructor, weekly hours) -> SectionFilter
         -> SlotAssembler (merge labs) -> confidence tiers -> Review UI with source overlay
[optional] text-only LLM repair for RED cells
```

### 4.1 Native PDF path (on-device, zero quota)

Why on-device: Workers Free allows 10 ms CPU per request, which is far too little to parse a PDF. On-device also keeps the offline-first promise.

**Library (Locked)**
- **Locked:** `PdfBox-Android` (`com.tom-roush:pdfbox-android`, Apache-2.0, pure Java, 16KB page-size safe), behind a `PdfGeometrySource` interface. A `PDFGraphicsStreamEngine` subclass captures ruling lines. Skip the PDFium bake-off. Avoid MuPDF (AGPL).
- Use `PdfRenderer` (platform) only for page thumbnails in Review.

**Algorithm**
1. Merge glyphs into words and lines.
2. Collect axis-aligned segments and snap them with 2 pt tolerance.
3. Header band: at least 6 time tokens. Join wrapped fragments per column. Assign tokens to columns by centre x.
4. Columns come from vertical rules that span the header.
5. Lunch column: the column whose interior has no horizontal day-row rules, or one that is much narrower. It never produces slots. Its hour comes from its header.
6. If header labels are not a contiguous hour sequence, derive times by position and raise `HEADER_GAP`. The UI shows one editable "column to time" map.
7. If a PDF has no rulings, cluster header x-positions and mark the whole result AMBER.
8. Rows come from horizontal rules. The day comes from the first column's concatenated letters, prefix-matched.
9. Page stitching:
   - A page with no header whose vertical rules match the previous table within 3 pt is a continuation.
   - Append its text to the last row's cells, column by column.
   - Pair orphan codes (no tail) first-in-first-out with the tails after the break.
   - If there are no orphans and a tail appears, append it to the last block and flag it.
10. Block parsing: split each cell at course tokens (`CODE(type)`, tolerant of `))`, `Elective-1`, and glued section or batch tokens). The tail is `[SECTION] [ROOM] [, INSTRUCTOR]`, using vocabulary from the document itself.
11. Fused tokens (`CSEGS6`) are split by known section prefix and flagged AMBER.
12. Section and batch discovery replaces the old `detect` LLM call.
13. Legend: parse by coordinates, not by text order. Fuzzy-match initials (`RAMA` to `RAM`) and flag AMBER.
14. Validators:
    - Cell instructor must equal the legend's (course, section) instructor, or the block is RED.
    - Counted weekly hours per course/type/section vs legend `(nL, mP)`. A mismatch is a warning, never a reason to move a class.
15. Merge adjacent same-course/type/section/room hour cells into one session. A merged lab is one slot.

**Scanned vs vector, per page**
- Vector page: at least 150 positioned chars, at least 4 header hits, at least 6 columns.
- Scanned page: a page-sized image with few chars.
- OCR'd PDF: invisible text over a page image. Treat it as an image page and use the hidden text only as hints.
- Garbled text layer: the header regex fails, so route to the image path.

### 4.2 Photo and screenshot path

The goal is that no wrong slot is ever shown as confident. It is not 100% accuracy.

- Camera: ML Kit Document Scanner (Play services) for crop, perspective and deskew. Keep `TakePicture` as a fallback. Add a blur and text-height quality gate before OCR.
- Screenshots: keep PNG or lossless WebP. Delete the JPEG ladder.
- Grid by construction: rules from row and column projection profiles in pure Kotlin. No OpenCV.
- Crop non-empty cells. Empty is decided by ink density on-device.
- Ladder: ML Kit OCR per upscaled cell crop, then the same grammar and validators. Accept clean parses as GREEN. Send only failed crops to the Worker. If the Worker is down, mark them RED.
- Review UI:
  - Matrix preview beside the source.
  - Tap a slot to highlight its source cell.
  - GREEN, AMBER and RED chips, with RED excluded by default.
  - A one-tap column-time editor.
  - A manual grid editor as the always-works floor.

### 4.3 Backend (worker.js v2)

- PDFs are never sent. Modes are `transcribe-crops` and `repair-cells` (text only). `detect` is removed.
- Envelope:
  ```json
  { "ok": true, "data": {},
    "meta": { "requestId": "", "provider": "", "model": "", "degraded": false, "latencyMs": 0, "schemaVersion": 2 } }
  ```
  Errors carry `kind` (`quota | busy | invalid | upstream`), `quota.scope` (`minute | day | unknown`) and `retryAfterSec`.
- Never degrade silently. A flash-lite result is capped at AMBER and shown as degraded.
- Provider chain: Gemini flash, then flash-lite (flagged), then one or two other free-tier vision providers (check current limits and terms before wiring), then BYOK (the user's own key, stored encrypted).
- Cache results in Workers KV keyed by SHA-256 of the canonical cell text or crop.
- Abuse control: key in a header, per-install and per-IP rate limit, a global daily circuit breaker, Play Integrity later if needed.
- Failure UX: the on-device result is always shown first. A Worker failure affects only RED cells.

### 4.4 Non-scanner permanent fixes

| Issue | Fix |
|---|---|
| Frozen today | Singleton `TodayClock: StateFlow<Long>` updated by `ACTION_DATE_CHANGED`, `TIME_SET`, `TIMEZONE_CHANGED`, lifecycle `ON_START`, and a delay-until-midnight tick. ViewModels `flatMapLatest` on it. |
| Archived inflates % | One `OverallSummaryUseCase(activeSubjectIds, semesterBounds)` and one `PercentFormatter` for Today, Analytics and the Widget. |
| Alarm chain | `findNext` returns all occurrences at the earliest end minute. The receiver processes the group and re-arms in `finally` under `goAsync()`. Add a periodic watchdog Worker. Handle the Android 14 exact-alarm denial with a deep link. |
| `markDayCancelled` | Touch only unmarked slots by default. If marks exist, show a confirm dialog with the count. Keep prior statuses for an Undo snackbar. |
| Backup | Snapshot old prefs, restore prefs, commit the Room transaction, and revert prefs on failure. Write a pre-restore safety backup. Add `themeMode` and favorites with defaults. Read DataStore before the transaction. Require exactly one active semester. Use `ignoreUnknownKeys = true` with a `schemaVersion` gate. |
| Release safety | First `androidTest`s plus an R8-enabled test build (`testBuildType = "release"`). Smoke-test serialization, Hilt and Glance on the minified APK. |
| Rotation | `rememberSaveable` or `SavedStateHandle`-backed form state. `saveSubjectWithBaselines` becomes one transaction with an `isSaving` guard and `try/catch`. |
| Duplicate `SettingsViewModel` | Scope it once, to the Activity owner. |
| White flash | `values-night/themes.xml` with a black window background, plus the core-splashscreen API. |
| Lab units | **Locked — Configurable Lab Weightage:** One merged slot per contiguous lab block; default `units = 1`, user-configurable (`1` or `2` global default in Settings DataStore + Backup, per-slot `1`/`2`/`3` override in `SlotEditorBottomSheet` & `EditDraftSlotSheet`, and a 1-tap `1x / 2x` toggle on the Scanner Review Screen). Update `PROJECT_SPEC` to match in Phase 2. |
| Layering | Move scan models to `domain/scan`. Map DTO to domain in `data`. Extend `DomainPurityTest` to ban `import ...bunkmath.data.`, `.ui.` and `.platform.`. |
| Meeting URLs | One pure-Kotlin `MeetingUrlParser`. Tests: `HTTPS://`, `javascript:`, blank, host-less. |
| Scanner VM | Persist a `ScanSession` in the cache dir and start a scan only when none exists. Real stage events replace the fake timer. Route args carry a session ID. A decode failure becomes an Error state. |
| Mapper | Unknown type becomes a warning and is excluded. One canonical `SlotKey`. DB-level dedupe inside the transaction. A pure `ReviewAnalyzer.analyze(drafts, existing)` recomputes duplicates and overlaps on every mutation. |

## 5. Execution plan

Global rules:

- Work only on the phase's files.
- Ground truth is never produced by the code under test.
- If a gate fails, fix the layer the phase names. Never add special cases keyed to course codes, names or rooms.
- Run `./gradlew testDebugUnitTest` and `assembleRelease` at the end of every phase.

### Phase 0: Baseline and fixtures (about 0.5 day)

- **Goal:** remove the moving target. Create ground truth.
- **Files:**
  - Branch `feat/scanner-v2` with the scanner WIP committed.
  - `app/src/test/resources/fixtures/mnnit/` with the PDF.
  - `expected/{cse_abc,cse_def,ee,ece}.json`, starting from `fixtures_draft/`.
  - `known_defects.json`.
  - `tools/export_geometry.py`, which dumps words and segments as JSON.
  - A `Scorecard` test utility.
- **Details:** the drafts are hourly slots with cell references, confidence tiers and flags. They are drafts for a human to verify cell by cell. Do not treat them as truth until you have checked them against the printed chart. Three items need your eyes:
  - CSD CSN13250(L): counted 1 h vs legend 2.
  - EE AMN13250(L): counted 2 h vs legend 3.
  - ECE's last column: is it 17:00 to 18:00 or 18:00 to 19:00?
- **Gate:** fixtures schema-validate and load. Weekly hours per section match each legend `(nL, mP)`, or each mismatch is listed in `known_defects.json`.
- **Guardrails:** do not generate expected files from the scanner.

### Phase 1: P0 hotfix as v1.1.1, without the scanner (3 to 4 days)

- **Files:** new `TodayClock`, `OverallSummaryUseCase`, `PercentFormatter`, `AlarmWatchdogWorker`. Modify the 6 date-aware ViewModels, `NextClassEndFinder`, `ClassEndAlarmReceiver`, `AttendanceRepository`, `BackupManager`, `BunkMathBackupCodec`, `BackupModels`, `WidgetSnapshotLoader`, and `values-night/themes.xml`.
- **Gate:**
  - Fake-clock tests that advance past midnight and across a timezone change.
  - Archived subjects excluded identically in Today, Analytics and the Widget.
  - Two classes ending at the same minute both fire, and a receiver exception still re-arms.
  - Backup fault injection (a prefs failure leaves the DB unchanged).
  - Cancel-day does not overwrite marks.
  - The release APK cold-starts dark with no white flash.
- **Guardrails:** do not touch scanner code. Do not change Room schema v1 or its exported JSON.

### Phase 2: P1 hygiene and release safety (2 to 3 days)

- **Files:** `SubjectEditorScreen`, `SlotEditorBottomSheet` (per-slot `1`/`2`/`3` lab units override), `SettingsScreen` & Backup (`1` or `2` global lab units default in DataStore + Backup), `SettingsViewModel`, `MeetingUrlParser`, `DomainPurityTest`, update `PROJECT_SPEC` to match configurable lab weightage, README disclosure, and the first `androidTest/` smoke on the R8 build.
- **Gate:**
  - Rotation survives `recreate()`.
  - A double-tap save writes once.
  - `MeetingUrlParserTest` passes.
  - `DomainPurityTest` fails on a deliberately injected `data.` import.
  - The minified-APK smoke passes serialization, Hilt and Glance.
- **Guardrails:** record the APK delta for any new dependency.

### Phase 3: Domain contracts and review math (1 to 2 days)

- **Files:** `domain/scan/{CellGrid,ColumnModel,ParsedBlock,ScanResult,Confidence,Provenance}.kt`, `SlotKey`, `ReviewAnalyzer`, and the mapper changes (unknown type to warning, merged lab slot with default `units = 1` supporting configurable `1`/`2` global default and `1`/`2`/`3` per-slot override). Move the DTOs out of `data.ai`.
- **Gate:** unit tests for key consistency, overlap among included slots only, and live recompute after edits. `DomainPurityTest` stays green.
- **Guardrails:** no LLM code in domain.

### Phase 4: Deterministic core on exported geometry (3 to 4 days)

- **Goal:** eliminate drift, leaks and page-break orphans, with no PDF library yet.
- **Files:** pure Kotlin `GridBuilder`, `HeaderTimeParser`, `ColumnModelBuilder`, `LunchDetector`, `PageStitcher`, `CellBlockParser`, `LegendParser`, `SectionFilter`, `SlotAssembler`, `HoursInvariantChecker`. Tests read the exported `words.json` and `segments.json`. `prototype/` shows the working logic.
- **Gate:**
  - On all 4 fixture groups, slot-F1 is 1.0 except entries in `known_defects.json`, which must come out AMBER or RED.
  - `driftCount = 0`, `leakCount = 0`, `silentWrongCount = 0`.
  - Mutation tests: jitter every coordinate by 1.5 pt (no change). Delete one vertical rule (falls back to header clustering, result AMBER, never wrong GREEN). Swap which column is narrow.
- **Guardrails:** no LLM, no course-code or room literals, vocabulary derived from the document itself.

### Phase 5: On-device PDF adapter (2 to 3 days)

- **Files:** `PdfGeometrySource`, `PdfBox-Android` implementation (`com.tom-roush:pdfbox-android`, Apache-2.0, pure Java, 16KB page-size safe — PDFium bake-off skipped), a page-kind classifier, and `MediaPreprocessor` (stream PDFs; do not base64-encode them).
- **Details:** run on `Dispatchers.Default`. Use `openInputStream`, not a byte array. Cap at 12 pages and 25 MB. Normalize y-flip, rotation and crop box in the adapter.
- **Gate:**
  - An on-device parity test: the MNNIT PDF on an emulator reproduces the Phase 4 results exactly.
  - A recorded release-APK size delta.
  - A 7-page parse within 2 s on a mid-range device.
  - Scanned and garbled PDFs route to the image path.
- **Guardrails:** if parity fails, fix the adapter's coordinate normalization, not the core.

### Phase 6: Review UX and scan session (2 to 3 days)

- **Files:** `TimetableImportViewModel` (real stage `Flow`, session persistence), `TimetableImportScreen` split into files, matrix preview, column-time editor, source overlay via `PdfRenderer`, confidence chips, bulk toggles, 1-tap `1x / 2x` lab weightage toggle on the Scanner Review Screen, and per-slot `1`/`2`/`3` override in `EditDraftSlotSheet`. Fix the button label and import copy. Route args become a session ID.
- **Gate:**
  - `recreate()` and process-death tests keep edits and burn zero scans.
  - A malformed route shows an Error state.
  - The live analyzer updates on edit.
  - No `delay`-based progress remains.
- **Guardrails:** keep `BunkMathModalBottomSheet` as is and reuse existing theme tokens.

### Phase 7: Image path (4 to 5 days)

- **Files:** `ImageGridDetector` (pure Kotlin), `MlKitOcrSource`, the quality gate, the document-scanner entry. Delete the JPEG ladder.
- **Fixtures:** render the MNNIT pages to PNG at 150 and 200 dpi. Add degraded copies (blur, JPEG q60, 2 degree rotation, perspective warp). Add about 10 real photos.
- **Gate:**
  - `silentWrongCount = 0` on every image fixture, including the degraded ones and the real photos.
  - Clean-screenshot GREEN recall of at least 80% (tune this).
  - Quality-gate rejections are deliberate and covered by tests.
- **Guardrails:** the gate is no silent errors, not 100% accuracy. Do not loosen thresholds to pass. Report them.

### Phase 8: Worker v2 and client contract (2 to 3 days)

- **Files:** `worker.js` rewrite, `contract/*.schema.json`, `ScannerClient` and its error taxonomy, BYOK storage.
- **Details:** envelope, error kinds, quota parsing, provider chain, KV cache, rate limits and daily circuit breaker. Tests with vitest and the Workers test pool against mocked upstream 429 (day and minute), 503, truncated JSON and schema violations.
- **Gate:**
  - The contract test parses Worker samples in Kotlin.
  - A degraded response is flagged in the UI.
  - A daily-429 run shows the on-device result with the correct message.
  - A spoofed-header request is rate-limited.
- **Guardrails:** no silent model downgrade. No key in URLs. Do not remove the on-device result when the Worker fails.

### Phase 9: Release candidate (1 to 2 days)

- **Files:** version bump, README and `PROJECT_SPEC` (scanner opt-in, network use disclosed, offline core unchanged), release checklist.
- **Gate:** full unit suite, instrumented suite on the R8 build, MNNIT fixture scorecard pass, size report, and a manual run on at least one physical device. Run the PDF scan in airplane mode. It must still work.
- **Guardrails:** the scanner is opt-in, the core stays offline, and nothing merges to `main` with a red gate.

## 6. Biggest risks

- PdfBox-Android's real APK and heap cost on low-end devices. Phase 5 measures it.
- OCR quality on tiny text from real camera photos. Phase 7 gates on zero silent errors, not on accuracy.
- The prototype ran on pdfplumber's coordinates. PdfBox may order glyphs and report y-axes differently. The Phase 5 parity test catches this.
