import SwiftUI
import UniformTypeIdentifiers

struct SettingsView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @EnvironmentObject private var store: BunkMathStore
    @ObservedObject var themeManager: ThemeManager

    @State private var showExportSheet = false
    @State private var exportDocument = JSONBackupDocument(text: "")
    @State private var showImportPicker = false
    @State private var pendingImportJson: String?
    @State private var pendingImportSummary: BackupSummary?
    @State private var showImportConfirm = false
    @State private var showUndoRestoreConfirm = false
    @State private var pendingFollowUpAlert: (title: String, message: String)?
    @State private var didConfirmImport = false
    @State private var didConfirmUndoRestore = false
    @State private var showNewSemesterSheet = false
    @State private var editingSemester: IOSSemester?
    @State private var isExportingBackup = false
    @State private var backupExportFailed = false
    @State private var widgetRefreshState: PulseConfirmState = .idle

    @State private var byokDraftKey = ""
    @State private var hasByokKey = IOSKeychainStore.shared.hasKey
    @State private var byokStatusMessage: String?
    @State private var byokExpanded = false
    @State private var reminderStatusMessage: String?

    @State private var alertTitle = ""
    @State private var alertMessage = ""
    @State private var showAlert = false

    var body: some View {
        let palette = BunkMathPalette.interpolated(progress: themeManager.visualProgress)
        let targetBinding = Binding<Int>(
            get: { store.activeSemester?.defaultTargetPercent ?? store.preferences.targetPercent },
            set: { store.updateDefaultTargetPercent($0) }
        )

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        // Appearance
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 14) {
                                HStack(spacing: 10) {
                                    EclipseCelestialGlyph(
                                        darkMix: EclipseToggleMath.themeMix(themeManager.visualProgress),
                                        size: 24
                                    )
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("Appearance")
                                            .bunkMathTextStyle(BunkMathTypography.titleMedium)
                                            .foregroundStyle(palette.textPrimary)
                                        Text("Obsidian Dark or Monochrome Light")
                                            .bunkMathTextStyle(BunkMathTypography.bodySmall)
                                            .foregroundStyle(palette.textMuted)
                                    }
                                }

                                EclipseAppearanceControl(
                                    mode: $themeManager.mode,
                                    resolvedSystemColorScheme: themeManager.systemColorScheme,
                                    onProgressChange: { progress in
                                        themeManager.visualProgress = progress
                                    },
                                    onCommit: { newMode in
                                        store.updateAppearanceMode(newMode)
                                    }
                                )
                                .accessibilityIdentifier("appearance_eclipse_control")
                            }
                        }

                        // Attendance Rules
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 14) {
                                SectionHeaderLabel(title: "Attendance Rules")

                                VStack(alignment: .leading, spacing: 6) {
                                    HStack {
                                        Text("Default Target")
                                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                                            .foregroundStyle(palette.textPrimary)
                                        Spacer()
                                        Text("\(targetBinding.wrappedValue)%")
                                            .bunkMathTextStyle(BunkMathMetricText.body)
                                            .foregroundStyle(palette.textPrimary)
                                    }
                                    VelocityTiltSlider(value: targetBinding, range: 1...100)
                                        .padding(.top, 22)
                                }

                                Divider().overlay(palette.border)

                                VStack(alignment: .leading, spacing: 6) {
                                    Text("Excused Policy")
                                        .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                                        .foregroundStyle(palette.textPrimary)
                                    Picker(
                                        "Excused Policy",
                                        selection: Binding(
                                            get: { store.activeSemester?.excusedPolicy ?? store.preferences.excusedPolicy },
                                            set: { store.updateExcusedPolicy($0) }
                                        )
                                    ) {
                                        ForEach(IOSExcusedPolicy.allCases, id: \.self) { policy in
                                            Text(policy.displayName).tag(policy)
                                        }
                                    }
                                    .pickerStyle(.menu)
                                    .tint(palette.textPrimary)
                                    Text((store.activeSemester?.excusedPolicy ?? store.preferences.excusedPolicy).descriptionText)
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)
                                }

                                Divider().overlay(palette.border)

                                VStack(alignment: .leading, spacing: 8) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("Default Lab Weight")
                                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                                            .foregroundStyle(palette.textPrimary)
                                        Text("Applied when adding new lab slots")
                                            .font(.caption2)
                                            .foregroundStyle(palette.textMuted)
                                    }
                                    GlidingSegmentedControl(
                                        options: [1, 2],
                                        selection: Binding(
                                            get: { store.preferences.defaultLabUnits },
                                            set: { store.updateDefaultLabWeight($0) }
                                        ),
                                        label: { $0 == 1 ? "1 class" : "2 classes" }
                                    )
                                }
                            }
                        }

                        // Semester Management
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 10) {
                                HStack {
                                    SectionHeaderLabel(title: "Semesters")
                                    Button {
                                        showNewSemesterSheet = true
                                    } label: {
                                        Label("Add", systemImage: "plus")
                                            .font(.caption.weight(.semibold))
                                            .foregroundStyle(palette.textPrimary)
                                    }
                                }

                                ForEach(store.semesters) { semester in
                                    HStack(spacing: 10) {
                                        Button {
                                            store.switchActiveSemester(semester.id)
                                        } label: {
                                            HStack(spacing: 8) {
                                                Image(systemName: semester.isActive ? "checkmark.circle.fill" : "circle")
                                                    .foregroundStyle(semester.isActive ? palette.textPrimary : palette.textMuted)
                                                VStack(alignment: .leading, spacing: 1) {
                                                    Text(semester.name)
                                                        .font(.subheadline.weight(semester.isActive ? .semibold : .regular))
                                                        .foregroundStyle(palette.textPrimary)
                                                    Text("\(BunkMathDate.formatDayMonth(semester.startDateEpochDay)) – \(BunkMathDate.formatDayMonthYear(semester.endDateEpochDay)) · \(semester.defaultTargetPercent)%")
                                                        .font(.caption2.monospacedDigit())
                                                        .foregroundStyle(palette.textMuted)
                                                }
                                            }
                                        }
                                        .buttonStyle(.plain)

                                        Spacer()

                                        Button {
                                            editingSemester = semester
                                        } label: {
                                            Image(systemName: "pencil")
                                                .font(.caption)
                                                .foregroundStyle(palette.textMuted)
                                                .padding(6)
                                        }
                                        .accessibilityLabel("Edit \(semester.name)")
                                    }
                                    if semester.id != store.semesters.last?.id {
                                        Divider().overlay(palette.border)
                                    }
                                }
                            }
                        }

                        // Class-End Reminders
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 10) {
                                SectionHeaderLabel(title: "Class-End Reminders")

                                HStack(alignment: .center, spacing: 12) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("Enable class-end notifications")
                                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                                            .foregroundStyle(palette.textPrimary)
                                        Text("Mark Present, Absent, or Cancelled straight from the notification.")
                                            .font(.caption2)
                                            .foregroundStyle(palette.textMuted)
                                    }
                                    Spacer()
                                    SquashSwitch(
                                        isOn: Binding(
                                            get: { store.preferences.remindersEnabled },
                                            set: { enabled in handleRemindersToggle(enabled) }
                                        ),
                                        accessibilityLabelText: "Class-end notifications"
                                    )
                                }

                                if let reminderStatusMessage {
                                    Text(reminderStatusMessage)
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                        }

                        // Home Screen Widget
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 10) {
                                SectionHeaderLabel(title: "Home Screen Widget")
                                Text("Push your latest attendance summary and upcoming class to WidgetKit immediately.")
                                    .font(.caption2)
                                    .foregroundStyle(palette.textMuted)
                                PulseConfirmButton(
                                    title: "Refresh Widget",
                                    state: widgetRefreshState,
                                    confirmedTitle: "Refreshed",
                                    savingTitle: "Refreshing…"
                                ) {
                                    widgetRefreshState = .saving
                                    store.syncWidgetSnapshot()
                                    widgetRefreshState = .confirmed
                                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.4) {
                                        widgetRefreshState = .idle
                                    }
                                }
                            }
                        }

                        // AI Scanner (Optional BYOK Gemini Key)
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 10) {
                                Button {
                                    withAnimation(.easeInOut(duration: 0.18)) {
                                        byokExpanded.toggle()
                                    }
                                } label: {
                                    HStack {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text("AI Scanner (Optional)")
                                                .font(.headline.weight(.medium))
                                                .foregroundStyle(palette.textPrimary)
                                            Text(hasByokKey
                                                 ? "BYOK key saved in iOS Keychain · Sent direct to Gemini"
                                                 : "Used only for opt-in Scan with AI Vision")
                                                .font(.caption2)
                                                .foregroundStyle(palette.textMuted)
                                        }
                                        Spacer()
                                        BlurCrossfadeIcon(
                                            systemName: byokExpanded ? "chevron.up" : "chevron.down",
                                            font: .caption.weight(.semibold),
                                            color: palette.textMuted
                                        )
                                    }
                                }
                                .buttonStyle(.plain)

                                if byokExpanded {
                                    Text("Stored encrypted in the iOS Keychain (ThisDeviceOnly) — never included in backups. Used only for opt-in Scan with AI Vision; digital PDFs parse 100% offline and never use it. With a key saved, requests go directly from your device to Google's Gemini API (x-goog-api-key header). Without a key, PNG images pass through BunkMath's Cloudflare Worker, which may cache non-degraded results for up to 24 hours.")
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)

                                    SecureField("Gemini API Key (e.g. AIza...)", text: $byokDraftKey)
                                        .textInputAutocapitalization(.never)
                                        .autocorrectionDisabled()
                                        .padding(10)
                                        .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(palette.subtleSurface))
                                        .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(palette.border, lineWidth: 1))

                                    HStack(spacing: 10) {
                                        Button {
                                            saveByokKey()
                                        } label: {
                                            Text("Save Key")
                                                .font(.subheadline.weight(.medium))
                                                .frame(maxWidth: .infinity)
                                                .padding(.vertical, 9)
                                                .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(palette.textPrimary))
                                                .foregroundStyle(palette.isDark ? Color.black : Color.white)
                                        }
                                        .buttonStyle(.plain)
                                        .disabled(byokDraftKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                                        if hasByokKey {
                                            Button {
                                                clearByokKey()
                                            } label: {
                                                Text("Clear Key")
                                                    .font(.subheadline.weight(.medium))
                                                    .frame(maxWidth: .infinity)
                                                    .padding(.vertical, 9)
                                                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(palette.subtleSurface))
                                                    .overlay(RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(palette.border, lineWidth: 1))
                                                    .foregroundStyle(palette.textPrimary)
                                            }
                                            .buttonStyle(.plain)
                                        }
                                    }

                                    if let byokStatusMessage {
                                        Text(byokStatusMessage)
                                            .font(.caption2)
                                            .foregroundStyle(palette.textMuted)
                                    }
                                }
                            }
                        }

                        // Backup & Restore (schemaVersion = 1, Android-compatible)
                        BunkMathCard {
                            VStack(alignment: .leading, spacing: 12) {
                                SectionHeaderLabel(title: "Backup & Restore", trailing: "schema v1")

                                Text("Compatible with Android BunkMath JSON backups. Restores run atomically with a safety snapshot.")
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted)

                                HStack(spacing: 10) {
                                    MorphingProgressButton(
                                        label: "Export .json",
                                        systemImage: "arrow.up.doc",
                                        isBusy: isExportingBackup,
                                        isFailed: backupExportFailed,
                                        style: .primary
                                    ) {
                                        prepareBackupExport()
                                    }

                                    Button {
                                        showImportPicker = true
                                    } label: {
                                        Label("Import .json", systemImage: "arrow.down.doc")
                                            .bunkMathTextStyle(BunkMathTypography.labelMedium)
                                            .frame(maxWidth: .infinity)
                                            .frame(height: 42)
                                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(palette.subtleSurface))
                                            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(palette.border, lineWidth: 1))
                                            .foregroundStyle(palette.textPrimary)
                                    }
                                    .buttonStyle(.plain)
                                }

                                if store.hasSafetySnapshot {
                                    Button(role: .destructive) {
                                        showUndoRestoreConfirm = true
                                    } label: {
                                        Label("Undo Last Restore", systemImage: "arrow.uturn.backward")
                                            .font(.subheadline.weight(.medium))
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 9)
                                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(palette.status.absentSoftBackground))
                                            .foregroundStyle(palette.status.onAbsentSoft)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }

                        // Footer
                        Text("BunkMath iOS · v\(Self.appVersion) · 100% Offline Core")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                            .frame(maxWidth: .infinity, alignment: .center)
                            .padding(.top, 8)
                            .padding(.bottom, 16)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                }

                EclipseVignetteOverlay(totality: palette.totality)
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                        .fontWeight(.medium)
                        .foregroundStyle(palette.textPrimary)
                }
            }
            .fileExporter(
                isPresented: $showExportSheet,
                document: exportDocument,
                contentType: .json,
                defaultFilename: "bunkmath-backup-\(Self.formattedBackupDate()).json"
            ) { result in
                if case .failure(let error) = result {
                    presentAlert(title: "Export Failed", message: error.localizedDescription)
                }
            }
            .fileImporter(
                isPresented: $showImportPicker,
                allowedContentTypes: [.json],
                allowsMultipleSelection: false
            ) { result in
                handleImportSelection(result)
            }
            .sheet(isPresented: $showImportConfirm, onDismiss: {
                if !didConfirmImport {
                    pendingImportJson = nil
                    pendingImportSummary = nil
                }
                didConfirmImport = false
                flushPendingAlert()
            }) {
                if let summary = pendingImportSummary {
                    SettingsHoldConfirmSheet(
                        title: "Restore Backup?",
                        message: "Replace current data with \(summary.semesterCount) semester(s), \(summary.subjectCount) subject(s), \(summary.timetableSlotCount) slot(s), and \(summary.attendanceRecordCount) record(s)? A safety snapshot will be saved first.",
                        confirmTitle: "Hold to Restore Backup",
                        onConfirm: {
                            didConfirmImport = true
                            confirmImport(deferAlert: true)
                        },
                        onCancel: {
                            didConfirmImport = false
                            pendingImportJson = nil
                            pendingImportSummary = nil
                        }
                    )
                }
            }
            .sheet(isPresented: $showUndoRestoreConfirm, onDismiss: {
                didConfirmUndoRestore = false
                flushPendingAlert()
            }) {
                SettingsHoldConfirmSheet(
                    title: "Undo Last Restore?",
                    message: "This reverts your database and preferences back to the safety snapshot captured before the last import.",
                    confirmTitle: "Hold to Revert Restore",
                    onConfirm: {
                        didConfirmUndoRestore = true
                        performUndoLastRestore(deferAlert: true)
                    },
                    onCancel: {}
                )
            }
            .onAppear {
                syncNotificationPermissionStatus()
            }
            .onChange(of: scenePhase) { _, newPhase in
                if newPhase == .active {
                    syncNotificationPermissionStatus()
                }
            }
            .alert(alertTitle, isPresented: $showAlert) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(alertMessage)
            }
            .sheet(isPresented: $showNewSemesterSheet) {
                SemesterEditorSheet(existing: nil)
                    .environmentObject(store)
            }
            .sheet(item: $editingSemester) { semester in
                SemesterEditorSheet(existing: semester)
                    .environmentObject(store)
            }
        }
        .environment(\.bunkMathThemeProgress, themeManager.visualProgress)
        .preferredColorScheme(themeManager.effectiveColorScheme)
    }

    private func prepareBackupExport() {
        isExportingBackup = true
        backupExportFailed = false
        do {
            let result = try store.exportBackupJson()
            exportDocument = JSONBackupDocument(text: result.json)
            isExportingBackup = false
            showExportSheet = true
        } catch {
            backupExportFailed = true
            isExportingBackup = false
            presentAlert(title: "Export Failed", message: error.localizedDescription)
        }
    }

    private func handleImportSelection(_ result: Result<[URL], Error>) {
        switch result {
        case .success(let urls):
            guard let url = urls.first else { return }
            let didAccess = url.startAccessingSecurityScopedResource()
            defer {
                if didAccess {
                    url.stopAccessingSecurityScopedResource()
                }
            }
            do {
                let data = try Data(contentsOf: url)
                guard let raw = String(data: data, encoding: .utf8) else {
                    throw BackupValidationError.invalidValue("Backup file is not valid UTF-8.")
                }
                let summary = try store.inspectBackupJson(raw)
                pendingImportJson = raw
                pendingImportSummary = summary
                showImportConfirm = true
            } catch {
                presentAlert(title: "Invalid Backup", message: error.localizedDescription)
            }
        case .failure(let error):
            presentAlert(title: "Import Failed", message: error.localizedDescription)
        }
    }

    private func confirmImport(deferAlert: Bool = false) {
        guard let raw = pendingImportJson else { return }
        pendingImportJson = nil
        pendingImportSummary = nil
        do {
            let summary = try store.importBackupJson(raw)
            themeManager.mode = store.preferences.themeMode.appearanceMode
            let title: String
            let message: String
            if let warning = summary.preferencesRestoreWarning {
                title = "Restored with Warning"
                message = "Attendance data was restored successfully, but preferences could not be applied: \(warning)"
            } else {
                title = "Backup Restored"
                message = "Restored \(summary.subjectCount) subject(s) and \(summary.attendanceRecordCount) record(s)."
            }
            if deferAlert {
                pendingFollowUpAlert = (title, message)
            } else {
                presentAlert(title: title, message: message)
            }
        } catch {
            if deferAlert {
                pendingFollowUpAlert = ("Restore Failed", error.localizedDescription)
            } else {
                presentAlert(title: "Restore Failed", message: error.localizedDescription)
            }
        }
    }

    private func performUndoLastRestore(deferAlert: Bool = false) {
        do {
            let summary = try store.undoLastRestore()
            themeManager.mode = store.preferences.themeMode.appearanceMode
            let title: String
            let message: String
            if let warning = summary.preferencesRestoreWarning {
                title = "Reverted with Warning"
                message = "Data reverted, but preferences warning occurred: \(warning)"
            } else {
                title = "Restore Undone"
                message = "Reverted back to your pre-restore snapshot."
            }
            if deferAlert {
                pendingFollowUpAlert = (title, message)
            } else {
                presentAlert(title: title, message: message)
            }
        } catch {
            if deferAlert {
                pendingFollowUpAlert = ("Undo Failed", error.localizedDescription)
            } else {
                presentAlert(title: "Undo Failed", message: error.localizedDescription)
            }
        }
    }

    private func flushPendingAlert() {
        if let pending = pendingFollowUpAlert {
            pendingFollowUpAlert = nil
            presentAlert(title: pending.title, message: pending.message)
        }
    }

    private func syncNotificationPermissionStatus() {
        Task { @MainActor in
            let status = await IOSNotificationManager.shared.authorizationStatus()
            switch status {
            case .denied:
                if store.preferences.remindersEnabled {
                    store.setRemindersEnabled(false)
                }
                reminderStatusMessage = "Notification permission denied. Enable notifications in iOS Settings."
            case .notDetermined:
                if store.preferences.remindersEnabled {
                    store.setRemindersEnabled(false)
                }
                reminderStatusMessage = nil
            case .authorized, .provisional, .ephemeral:
                if store.preferences.remindersEnabled {
                    reminderStatusMessage = "Reminders scheduled for the next 7 days (up to 64 notifications)."
                } else {
                    reminderStatusMessage = nil
                }
            @unknown default:
                break
            }
        }
    }

    private static var appVersion: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0.0"
    }

    private static func formattedBackupDate() -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: .now)
    }

    private func presentAlert(title: String, message: String) {
        alertTitle = title
        alertMessage = message
        showAlert = true
    }

    private func handleRemindersToggle(_ enabled: Bool) {
        if enabled {
            Task {
                let granted = await IOSNotificationManager.shared.requestAuthorization()
                store.setRemindersEnabled(granted)
                if granted {
                    reminderStatusMessage = "Reminders scheduled for the next 7 days (up to 64 notifications)."
                } else {
                    reminderStatusMessage = "Notification permission denied. Enable notifications in iOS Settings."
                }
            }
        } else {
            store.setRemindersEnabled(false)
            reminderStatusMessage = "Class-end reminders turned off."
        }
    }

    private func saveByokKey() {
        do {
            try IOSKeychainStore.shared.saveKey(byokDraftKey)
            byokDraftKey = ""
            hasByokKey = IOSKeychainStore.shared.hasKey
            byokStatusMessage = "Key saved securely in iOS Keychain."
        } catch {
            byokStatusMessage = error.localizedDescription
        }
    }

    private func clearByokKey() {
        IOSKeychainStore.shared.clearKey()
        byokDraftKey = ""
        hasByokKey = IOSKeychainStore.shared.hasKey
        byokStatusMessage = "Key removed from iOS Keychain."
    }
}

