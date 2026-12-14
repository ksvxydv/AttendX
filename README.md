<div align="center">

# AttendX

**Offline-first Android attendance tracker with exact integer math, class-end reminders, home screen widget, and semester-end projections.**

[![Latest Release](https://img.shields.io/github/v/release/ksvxydv/AttendX?style=for-the-badge&color=2E7D32&label=Download)](https://github.com/ksvxydv/AttendX/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-000000?style=for-the-badge&logo=android&logoColor=3DDC84)](https://github.com/ksvxydv/AttendX/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Offline First](https://img.shields.io/badge/100%25-Offline%20%26%20Private-111215?style=for-the-badge)](https://github.com/ksvxydv/AttendX)

[**Download Latest APK**](https://github.com/ksvxydv/AttendX/releases/latest/download/AttendX-v1.0.0.apk) · [**All Releases**](https://github.com/ksvxydv/AttendX/releases)

</div>

---

## Features

- **Today Dashboard** — One-tap **Present**, **Absent**, **Cancelled**, and **Excused** marking with live safe-skip and recovery indicators, plus animated generative status visuals for free days, 100% attendance, missed days, and cancelled days.
- **Subjects & Weekly Timetable** — Organize **Lecture (`L`)**, **Tutorial (`T`)**, and **Practical (`P`)** sessions with equal per-class weightage, mid-semester baseline support, extra class logging, and history-preserving timetable edits.
- **Color-Coded Calendar** — Inspect and edit past attendance at a glance with clear status indicators (**Green** Present, **Red** Absent, **Light Blue** Cancelled, **Grey** Scheduled/Unmarked) and whole-day holiday or cancellation controls.
- **Analytics & Semester-End Projections** — Track weekly and monthly attendance trends with interactive charts, remaining class counts, maximum possible percentage, and per-subject skip/attend forecasts.
- **Smart Reminders & Home Screen Widget** — Class-end notifications with inline attendance marking and a quick **Join Meeting** action, paired with a **Jetpack Glance** home screen widget.
- **Obsidian Dark & Clean Light Themes** — True-black obsidian dark mode with a custom geometric vector icon set, alongside a crisp light mode switchable anytime in Settings.
- **100% Offline & Private** — All data stays locally on your device in a Room database with versioned JSON export/import backup. No accounts, no ads, no tracking.

---

## Installation

1. Download **`AttendX-v1.0.0.apk`** from the [Latest Release](https://github.com/ksvxydv/AttendX/releases/latest) page on your Android phone (Android 8.0 or higher).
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
git clone [https://github.com/ksvxydv/AttendX.git](https://github.com/ksvxydv/AttendX.git)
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
