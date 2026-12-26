import SwiftUI

enum BunkMathTab: String, CaseIterable, Identifiable {
    case today
    case subjects
    case timetable
    case analytics

    var id: String { rawValue }

    var title: String {
        switch self {
        case .today: "Today"
        case .subjects: "Subjects"
        case .timetable: "Timetable"
        case .analytics: "Analytics"
        }
    }

    var systemImage: String {
        switch self {
        case .today: "checkmark.circle"
        case .subjects: "books.vertical"
        case .timetable: "calendar"
        case .analytics: "chart.bar"
        }
    }
}

struct ContentView: View {
    @Environment(\.colorScheme) private var colorScheme
    @EnvironmentObject private var store: BunkMathStore
    @ObservedObject var themeManager: ThemeManager

    @State private var selectedTab: BunkMathTab = .today
    @State private var showSettings = false
    @State private var whatIfSubjectId: String?

    var body: some View {
        let palette = BunkMathPalette.interpolated(progress: themeManager.visualProgress)

        ZStack {
            Group {
                if store.requiresBackupRecovery {
                    ContentUnavailableView {
                        Label("Backup Recovery Needed", systemImage: "exclamationmark.triangle")
                    } description: {
                        Text("Saved attendance data contains unsupported unit counts. In Settings, undo the last restore if available or import a valid backup.")
                    } actions: {
                        Button("Open Settings") { showSettings = true }
                    }
                } else if store.activeSemester == nil {
                    OnboardingView(themeManager: themeManager)
                } else {
                    TabView(selection: $selectedTab) {
                        Tab(BunkMathTab.today.title, systemImage: BunkMathTab.today.systemImage, value: .today) {
                            TodayView(onOpenSettings: { showSettings = true })
                        }

                        Tab(BunkMathTab.subjects.title, systemImage: BunkMathTab.subjects.systemImage, value: .subjects) {
                            SubjectsView(
                                onOpenSettings: { showSettings = true },
                                onOpenWhatIf: { subjectId in
                                    whatIfSubjectId = subjectId
                                    selectedTab = .analytics
                                }
                            )
                        }

                        Tab(BunkMathTab.timetable.title, systemImage: BunkMathTab.timetable.systemImage, value: .timetable) {
                            TimetableView(onOpenSettings: { showSettings = true })
                        }

                        Tab(BunkMathTab.analytics.title, systemImage: BunkMathTab.analytics.systemImage, value: .analytics) {
                            AnalyticsView(
                                selectedWhatIfSubjectId: $whatIfSubjectId,
                                onOpenSettings: { showSettings = true }
                            )
                        }
                    }
                    .tint(palette.accentChrome)
                }
            }
            .sheet(isPresented: $showSettings) {
                SettingsView(themeManager: themeManager)
                    .environmentObject(store)
                    .environment(\.bunkMathThemeProgress, themeManager.visualProgress)
            }

            EclipseVignetteOverlay(totality: palette.totality)
        }
        .environment(\.bunkMathThemeProgress, themeManager.visualProgress)
        .animation(.easeInOut(duration: 0.25), value: store.activeSemester?.id)
    }
}

#Preview {
    if let previewStore = try? BunkMathStore.makeInMemory() {
        ContentView(themeManager: ThemeManager())
            .environmentObject(previewStore)
    }
}
