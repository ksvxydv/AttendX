import SwiftUI
import UniformTypeIdentifiers

struct OnboardingView: View {
    @Environment(\.colorScheme) private var colorScheme
    @EnvironmentObject private var store: BunkMathStore
    @ObservedObject var themeManager: ThemeManager

    @State private var semesterName = Self.suggestedSemesterName()
    @State private var startDate: Date = Self.suggestedStartDate()
    @State private var endDate: Date = Self.suggestedEndDate()
    @State private var defaultTargetPercent: Int = 75
    @State private var saveState: PulseConfirmState = .idle

    @State private var showFileImporter = false
    @State private var pendingImportJson: String?
    @State private var pendingImportSummary: BackupSummary?
    @State private var showImportConfirm = false
    @State private var alertTitle = ""
    @State private var alertMessage = ""
    @State private var showAlert = false

    var body: some View {
        let palette = BunkMathPalette.interpolated(progress: themeManager.visualProgress)
        let isValidName = !semesterName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let isValidRange = BunkMathDate.epochDay(from: endDate) >= BunkMathDate.epochDay(from: startDate)

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 20) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("BUNKMATH • OFFLINE CORE")
                                .font(.caption2.weight(.semibold))
                                .tracking(1.1)
                                .foregroundStyle(palette.textMuted)
                            Text("Start your semester")
                                .font(.largeTitle.weight(.semibold))
                                .tracking(-0.6)
                                .foregroundStyle(palette.textPrimary)
                            Text("Set your term dates and target attendance threshold, or restore an existing BunkMath backup from Android.")
                                .font(.subheadline)
                                .foregroundStyle(palette.textMuted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.top, 12)
                        .maskedReveal(replayKey: "onboarding_header")

                        BunkMathHeroPanel(padding: 20) {
                            VStack(alignment: .leading, spacing: 16) {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text("SEMESTER NAME")
                                        .font(.caption2.weight(.medium))
                                        .tracking(0.8)
                                        .foregroundStyle(palette.textMuted)
                                    TextField("e.g. Spring 2027", text: $semesterName)
                                        .textInputAutocapitalization(.words)
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 10)
                                        .background(
                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                .fill(palette.subtleSurface)
                                        )
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                .strokeBorder(palette.border, lineWidth: 1)
                                        )
                                        .foregroundStyle(palette.textPrimary)
                                }

                                Divider().overlay(palette.border)

                                DatePicker(
                                    "Start Date",
                                    selection: $startDate,
                                    displayedComponents: .date
                                )
                                .foregroundStyle(palette.textPrimary)
                                .tint(palette.accentChrome)

                                DatePicker(
                                    "End Date",
                                    selection: $endDate,
                                    in: startDate...,
                                    displayedComponents: .date
                                )
                                .foregroundStyle(palette.textPrimary)
                                .tint(palette.accentChrome)

                                Divider().overlay(palette.border)

                                VStack(alignment: .leading, spacing: 8) {
                                    HStack {
                                        Text("DEFAULT TARGET")
                                            .font(.caption2.weight(.medium))
                                            .tracking(0.8)
                                            .foregroundStyle(palette.textMuted)
                                        Spacer()
                                        Text("\(defaultTargetPercent)%")
                                            .bunkMathTextStyle(BunkMathMetricText.title)
                                            .foregroundStyle(palette.textPrimary)
                                    }
                                    VelocityTiltSlider(value: $defaultTargetPercent, range: 1...100)
                                        .padding(.top, 20)
                                }

                                PulseConfirmButton(
                                    title: "Create Semester",
                                    state: saveState,
                                    confirmedTitle: "Created",
                                    savingTitle: "Creating…",
                                    isEnabled: isValidName && isValidRange,
                                    cornerRadius: 12
                                ) {
                                    createSemester()
                                }
                                .padding(.top, 4)
                            }
                        }
                        .maskedReveal(replayKey: "onboarding_hero", delay: 0.06)

                        Button {
                            showFileImporter = true
                        } label: {
                            HStack(spacing: 10) {
                                Image(systemName: "arrow.down.doc")
                                    .font(.subheadline.weight(.medium))
                                Text("Restore from BunkMath Backup (.json)")
                                    .font(.subheadline.weight(.medium))
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 13)
                            .background(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(palette.cardBackground)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(palette.border, lineWidth: 1)
                            )
                            .foregroundStyle(palette.textPrimary)
                        }
                        .accessibilityIdentifier("onboarding_restore_backup_button")

                        Text("100% offline • Your data stays on this device")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                            .frame(maxWidth: .infinity, alignment: .center)
                            .padding(.top, 4)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 16)
                }
            }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: [.json],
                allowsMultipleSelection: false
            ) { result in
                handleImportResult(result)
            }
            .alert("Restore Backup?", isPresented: $showImportConfirm, presenting: pendingImportSummary) { _ in
                Button("Cancel", role: .cancel) {
                    pendingImportJson = nil
                    pendingImportSummary = nil
                }
                Button("Restore") {
                    confirmImport()
                }
            } message: { summary in
                Text("This will import \(summary.semesterCount) semester(s), \(summary.subjectCount) subject(s), \(summary.timetableSlotCount) slot(s), and \(summary.attendanceRecordCount) attendance record(s).")
            }
            .alert(alertTitle, isPresented: $showAlert) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(alertMessage)
            }
        }
    }

    private func createSemester() {
        saveState = .saving
        let startEpoch = BunkMathDate.epochDay(from: startDate)
        let endEpoch = max(startEpoch, BunkMathDate.epochDay(from: endDate))
        let target = min(max(defaultTargetPercent, 1), 100)
        if store.createSemester(
            name: semesterName,
            startDateEpochDay: startEpoch,
            endDateEpochDay: endEpoch,
            defaultTargetPercent: target,
            excusedPolicy: .exclude,
            makeActive: true
        ) != nil {
            saveState = .confirmed
        } else {
            saveState = .idle
        }
    }

    private func handleImportResult(_ result: Result<[URL], Error>) {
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
                alertTitle = "Invalid Backup"
                alertMessage = error.localizedDescription
                showAlert = true
            }
        case .failure(let error):
            alertTitle = "Import Failed"
            alertMessage = error.localizedDescription
            showAlert = true
        }
    }

    private func confirmImport() {
        guard let raw = pendingImportJson else { return }
        pendingImportJson = nil
        pendingImportSummary = nil
        do {
            let summary = try store.importBackupJson(raw)
            themeManager.mode = store.preferences.themeMode.appearanceMode
            if let warning = summary.preferencesRestoreWarning {
                alertTitle = "Restored with Warning"
                alertMessage = "Data was restored, but some preferences could not be applied: \(warning)"
                showAlert = true
            }
        } catch {
            alertTitle = "Restore Failed"
            alertMessage = error.localizedDescription
            showAlert = true
        }
    }

    private static func suggestedSemesterName() -> String {
        let components = Calendar.current.dateComponents([.year, .month], from: .now)
        let year = components.year ?? 2026
        let month = components.month ?? 1
        return month >= 7 ? "Fall \(year)" : "Spring \(year)"
    }

    private static func suggestedStartDate() -> Date {
        let today = BunkMathDate.todayEpochDay()
        return BunkMathDate.date(fromEpochDay: today - 14)
    }

    private static func suggestedEndDate() -> Date {
        let today = BunkMathDate.todayEpochDay()
        return BunkMathDate.date(fromEpochDay: today + 120)
    }
}
