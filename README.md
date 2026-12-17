<div align="center">

# AttendX

**Offline-first Android attendance tracker with exact integer math, class-end reminders, home screen widget, and semester-end projections.**

[![Latest Release](https://img.shields.io/github/v/release/ksvxydv/AttendX?style=for-the-badge&color=2E7D32&label=Download)](https://github.com/ksvxydv/AttendX/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-000000?style=for-the-badge&logo=android&logoColor=3DDC84)](https://github.com/ksvxydv/AttendX/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Offline First](https://img.shields.io/badge/100%25-Offline%20%26%20Private-111215?style=for-the-badge)](https://github.com/ksvxydv/AttendX)

[**Download Latest APK**](https://github.com/ksvxydv/AttendX/releases/latest) · [**All Releases**](https://github.com/ksvxydv/AttendX/releases)

</div>

---

## Features

- **Today Dashboard** — Orbital attendance summary ring, unmarked past-class catch-up sheet, one-tap **Present**, **Absent**, **Cancelled**, and **Excused** marking, live safe-skip/recovery badges, optional **Join Meeting** links, extra class logging, and animated Canvas visuals for free, perfect, missed, and cancelled days.
- **Subjects & Weekly Timetable** — Organize **Lecture (`L`)**, **Tutorial (`T`)**, and **Practical (`P`)** sessions with integer class weighting, per-subject target overrides, priority pinning, live search, mid-semester baseline support, and history-preserving timetable edits.
- **Color-Coded Calendar** — Inspect and edit past attendance with status indicators (**Green** Present, **Red** Absent, **Light Blue** Cancelled, **Violet** Holiday, **Grey** Scheduled/Unmarked), holiday date ranges, and one-tap whole-day cancellation.
- **Analytics & Semester-End Projections** — Track weekly and monthly attendance trends with Vico line charts alongside semester-end remaining class counts, max possible percentage, and per-subject skip/attend forecasts.
- **Smart Reminders & Home Screen Widget** — Class-end notifications with inline **Present / Absent / Cancelled** marking and a **Join Meeting** action, paired with a **Jetpack Glance** home screen widget.
- **Obsidian Dark & Monochrome Light Themes** — True-black Obsidian Dark command centre (`#000000`) and crisp monochrome Cosmos Studio Light mode (`#111215` obsidian ink with airy elevated surfaces), switchable (`System` / `Light` / `Dark`) in Settings.
- **Physics-Driven Motion & Tactile Craft** — Spring-gliding `56dp × 32dp` icon-only bottom-nav capsule, 105° `SkeletonHandoff` reveals, `GlidingSegmentedControl`, `SquashSwitch`, `VelocityTiltSlider`, `HoldToConfirmButton`, `PulseConfirmButton`, `MorphingProgressButton`, `LiquidHeartButton`, and reduced-motion accessibility fallbacks.
- **100% Offline & Private** — All data stays locally in a Room database (`JournalMode.TRUNCATE`) with Android Auto Backup and manual versioned JSON export/import via Storage Access Framework (SAF). No accounts, no ads, no tracking.

---

## What's New in v1.1.0

- Added a physics-driven Compose motion system across navigation, switches, sliders, segmented controls, progress/confirmation buttons, search expansion, and `SkeletonHandoff` transitions.
- Redesigned the floating bottom navigation bar with a `56dp × 32dp` icon-only capsule pill and asymmetric directional Tab Pill Glide physics.
- Restored a clean monochrome Cosmos Studio Light Mode (`#111215` obsidian ink, elevated white-to-mist hero panels, pure white FABs, and disciplined single-primary button hierarchy).
- Enforced 1:1 coordinate parity in `SkeletonHandoff` across Today, Subjects, Analytics, and the debug-only Motion & Craft Lab.
- Improved modal bottom-sheet upward-pull stability and Today empty-state FAB clearance.

---

## Installation

1. Download **`AttendX-v1.1.0.apk`** from the [Latest Release](https://github.com/ksvxydv/AttendX/releases/latest) page on your Android phone (Android 8.0 or higher).
2. Open the downloaded `.apk` file and allow **Install unknown apps** for your browser or file manager if prompted.
3. *(Optional)* For reliable class-end reminders on aggressive battery-saving ROMs, set **App Info → Battery → Unrestricted**.

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3, Custom Canvas Graphics & Vector Icons
- **Architecture:** Single-module MVVM with pure-Kotlin domain math engine
- **Persistence:** Room (`JournalMode.TRUNCATE`) + Storage Access Framework (SAF) JSON Backup/Restore
- **Dependency Injection:** Hilt
- **Background & Widgets:** WorkManager, AlarmManager, Jetpack Glance
- **Charts & Serialization:** Vico Charts, `kotlinx.serialization`

---

## Building from Source

```bash
git clone https://github.com/ksvxydv/AttendX.git
cd AttendX
./gradlew assembleDebug
```

Run unit tests with:

```bash
./gradlew testDebugUnitTest
```

---

## Privacy

AttendX operates completely offline. It does not collect, transmit, or share any personal or attendance data. Backups are exported and restored manually as local JSON files controlled entirely by you.
