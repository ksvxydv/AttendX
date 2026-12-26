import SwiftUI

@main
struct BunkMathApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var themeManager = ThemeManager()
    @StateObject private var store: BunkMathStore

    init() {
        AttendanceReportExporter.cleanupStaleReports()
        TimetableImportViewModel.cleanupStaleScanTempFiles()
        let productionStore = BunkMathStore.makeProduction()
        _store = StateObject(wrappedValue: productionStore)

        let manager = IOSNotificationManager.shared
        manager.configure(repository: productionStore.repository) {
            Task { @MainActor in
                productionStore.refresh()
            }
        }
        manager.registerCategoryAndDelegate()
        productionStore.rescheduleNotifications()
    }

    var body: some Scene {
        WindowGroup {
            ContentView(themeManager: themeManager)
                .environmentObject(store)
                .environment(\.bunkMathThemeProgress, themeManager.visualProgress)
                .preferredColorScheme(themeManager.effectiveColorScheme)
                .onAppear {
                    themeManager.refreshSystemColorScheme()
                    themeManager.syncVisualProgressWithMode()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    if newPhase == .active {
                        store.refresh()
                        themeManager.refreshSystemColorScheme()
                        if themeManager.mode == .system {
                            themeManager.syncVisualProgressWithMode()
                        }
                    }
                }
        }
    }
}