// MARK: - Semester Create / Edit Sheet

private struct SemesterEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore

    let existing: IOSSemester?

    @State private var name = ""
    @State private var startDate = BunkMathDate.date(fromEpochDay: BunkMathDate.todayEpochDay())
    @State private var endDate = BunkMathDate.date(fromEpochDay: BunkMathDate.todayEpochDay() + 120)
    @State private var targetPercent: Int = 75
    @State private var makeActive = true
    @State private var saveState: PulseConfirmState = .idle

    var body: some View {
        let canSave = !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty

        NavigationStack {
            Form {
                Section("Semester") {
                    TextField("Name (e.g. Spring 2027)", text: $name)
                        .textInputAutocapitalization(.words)
                    DatePicker("Start Date", selection: $startDate, displayedComponents: .date)
                    DatePicker("End Date", selection: $endDate, in: startDate..., displayedComponents: .date)
                }
                Section("Default Target") {
                    Text("\(targetPercent)%")
                        .bunkMathTextStyle(BunkMathMetricText.title)
                    VelocityTiltSlider(value: $targetPercent, range: 1...100)
                        .padding(.top, 26)
                }
                if existing == nil {
                    Section {
                        HStack {
                            Text("Set as active semester")
                                .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                            Spacer()
                            SquashSwitch(isOn: $makeActive, accessibilityLabelText: "Set as active semester")
                        }
                    }
                }
                Section {
                    PulseConfirmButton(
                        title: existing == nil ? "Create Semester" : "Save Semester",
                        state: saveState,
                        confirmedTitle: "Saved",
                        isEnabled: canSave
                    ) {
                        save()
                    }
                    .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                    .listRowBackground(Color.clear)
                }
                if let existing, store.semesters.count > 1 {
                    Section {
                        HoldToConfirmButton(
                            title: "Hold to Delete Semester",
                            systemImage: "trash",
                            isCapsule: false
                        ) {
                            store.deleteSemester(existing.id)
                            dismiss()
                        }
                        .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
                    } header: {
                        Text("Danger Zone")
                    } footer: {
                        Text("Deletes this semester and all its subjects, timetable slots, and attendance records.")
                    }
                }
            }
            .navigationTitle(existing == nil ? "New Semester" : "Edit Semester")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .onAppear {
                if let existing {
                    name = existing.name
                    startDate = BunkMathDate.date(fromEpochDay: existing.startDateEpochDay)
                    endDate = BunkMathDate.date(fromEpochDay: existing.endDateEpochDay)
                    targetPercent = existing.defaultTargetPercent
                    makeActive = existing.isActive
                }
            }
        }
    }

    private func save() {
        saveState = .saving
        let startEpoch = BunkMathDate.epochDay(from: startDate)
        let endEpoch = max(startEpoch, BunkMathDate.epochDay(from: endDate))
        let target = min(max(targetPercent, 1), 100)
        if var existing {
            existing.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
            existing.startDateEpochDay = startEpoch
            existing.endDateEpochDay = endEpoch
            existing.defaultTargetPercent = target
            if store.updateSemester(existing) {
                saveState = .confirmed
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                    dismiss()
                }
            } else {
                saveState = .idle
            }
        } else {
            if store.createSemester(
                name: name,
                startDateEpochDay: startEpoch,
                endDateEpochDay: endEpoch,
                defaultTargetPercent: target,
                makeActive: makeActive
            ) != nil {
                saveState = .confirmed
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                    dismiss()
                }
            } else {
                saveState = .idle
            }
        }
    }
}

private struct SettingsHoldConfirmSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    let title: String
    let message: String
    let confirmTitle: String
    let onConfirm: () -> Void
    let onCancel: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        NavigationStack {
            VStack(alignment: .leading, spacing: 18) {
                Text(title)
                    .bunkMathTextStyle(BunkMathTypography.headlineMedium)
                    .foregroundStyle(palette.textPrimary)
                Text(message)
                    .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                    .foregroundStyle(palette.textMuted)
                Spacer()
                HoldToConfirmButton(title: confirmTitle, systemImage: "exclamationmark.triangle") {
                    dismiss()
                    onConfirm()
                }
                Button("Cancel") {
                    onCancel()
                    dismiss()
                }
                .bunkMathTextStyle(BunkMathTypography.labelLarge)
                .foregroundStyle(palette.textPrimary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
            }
            .padding(20)
            .obsidianSheetBacking()
            .presentationDragIndicator(.visible)
            .presentationDetents([.height(300), .medium])
        }
    }
}
