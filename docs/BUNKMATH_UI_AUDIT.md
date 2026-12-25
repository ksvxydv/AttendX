# BunkMath UI Audit — Obsidian Liquid Glass Pass

## 1. Build & Repo Snapshot
- **Branch:** `feat/liquid-glass-eclipse-toggle`
- **Uncommitted changes:** `MainActivity.kt`, `CosmicComponents.kt`, `SettingsScreen.kt`, `Theme.kt` (modified); plus new untracked `EclipseThemeToggle.kt`, tests, `docs/BUNKMATH_QA_AND_PARITY_AUDIT.md`.
- **minSdk:** 26 | **targetSdk/compileSdk:** 36
- **Kotlin:** 2.3.20 | **AGP:** 9.0.1 | **Compose BOM:** 2026.03.01 | **Material 3:** via BOM
- **UI libs:** Navigation Compose 2.9.7, Vico 3.0.0, Hilt 2.61, Glance 1.2.0, Room 2.8.5, OkHttp 4.12.0, ML Kit scanner/text
- **Release APK:** 6.0 MB (minified/shrunk)

## 2. Screens & Navigation Inventory
- Nav shell: `ui/navigation/BunkMathNavShell.kt`, destinations in `BunkMathDestination.kt`
- Screens: Today, Timetable, Subjects, Calendar, Analytics, Settings, SubjectEditor, TimetableImport, TransitionShowcase
- Sheets/dialogs: ColumnTimeEditorSheet, EditDraftSlotSheet, PdfSourceOverlaySheet, TimetableSourcePickerSheet; import matrix preview/review
- States: TodayEmptyIllustrations (empty), SkeletonHandoff (loading), placeholders

## 3. Component Inventory
| Component | File | Shared/One-Off | Used In | Role | LazyList? |
|---|---|---|---|---|---|
| EclipseThemeToggle | motion/EclipseThemeToggle.kt | Shared | Settings | theme switch | No |
| FollowSystemChip | motion/EclipseThemeToggle.kt | Shared | Settings | chip | No |
| CosmicComponents | components/CosmicComponents.kt | Shared | multiple | cards/bars | varies |
| AttendanceComponents | components/AttendanceComponents.kt | Shared | Today/Subjects | rows | Yes |
| GlidingSegmentedControl | motion/GlidingSegmentedControl.kt | Shared | various | segmented | No |
| SquashSwitch | motion/SquashSwitch.kt | Shared | settings | switch | No |
| MagneticButton | motion/MagneticButton.kt | Shared | various | button | No |
| HoldToConfirmButton | motion/HoldToConfirmButton.kt | Shared | actions | button | No |
| MorphingProgressButton | motion/MorphingProgressButton.kt | Shared | actions | button | No |
| PulseConfirmButton | motion/PulseConfirmButton.kt | Shared | actions | button | No |
| LiquidHeartButton | motion/LiquidHeartButton.kt | Shared | actions | button | No |
| VelocityTiltSlider | motion/VelocityTiltSlider.kt | Shared | settings | slider | No |
| ExpandableSearchPill | motion/ExpandableSearchPill.kt | Shared | search | pill | No |
| OriginAwareMenu | motion/OriginAwareMenu.kt | Shared | menus | menu | No |
| MaskedReveal | motion/MaskedReveal.kt | Shared | transitions | reveal | No |
| FocusStage | motion/FocusStage.kt | Shared | transitions | focus | No |
| BlurCrossfadeIcon | motion/BlurCrossfadeIcon.kt | Shared | icons | icon | No |
| SkeletonHandoff | motion/SkeletonHandoff.kt | Shared | loading | skeleton | No |
| RubberBandOverscroll | motion/RubberBandOverscroll.kt | Shared | lists | overscroll | Yes |

## 4. Theme & Hardcoded Colors
- Tokens in `ui/theme/Color.kt`: ObsidianDark (#000000 canvas, #060608 depth, #0B0C0E card), CosmosLight (F5F5F5 bg, white surfaces)
- Shapes: 4/8/12/20 dp (BunkMathShapes)
- Typography: BunkMathTypography (SansSerif) + BunkMathMetricText (monospace tnum)
- Extended: BunkMathExtendedColors, BunkMathStatusColors via CompositionLocal
- Hardcoded colors: many Color(0x...) literals scattered across UI (glass gradients, shadows, celestial icons in EclipseThemeToggle, CosmicComponents). Most non-theme literals live in motion components.

## 5. Existing Motion System
- Eclipse toggle: 1150ms, cubic hermite themeMix curve, foregroundMix smoothstep 0.35–0.55
- MotionUtils: reduced motion support
- 14 motion components listed above; TodayEmptyIllustrations animations
- Haptics: via toggleable/interaction (implied)

## 6. Reusable Primitives from EclipseThemeToggle.kt
- Track rim gradients: top `Color.Black alpha 0.11→White 0.24`, mid `0.06→0.08`, bottom `White 0.72→0.15` (glassDarkMix)
- Glass fill alphas: Light track `E7E7EA/F3F3F5/E4E4E7`; Dark `0A0B0D/141518/0B0C0E`
- Thumb rim: top `White 0.96→0.40`, bottom `Black 0.12→White 0.22`
- Shadows: ambient `0.10→0.42`, drop `*0.55`
- themeMix(p) C1 Hermite knots (0,0.24,0.60,0.84,1.00) over segments 0.25
- foregroundMix: smoothstep(0.35,0.55)
- Totality corona radial gradient White→E4E4E7→C8C8CE
- Inner sheen radial White 0.85→0.16 (dark mix)

## 7. Non-Glass Surfaces & iOS Parity
- Non-glass: Glance widgets, notifications, system pickers, camera/scanner, ML Kit UI
- iOS: SwiftUI materials — `.ultraThinMaterial`/`.thinMaterial` map to glass fill alphas; rim gradients map to `.overlay` stroke; shadows to `.shadow`; themeMix curve maps to interpolation of light/dark materials.

## 8. Performance & Risk Hotspots
- Heaviest lists: Today attendance rows, Timetable grid, Subjects list, Calendar
- Recomposition: live `darkThemeMix` drives whole tree lerp; ThemeTransitionController overrideThemeMix can cause broad recomposition
- Tightly coupled: EclipseThemeToggle mixes logic+rendering; CosmicComponents
- Missing UI tests: no Compose UI tests for glass surfaces; only EclipseToggleMath tests

## 9. Library Evaluation
- minSdk 26 excludes API 31+ RenderEffect blur; haze-glass requires API 31+ for blur (fallback on older)
- chrisbanes/haze Haze 2: adds dependency + size; blur fallback; good for floating chrome
- Kyant0/AndroidLiquidGlass: backdrop capture; heavier; minSdk maybe 21 but perf cost
- mochi-compose: animation-focused, not glass
- Zero-dep Canvas glass: already proven in Eclipse toggle, minSdk 26, no size impact
- Recommendation: pure custom Canvas glass for surfaces + optional haze-glass for floating chrome only if blur needed (API 31+)

## 10. Open Questions
1. Should glass apply to all cards or only floating chrome (top/bottom bars, FABs)?
2. Target minSdk bump to 31 to enable real blur, or keep 26 with fake glass?
3. Dark-only glass or both themes with light glass?
4. Performance budget for live themeMix animation on low-end devices?
5. Should ObsidianGlassSurface be a modifier or composable wrapper?
6. iOS parity: reuse same token values or platform-native materials?
