import BunkMathShared
import SwiftUI
import UIKit

struct AnalyticsView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @EnvironmentObject private var store: BunkMathStore
    @Binding var selectedWhatIfSubjectId: String?
    let onOpenSettings: () -> Void

    @State private var attendClasses = 0
    @State private var skipClasses = 0
    @State private var unitsPerClass = 1
    @State private var trendGranularity: TrendGranularity = .weekly

    @State private var leaveFromDate: Date = BunkMathDate.date(fromEpochDay: BunkMathDate.todayEpochDay())
    @State private var leaveToDate: Date = BunkMathDate.date(fromEpochDay: BunkMathDate.todayEpochDay() + 3)

    @State private var shareItem: ShareFileItem?
    @State private var exportErrorMessage: String?
    @State private var showExportError = false
    @State private var isExportingPdf = false
    @State private var isExportingPng = false
    @State private var exportFailedPdf = false
    @State private var exportFailedPng = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let overall = store.overallSummary()
        let simulation = store.simulateWhatIf(
            subjectId: selectedWhatIfSubjectId,
            attendClasses: attendClasses,
            skipClasses: skipClasses,
            unitsPerClass: unitsPerClass
        )
        let leaveFromEpoch = BunkMathDate.epochDay(from: leaveFromDate)
        let leaveToEpoch = max(leaveFromEpoch, BunkMathDate.epochDay(from: leaveToDate))
        let leavePlan = store.planLeave(fromEpochDay: leaveFromEpoch, toEpochDay: leaveToEpoch)

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        whatIfCard(simulation: simulation, palette: palette)
                            .maskedReveal(replayKey: "analytics_hero")
                        leavePlannerCard(plan: leavePlan, palette: palette)
                        breakdownCard(overall: overall, palette: palette)
                        reportExportCard(palette: palette)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                }
            }
            .navigationTitle("Analytics")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Menu {
                        Button {
                            exportReport(format: .pdf)
                        } label: {
                            Label("Export PDF Report", systemImage: "doc.richtext")
                        }
                        Button {
                            exportReport(format: .png)
                        } label: {
                            Label("Export PNG Image", systemImage: "photo")
                        }
                    } label: {
                        Image(systemName: "square.and.arrow.up")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Export Report")

                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Settings")
                }
            }
            .sheet(item: $shareItem) { item in
                ActivityShareSheet(items: [item.url])
            }
            .alert("Export Failed", isPresented: $showExportError) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(exportErrorMessage ?? "Could not generate report.")
            }
            .onChange(of: selectedWhatIfSubjectId) { _, _ in
                attendClasses = 0
                skipClasses = 0
            }
            .onChange(of: leaveFromDate) { _, newStart in
                if leaveToDate < newStart {
                    leaveToDate = newStart
                }
            }
        }
    }

    // MARK: - Interactive What-If Simulator

    @ViewBuilder
    private func whatIfCard(simulation: SimulationSnapshot?, palette: BunkMathPalette) -> some View {
        BunkMathHeroPanel {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("WHAT-IF SIMULATOR")
                            .font(.caption2.weight(.semibold))
                            .tracking(0.9)
                            .foregroundStyle(palette.textMuted)
                        if let simulation {
                            Text("From \(simulation.current.attendedOverTotalLabel) (\(simulation.current.formattedPercentage))")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(palette.textMuted)
                        }
                    }
                    Spacer()
                    if let simulation {
                        SharedStatusPill(
                            title: simulation.simulated.standing.badgeLabel,
                            isOnTrack: simulation.simulated.isOnTrack
                        )
                    }
                }

                // Target selector: Overall or any active subject
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        targetPill(
                            title: "Overall",
                            isSelected: selectedWhatIfSubjectId == nil,
                            palette: palette
                        ) {
                            selectedWhatIfSubjectId = nil
                        }
                        ForEach(store.activeSubjects) { subject in
                            targetPill(
                                title: subject.code?.isEmpty == false ? subject.code! : subject.name,
                                isSelected: selectedWhatIfSubjectId == subject.id,
                                palette: palette
                            ) {
                                selectedWhatIfSubjectId = subject.id
                            }
                        }
                    }
                }

                if let simulation {
                    HStack(alignment: .lastTextBaseline, spacing: 10) {
                        Text(simulation.simulated.formattedPercentage)
                            .bunkMathTextStyle(BunkMathTypography.displayMedium)
                            .foregroundStyle(palette.textPrimary)
                        Text(simulation.deltaFormatted)
                            .bunkMathTextStyle(BunkMathMetricText.body)
                            .foregroundStyle(deltaColor(simulation, palette: palette))
                    }

                    BunkMathEligibilityBar(
                        progressFraction: simulation.simulated.progressFraction,
                        targetPercent: simulation.simulated.targetPercent,
                        isOnTrack: simulation.simulated.isOnTrack
                    )

                    HStack(spacing: 10) {
                        SharedMetricChip(
                            label: "Projected",
                            value: simulation.simulated.attendedOverTotalLabel
                        )
                        SharedMetricChip(
                            label: simulation.simulated.isOnTrack ? "Buffer" : "Recovery",
                            value: simulation.simulated.isOnTrack
                                ? "\(simulation.bufferRemainingUnits) can skip"
                                : (simulation.isPossibleToRecover
                                   ? "\(simulation.recoveryNeededUnits) to attend"
                                   : "Unreachable")
                        )
                    }

                    Divider().overlay(palette.border)

                    HStack {
                        Text("Units per class")
                            .bunkMathTextStyle(BunkMathTypography.labelSmall)
                            .foregroundStyle(palette.textMuted)
                        Spacer()
                        GlidingSegmentedControl(
                            options: [1, 2, 3],
                            selection: $unitsPerClass,
                            cornerRadius: 9,
                            minItemHeight: 30,
                            label: { "\($0)x" }
                        )
                        .frame(width: 144)
                    }

                    stepRow(
                        label: "Attend upcoming",
                        value: attendClasses,
                        palette: palette,
                        onDecrement: { attendClasses = max(0, attendClasses - 1) },
                        onIncrement: { attendClasses = min(60, attendClasses + 1) }
                    )

                    stepRow(
                        label: "Skip upcoming",
                        value: skipClasses,
                        palette: palette,
                        onDecrement: { skipClasses = max(0, skipClasses - 1) },
                        onIncrement: { skipClasses = min(60, skipClasses + 1) }
                    )

                    if attendClasses > 0 || skipClasses > 0 {
                        Button("Reset Simulation") {
                            attendClasses = 0
                            skipClasses = 0
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.textMuted)
                    }
                } else {
                    Text("Add subjects and log classes to simulate future attendance scenarios.")
                        .font(.subheadline)
                        .foregroundStyle(palette.textMuted)
                }
            }
        }
    }

    private func targetPill(
        title: String,
        isSelected: Bool,
        palette: BunkMathPalette,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(.medium))
                .lineLimit(1)
                .padding(.horizontal, 11)
                .padding(.vertical, 6)
                .background(
                    Capsule().fill(isSelected ? palette.textPrimary : palette.subtleSurface)
                )
                .overlay(
                    Capsule().strokeBorder(isSelected ? palette.textPrimary : palette.border, lineWidth: 1)
                )
                .foregroundStyle(
                    isSelected
                        ? (palette.isDark ? Color.black : Color.white)
                        : palette.textPrimary
                )
        }
        .buttonStyle(.plain)
    }

    private func stepRow(
        label: String,
        value: Int,
        palette: BunkMathPalette,
        onDecrement: @escaping () -> Void,
        onIncrement: @escaping () -> Void
    ) -> some View {
        HStack {
            Text(label)
                .font(.subheadline)
                .foregroundStyle(palette.textPrimary)
            Spacer()
            HStack(spacing: 12) {
                Button(action: onDecrement) {
                    Text("−1")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .frame(width: 34, height: 28)
                        .background(Capsule().fill(palette.subtleSurface))
                        .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                        .foregroundStyle(palette.textPrimary)
                }
                .buttonStyle(.plain)

                Text("\(value)")
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .frame(minWidth: 24)
                    .foregroundStyle(palette.textPrimary)

                Button(action: onIncrement) {
                    Text("+1")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .frame(width: 34, height: 28)
                        .background(Capsule().fill(palette.subtleSurface))
                        .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                        .foregroundStyle(palette.textPrimary)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func deltaColor(_ simulation: SimulationSnapshot, palette: BunkMathPalette) -> Color {
        guard let delta = simulation.deltaHundredths, delta != 0 else { return palette.textMuted }
        if delta > 0 {
            return palette.isDark ? palette.status.onPresentSoft : palette.textPrimary
        }
        return palette.status.absentAccent
    }

    // MARK: - Read-Only Leave Planner

    private func leavePlannerCard(plan: LeavePlanResult?, palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 16) {
            VStack(alignment: .leading, spacing: 12) {
                SectionHeaderLabel(title: "Leave Planner", trailing: "Read-only")

                HStack(spacing: 12) {
                    DatePicker("From", selection: $leaveFromDate, displayedComponents: .date)
                        .labelsHidden()
                        .tint(palette.accentChrome)
                    Image(systemName: "arrow.right")
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                    DatePicker("To", selection: $leaveToDate, in: leaveFromDate..., displayedComponents: .date)
                        .labelsHidden()
                        .tint(palette.accentChrome)
                }

                if let plan {
                    let missedUnits = plan.totalMissedUnits
                    let missedClasses = plan.totalMissedClassesCount
                    HStack(alignment: .top, spacing: 8) {
                        SharedMetricChip(
                            label: "Missed",
                            value: "\(missedClasses)",
                            subtitle: missedUnits != missedClasses ? "\(missedUnits) units" : nil,
                            fillHeight: true
                        )
                        SharedMetricChip(
                            label: "Holidays",
                            value: "\(plan.excludedHolidayDays)",
                            fillHeight: true
                        )
                        SharedMetricChip(
                            label: "Drops Low",
                            value: "\(plan.dropsBelowTargetCount)",
                            fillHeight: true
                        )
                    }
                    .fixedSize(horizontal: false, vertical: true)

                    let impacted = plan.subjectImpacts.filter { $0.missedUnits > 0 }
                    if impacted.isEmpty {
                        Text("No scheduled classes fall in this range (holidays excluded).")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                    } else {
                        Divider().overlay(palette.border)
                        ForEach(impacted, id: \.subject.id) { impact in
                            let sim = SimulationSnapshot(result: impact.simulation)
                            let statusInfo = leaveStatusInfo(impact.impactStatus)
                            HStack(spacing: 10) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(impact.subject.name)
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(palette.textPrimary)
                                        .lineLimit(1)
                                    let unitLabel = impact.missedUnits == 1 ? "unit" : "units"
                                    Text("−\(impact.missedUnits) \(unitLabel) · \(sim.current.formattedPercentage) → \(sim.simulated.formattedPercentage)")
                                        .font(.caption2.monospacedDigit())
                                        .foregroundStyle(palette.textMuted)
                                }
                                Spacer()
                                SharedStatusPill(
                                    title: statusInfo.label,
                                    isOnTrack: statusInfo.isSafe,
                                    compact: true
                                )
                            }
                        }
                    }
                } else {
                    Text("Create a semester and timetable to preview leave impact.")
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                }
            }
        }
    }

    private func leaveStatusInfo(_ status: LeaveImpactStatus) -> (label: String, isSafe: Bool) {
        switch status {
        case .staysSafe: ("Safe", true)
        case .dropsBelowTarget: ("Drops Low", false)
        case .staysBelowTarget: ("Still Low", false)
        case .noClassesInRange: ("No Class", true)
        default: ("Safe", true)
        }
    }

    // MARK: - Overall & Per-Subject Breakdown

    private func breakdownCard(overall: AttendanceSnapshot?, palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 16) {
            VStack(alignment: .leading, spacing: 12) {
                SectionHeaderLabel(
                    title: "Subject Breakdown",
                    trailing: overall.map { "Overall \($0.formattedPercentage)" }
                )

                GlidingSegmentedControl(
                    options: [TrendGranularity.weekly, TrendGranularity.monthly],
                    selection: $trendGranularity,
                    cornerRadius: 9,
                    minItemHeight: 34,
                    label: { $0 == .weekly ? "Weekly" : "Monthly" }
                )

                if store.activeSubjects.isEmpty {
                    Text("No active subjects yet.")
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                } else {
                    ForEach(store.activeSubjects) { subject in
                        if let snapshot = store.subjectSummary(for: subject) {
                            let trend = store.trendPoints(for: subject, granularity: trendGranularity)
                            VStack(alignment: .leading, spacing: 6) {
                                HStack(spacing: 8) {
                                    Circle()
                                        .fill(subject.swiftUIColor)
                                        .frame(width: 7, height: 7)
                                    Text(subject.name)
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(palette.textPrimary)
                                        .lineLimit(1)
                                    Spacer()
                                    Text(snapshot.attendedOverTotalLabel)
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(palette.textMuted)
                                    Text(snapshot.formattedPercentage)
                                        .font(.subheadline.weight(.semibold).monospacedDigit())
                                        .foregroundStyle(palette.textPrimary)
                                        .frame(minWidth: 52, alignment: .trailing)
                                }

                                BunkMathEligibilityBar(
                                    progressFraction: snapshot.progressFraction,
                                    targetPercent: snapshot.targetPercent,
                                    isOnTrack: snapshot.isOnTrack
                                )

                                if trend.count >= 2 {
                                    MiniTrendSparkline(points: trend, targetPercent: snapshot.targetPercent, palette: palette)
                                        .frame(height: 22)
                                }
                            }
                            if subject.id != store.activeSubjects.last?.id {
                                Divider().overlay(palette.border)
                            }
                        }
                    }
                }
            }
        }
    }

    // MARK: - Shareable Monochrome Report Export

    private func reportExportCard(palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 16) {
            VStack(alignment: .leading, spacing: 10) {
                SectionHeaderLabel(title: "Monochrome Report")
                Text("Generate a clean, offline black-and-white attendance report.")
                    .font(.caption)
                    .foregroundStyle(palette.textMuted)

                HStack(spacing: 10) {
                    MorphingProgressButton(
                        label: "Export PDF",
                        systemImage: "doc.richtext",
                        isBusy: isExportingPdf,
                        isFailed: exportFailedPdf,
                        isEnabled: !isExportingPng,
                        style: .primary
                    ) {
                        exportReport(format: .pdf)
                    }

                    MorphingProgressButton(
                        label: "Export PNG",
                        systemImage: "photo",
                        isBusy: isExportingPng,
                        isFailed: exportFailedPng,
                        isEnabled: !isExportingPdf,
                        style: .secondary
                    ) {
                        exportReport(format: .png)
                    }
                }
            }
        }
    }

    private enum ReportFormat {
        case pdf
        case png
    }

    private func exportReport(format: ReportFormat) {
        switch format {
        case .pdf:
            isExportingPdf = true
            exportFailedPdf = false
        case .png:
            isExportingPng = true
            exportFailedPng = false
        }

        let reportData = store.generateReportData()
        Task { @MainActor in
            defer {
                if format == .pdf { isExportingPdf = false } else { isExportingPng = false }
            }
            do {
                let fileURL: URL
                switch format {
                case .pdf:
                    fileURL = try AttendanceReportExporter.generatePDF(report: reportData)
                case .png:
                    fileURL = try AttendanceReportExporter.generatePNG(report: reportData)
                }
                shareItem = ShareFileItem(url: fileURL)
            } catch {
                if format == .pdf { exportFailedPdf = true } else { exportFailedPng = true }
                exportErrorMessage = error.localizedDescription
                showExportError = true
            }
        }
    }
}

private struct MiniTrendSparkline: View {
    let points: [AttendanceTrendPoint]
    let targetPercent: Int
    let palette: BunkMathPalette

    var body: some View {
        GeometryReader { geometry in
            let values = points.compactMap { $0.cumulativePercent?.doubleValue }
            let width = geometry.size.width
            let height = geometry.size.height

            Path { path in
                guard values.count >= 2 else { return }
                let step = width / CGFloat(values.count - 1)
                for (index, val) in values.enumerated() {
                    let normalized = min(max(val / 100.0, 0), 1)
                    let x = CGFloat(index) * step
                    let y = height * (1 - CGFloat(normalized))
                    if index == 0 {
                        path.move(to: CGPoint(x: x, y: y))
                    } else {
                        path.addLine(to: CGPoint(x: x, y: y))
                    }
                }
            }
            .stroke(palette.textMuted, style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round))
        }
    }
}

private struct ShareFileItem: Identifiable {
    let id = UUID()
    let url: URL
}

private struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
