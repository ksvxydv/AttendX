# BunkMath Live iOS QA & Bidirectional Parity Audit

## Progress Checklist
- [ ] Batch 1: iOS Live QA — Onboarding, Today (all states & animations), Subjects
- [ ] Batch 2: iOS Live QA — Timetable, Timetable Scanner/Import, Analytics, Settings
- [ ] Batch 3: Code Parity Audit — Android → iOS & iOS → Android
- [ ] Batch 4: Antigravity Step-by-Step Execution Plan

## Live iOS QA Matrix
| ID | Screen | Feature / Control | Status | Observed Behavior | Source File |
| --- | --- | --- | --- | --- | --- |
| ONB-01 | Onboarding | First launch, defaults (fresh iPhone 17e sim, light mode, to keep 18 Pro data) | Pass | Name "Fall 2026", start today-14, end today+120, target 75% | Views/OnboardingView.swift |
| ONB-02 | Onboarding | Semester name field | Pass | Accepts appended text. Blank-name disabling not tested live | Views/OnboardingView.swift |
| ONB-03 | Onboarding | Restore from backup button | Partial | System file picker opens. Picker cancel and import not tested | Views/OnboardingView.swift |
| ONB-04 | Onboarding | Create Semester | Pass | Leaves onboarding for the tab view | Views/OnboardingView.swift |
| ONB-05 | Onboarding | Date pickers, target slider | Not tested | Rendered only | Views/OnboardingView.swift |

## Bug & Defect Ledger
