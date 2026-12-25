---
name: android-standards
description: Non-negotiable engineering standards, architecture guardrails, and verification rules for the BunkMath Android project.
---

# Android Engineering & Antigravity Execution Rules

1. **One Phase Per Task:** Never work ahead of the requested phase. Start every phase by reading `@docs/PROJECT_SPEC.md`, proposing a concise implementation plan, and waiting for approval before editing code.
2. **Strict Layer Isolation:** `domain/` MUST remain 100% pure Kotlin with ZERO `android.*`, `androidx.*`, or Room imports. UI and BroadcastReceivers must never compute attendance math directly.
3. **Single Write Path:** All attendance mutations go through `AttendanceRepository.mark(...)` (or `unmark(...)` / `markDayCancelled(...)`), which centrally updates the Glance widget and re-arms the next alarm.
4. **Pinned Dependencies Only:** Declare all dependencies in `gradle/libs.versions.toml`. Never invent library coordinates or unverified versions; verify resolution via `./gradlew assembleDebug`.
5. **Test-First Domain & Schema Safety:** Every function in `AttendanceCalculator`, `TimetableExpander`, and `ProjectionEngine` must have passing JUnit tests before UI consumes it. Keep `exportSchema = true` and write migrations + tests for any schema change after Phase 2.
6. **Compose & Material 3 Standards:** Use Material 3 tokens in `ui/theme/`. Support Light Mode, Dark Mode, empty states, and configuration changes on every screen.
7. **Verification Gate:** Do not mark a phase complete until `./gradlew testDebugUnitTest` and `./gradlew assembleDebug` pass with zero errors.
