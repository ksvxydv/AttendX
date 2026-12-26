import BunkMathShared
import SwiftUI

struct TodayView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @EnvironmentObject private var store: BunkMathStore
    let onOpenSettings: () -> Void

    @State private var showExtraClassSheet = false
    @State private var showCalendarSheet = false
    @State private var isUnmarkedExpanded = true
    @State private var undoBanner: BulkUndoBanner?

    private var todayEpochDay: Int64 {
        BunkMathDate.todayEpochDay()
    }

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let semester = store.activeSemester
        let overall = store.overallSummary()
        let todayHoliday = store.holiday(for: todayEpochDay)
        let inSemesterBounds = semester?.containsEpochDay(todayEpochDay) ?? false
        let scheduled = store.scheduledOccurrences(for: todayEpochDay)
        let extras = store.extraClassRecords(for: todayEpochDay)
        let unmarkedGroups = store.unmarkedPastDayGroups(before: todayEpochDay)
        let scheduledStatuses = scheduled.map {
            store.record(forSlotId: $0.slot.id, dateEpochDay: todayEpochDay)?.status
        }
        let contextualIllustration = TodayIllustrationState.resolve(
            scheduledStatuses: scheduledStatuses,
            extraStatuses: extras.map(\.status)
        )
        let stateAnimation = reduceMotion ? BunkMathMotion.reduceMotionFade : BunkMathMotion.settleSpring

        NavigationStack {
            ZStack(alignment: .bottom) {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        overallHeroCard(
                            overall: overall,
                            semester: semester,
                            palette: palette
                        )
                        .maskedReveal(replayKey: "today_hero")

                        if !inSemesterBounds, let semester {
                            infoBanner(
                                icon: "calendar.badge.exclamationmark",
                                title: "Outside semester dates",
                                subtitle: "\(semester.name) runs \(BunkMathDate.formatDayMonth(semester.startDateEpochDay)) – \(BunkMathDate.formatDayMonthYear(semester.endDateEpochDay)).",
                                palette: palette
                            )
                        } else if let todayHoliday {
                            TodayHolidayBanner(label: todayHoliday.label) {
                                BunkMathHaptics.selection()
                                withAnimation(stateAnimation) {
                                    store.toggleHoliday(for: todayEpochDay)
                                }
                            }
                            .transition(
                                reduceMotion
                                    ? .opacity
                                    : .opacity.combined(with: .move(edge: .top))
                            )
                        }

                        // Today's Classes Section
                        VStack(alignment: .leading, spacing: 10) {
                            SectionHeaderLabel(
                                title: "Today's Classes",
                                trailing: scheduled.isEmpty && extras.isEmpty
                                    ? nil
                                    : "\((scheduled.count + extras.count)) \(scheduled.count + extras.count == 1 ? "session" : "sessions")"
                            )

                            if let contextualIllustration {
                                VStack(spacing: 10) {
                                    TodayContextualIllustrationCard(
                                        state: contextualIllustration,
                                        subtitleOverride: contextualIllustration.subtitle(
                                            hasSubjects: !store.activeSubjects.isEmpty,
                                            isHoliday: todayHoliday != nil
                                        )
                                    )
                                    .id(contextualIllustration)

                                    if contextualIllustration == .noClasses && !store.activeSubjects.isEmpty {
                                        Button {
                                            BunkMathHaptics.impact(.light)
                                            showExtraClassSheet = true
                                        } label: {
                                            Label("Add Extra Class", systemImage: "plus")
                                                .font(.caption.weight(.semibold))
                                                .padding(.horizontal, 14)
                                                .padding(.vertical, 8)
                                                .background(Capsule().fill(palette.textPrimary))
                                                .foregroundStyle(palette.isDark ? Color.black : Color.white)
                                        }
                                        .magneticPressFeedback()
                                    }
                                }
                                .transition(
                                    reduceMotion
                                        ? .opacity
                                        : .opacity.combined(with: .scale(scale: 0.96))
                                )
                            }

                            if !scheduled.isEmpty {
                                ForEach(scheduled, id: \.slot.id) { occurrence in
                                    if let subject = store.subject(byId: occurrence.slot.subjectId) {
                                        ScheduledClassRow(
                                            occurrence: occurrence,
                                            subject: subject,
                                            record: store.record(forSlotId: occurrence.slot.id, dateEpochDay: todayEpochDay),
                                            onMark: { status in
                                                withAnimation(stateAnimation) {
                                                    store.markSlot(occurrence.slot, dateEpochDay: todayEpochDay, status: status)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        .animation(stateAnimation, value: contextualIllustration)

                        // Extra / Orphaned Classes for Today
                        if !extras.isEmpty {
                            VStack(alignment: .leading, spacing: 10) {
                                SectionHeaderLabel(
                                    title: "Extra & Makeup Classes",
                                    trailing: "\(extras.count)"
                                )

                                ForEach(extras) { record in
                                    if let subject = store.subject(byId: record.subjectId) {
                                        ExtraClassRow(
                                            record: record,
                                            subject: subject,
                                            onMark: { status in
                                                withAnimation(stateAnimation) {
                                                    store.updateRecordStatus(record, status: status)
                                                }
                                            },
                                            onDelete: {
                                                withAnimation(stateAnimation) {
                                                    store.deleteRecord(record.id)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Unmarked Past Days (Bulk Catch-Up)
                        if !unmarkedGroups.isEmpty {
                            VStack(spacing: 0) {
                                DisclosureGroup(isExpanded: $isUnmarkedExpanded) {
                                    VStack(spacing: 10) {
                                        ForEach(unmarkedGroups) { group in
                                            unmarkedDayRow(group: group, palette: palette)
                                        }
                                    }
                                    .padding(.top, 10)
                                } label: {
                                    HStack(spacing: 10) {
                                        TodayCatchUpPulseIcon(tint: palette.status.onAbsentSoft)
                                        Text("Unmarked Past Days")
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(palette.status.onAbsentSoft)
                                        Spacer()
                                        Text("\(unmarkedGroups.count)")
                                            .font(.caption.weight(.semibold).monospacedDigit())
                                            .foregroundStyle(palette.status.onAbsentSoft)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 2)
                                            .background(Capsule().fill(palette.status.onAbsentSoft.opacity(palette.isDark ? 0.16 : 0.10)))
                                            .overlay(Capsule().strokeBorder(palette.status.absentAccent.opacity(0.35), lineWidth: 1))
                                    }
                                }
                                .tint(palette.status.onAbsentSoft)
                            }
                            .padding(14)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(palette.status.absentSoftBackground.opacity(palette.isDark ? 0.55 : 0.85))
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(palette.status.absentAccent.opacity(0.35), lineWidth: 1)
                            )
                            .maskedReveal(replayKey: "today_catchup", delay: 0.05)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 10)
                    .padding(.bottom, undoBanner == nil ? 24 : 84)
                }

                if let banner = undoBanner {
                    UndoToastBanner(
                        message: banner.message,
                        onUndo: {
                            withAnimation(.spring(duration: 0.28)) {
                                store.undoBulkSnapshot(banner.snapshot)
                                undoBanner = nil
                            }
                        },
                        onDismiss: {
                            withAnimation(.easeOut(duration: 0.2)) {
                                undoBanner = nil
                            }
                        }
                    )
                    .padding(.bottom, 12)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .navigationTitle("Today")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        showCalendarSheet = true
                    } label: {
                        Image(systemName: "calendar")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Quick Calendar")

                    Button {
                        showExtraClassSheet = true
                    } label: {
                        Image(systemName: "plus")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .disabled(store.activeSubjects.isEmpty)
                    .accessibilityLabel("Add Extra Class")

                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Settings")
                }
            }
            .sheet(isPresented: $showExtraClassSheet) {
                ExtraClassSheet(dateEpochDay: todayEpochDay)
                    .environmentObject(store)
            }
            .sheet(isPresented: $showCalendarSheet) {
                QuickCalendarSheet()
                    .environmentObject(store)
            }
        }
    }

    @ViewBuilder
    private func overallHeroCard(
        overall: AttendanceSnapshot?,
        semester: IOSSemester?,
        palette: BunkMathPalette
    ) -> some View {
        let snapshot = overall ?? SharedDomainBridge.calculate(
            presentUnits: 0,
            absentUnits: 0,
            targetPercent: semester?.defaultTargetPercent ?? 75
        )

        BunkMathHeroPanel {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .center, spacing: 20) {
                    CosmicOrbitalRing(
                        percentageText: snapshot.formattedPercentage,
                        progressFraction: snapshot.progressFraction,
                        isOnTrack: snapshot.isOnTrack,
                        targetPercent: snapshot.targetPercent,
                        ringSize: 112
                    )

                    VStack(alignment: .leading, spacing: 6) {
                        Text(semester?.name.uppercased() ?? "OVERALL ATTENDANCE")
                            .font(.caption2.weight(.semibold))
                            .tracking(0.8)
                            .foregroundStyle(palette.textMuted)
                        Text(BunkMathDate.formatWeekdayDayMonth(todayEpochDay))
                            .bunkMathTextStyle(BunkMathTypography.labelSmall)
                            .foregroundStyle(palette.textMuted)
                        Text("\(snapshot.presentUnits) / \(snapshot.totalCountedUnits) classes attended")
                            .bunkMathTextStyle(BunkMathTypography.titleMedium)
                            .foregroundStyle(palette.textPrimary)
                            .contentTransition(.numericText())
                            .lineLimit(2)
                        Text(heroBreakdownLabel(snapshot: snapshot))
                            .bunkMathTextStyle(BunkMathMetricText.code)
                            .foregroundStyle(palette.textMuted)
                            .contentTransition(.numericText())
                            .lineLimit(2)
                        BunkMathEligibilityBar(
                            progressFraction: snapshot.progressFraction,
                            targetPercent: snapshot.targetPercent,
                            isOnTrack: snapshot.isOnTrack
                        )
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                HStack(spacing: 8) {
                    SharedStatusPill(
                        title: snapshot.standing.title,
                        isOnTrack: snapshot.isOnTrack
                    )
                    Text("Target \(snapshot.targetPercent)%")
                        .bunkMathTextStyle(BunkMathMetricText.code)
                        .foregroundStyle(palette.textMuted)
                }
            }
        }
    }

    private func heroBreakdownLabel(snapshot: AttendanceSnapshot) -> String {
        var text = "\(snapshot.presentUnits) attended · \(snapshot.absentUnits) missed"
        if snapshot.excusedUnits > 0 {
            text += " · \(snapshot.excusedUnits) excused"
        }
        return text
    }

    private func infoBanner(
        icon: String,
        title: String,
        subtitle: String,
        palette: BunkMathPalette
    ) -> some View {
        BunkMathCard(padding: 12) {
            HStack(spacing: 10) {
                Image(systemName: icon)
                    .foregroundStyle(palette.textPrimary)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(palette.textPrimary)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                }
            }
        }
    }

    private func unmarkedDayRow(group: UnmarkedDayGroup, palette: BunkMathPalette) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(BunkMathDate.formatWeekdayDayMonth(group.epochDay))
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(palette.textPrimary)
                Text("\(group.unmarkedCount) of \(group.totalScheduledCount) unmarked")
                    .font(.caption)
                    .foregroundStyle(palette.textMuted)
            }

            Spacer()

            Menu {
                Button {
                    applyBulkMark(dateEpochDay: group.epochDay, status: .present)
                } label: {
                    Label("Mark All Present", systemImage: "checkmark.circle")
                }
                Button {
                    applyBulkMark(dateEpochDay: group.epochDay, status: .absent)
                } label: {
                    Label("Mark All Absent", systemImage: "xmark.circle")
                }
                Button {
                    applyBulkMark(dateEpochDay: group.epochDay, status: .cancelled)
                } label: {
                    Label("Mark All Cancelled", systemImage: "slash.circle")
                }
            } label: {
                HStack(spacing: 4) {
                    Text("Mark All")
                        .font(.caption.weight(.semibold))
                    Image(systemName: "chevron.down")
                        .font(.caption2.weight(.semibold))
                }
                .foregroundStyle(palette.textPrimary)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(Capsule().fill(palette.subtleSurface))
                .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
            }
        }
        .padding(.vertical, 4)
    }

    private func applyBulkMark(dateEpochDay: Int64, status: IOSAttendanceStatus) {
        if let snapshot = store.markDayGroup(dateEpochDay: dateEpochDay, status: status, overwriteExisting: false),
           snapshot.updatedCount > 0 {
            withAnimation(.spring(duration: 0.28)) {
                undoBanner = BulkUndoBanner(snapshot: snapshot, appliedStatus: status)
            }
        }
    }
}

// MARK: - Class Rows

private struct ScheduledClassRow: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let occurrence: IOSScheduledOccurrence
    let subject: IOSSubject
    let record: IOSAttendanceRecord?
    let onMark: (IOSAttendanceStatus) -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let slot = occurrence.slot
        let cleanRoom = BunkMathDate.cleanRoomLabel(slot.roomNumber)
        let meetingURL = BunkMathDate.parseMeetingURL(subject.meetingUrl)

        BunkMathCard(padding: 13) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 10) {
                    RoundedRectangle(cornerRadius: 2, style: .continuous)
                        .fill(subject.swiftUIColor)
                        .frame(width: 4, height: 34)
                        .padding(.top, 2)

                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(subject.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(palette.textPrimary)
                                .lineLimit(1)
                            ComponentBadge(type: slot.componentType)
                            if slot.units > 1 {
                                UnitsBadge(units: slot.units)
                            }
                        }

                        HStack(spacing: 8) {
                            Text(BunkMathDate.formatTimeRange(
                                startMinutes: slot.startTimeMinutes,
                                endMinutes: slot.endTimeMinutes
                            ))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(palette.textMuted)

                            if let cleanRoom {
                                Text("· \(cleanRoom)")
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted)
                                    .lineLimit(1)
                            }
                        }
                    }

                    Spacer(minLength: 4)

                    if let meetingURL {
                        Link(destination: meetingURL) {
                            Image(systemName: "video")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(palette.textPrimary)
                                .padding(7)
                                .background(Circle().fill(palette.subtleSurface))
                                .overlay(Circle().strokeBorder(palette.border, lineWidth: 1))
                        }
                        .accessibilityLabel("Join \(subject.name)")
                    }
                }

                HStack(spacing: 7) {
                    AttendanceActionPill(
                        status: .present,
                        isSelected: record?.status == .present,
                        action: { onMark(.present) }
                    )
                    AttendanceActionPill(
                        status: .absent,
                        isSelected: record?.status == .absent,
                        action: { onMark(.absent) }
                    )
                    AttendanceActionPill(
                        status: .cancelled,
                        isSelected: record?.status == .cancelled,
                        action: { onMark(.cancelled) }
                    )

                    Spacer(minLength: 0)

                    Menu {
                        Button {
                            onMark(.excused)
                        } label: {
                            Label(
                                record?.status == .excused ? "Remove Excused" : "Mark Excused",
                                systemImage: "shield"
                            )
                        }
                    } label: {
                        Image(systemName: record?.status == .excused ? "shield.fill" : "ellipsis")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(record?.status == .excused ? palette.status.excusedAccent : palette.textMuted)
                            .frame(width: 30, height: 28)
                            .background(Capsule().fill(palette.subtleSurface))
                            .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                    }
                    .accessibilityLabel("More status options")
                }
            }
        }
    }
}

private struct ExtraClassRow: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let record: IOSAttendanceRecord
    let subject: IOSSubject
    let onMark: (IOSAttendanceStatus) -> Void
    let onDelete: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        BunkMathCard(padding: 13) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Circle()
                        .fill(subject.swiftUIColor)
                        .frame(width: 8, height: 8)
                    Text(subject.name)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.textPrimary)
                        .lineLimit(1)
                    ComponentBadge(type: record.componentType)
                    UnitsBadge(units: record.unitsSnapshot)
                    Spacer()
                    Text(record.slotId == nil ? "Extra" : "Previous slot")
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(palette.textMuted)
                    Button(role: .destructive, action: onDelete) {
                        Image(systemName: "trash")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                    }
                    .accessibilityLabel("Delete record")
                }

                if let note = record.note, !note.isEmpty {
                    Text(note)
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                }

                HStack(spacing: 7) {
                    AttendanceActionPill(status: .present, isSelected: record.status == .present) {
                        onMark(.present)
                    }
                    AttendanceActionPill(status: .absent, isSelected: record.status == .absent) {
                        onMark(.absent)
                    }
                    AttendanceActionPill(status: .cancelled, isSelected: record.status == .cancelled) {
                        onMark(.cancelled)
                    }
                    AttendanceActionPill(status: .excused, isSelected: record.status == .excused, compact: true) {
                        onMark(.excused)
                    }
                }
            }
        }
    }
}

// MARK: - Extra / Makeup Class Sheet

struct ExtraClassSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore

    let dateEpochDay: Int64

    @State private var selectedSubjectId: String = ""
    @State private var componentType: IOSComponentType = .lecture
    @State private var units: Int = 1
    @State private var status: IOSAttendanceStatus = .present
    @State private var note: String = ""
    @State private var saveState: PulseConfirmState = .idle

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        NavigationStack {
            Form {
                Section("Class Details") {
                    Picker("Subject", selection: $selectedSubjectId) {
                        ForEach(store.activeSubjects) { subject in
                            Text(subject.code.map { "\($0) · \(subject.name)" } ?? subject.name)
                                .tag(subject.id)
                        }
                    }

                    GlidingSegmentedControl(
                        options: IOSComponentType.allCases,
                        selection: $componentType,
                        label: { "\($0.displayName)" }
                    )
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .onChange(of: componentType) { _, newValue in
                        if newValue == .lab {
                            units = store.preferences.defaultLabUnits
                        }
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Text("Units")
                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                            .foregroundStyle(palette.textPrimary)
                        GlidingSegmentedControl(
                            options: [1, 2, 3],
                            selection: $units,
                            label: { "\($0)x" }
                        )
                    }
                }

                Section("Status · \(BunkMathDate.formatDayMonthYear(dateEpochDay))") {
                    GlidingSegmentedControl(
                        options: IOSAttendanceStatus.allCases,
                        selection: $status,
                        horizontalPadding: 3,
                        label: { status in
                            switch status {
                            case .present: "Pres"
                            case .absent: "Abs"
                            case .cancelled: "Canc"
                            case .excused: "Excu"
                            }
                        }
                    )
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))

                    TextField("Note (optional)", text: $note)
                }

                Section {
                    PulseConfirmButton(
                        title: "Save Extra Class",
                        state: saveState,
                        confirmedTitle: "Saved",
                        isEnabled: store.subject(byId: selectedSubjectId) != nil
                    ) {
                        if let subject = store.subject(byId: selectedSubjectId) {
                            saveState = .saving
                            store.addExtraClass(
                                subject: subject,
                                componentType: componentType,
                                units: units,
                                status: status,
                                dateEpochDay: dateEpochDay,
                                note: note
                            )
                            saveState = .confirmed
                            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                                dismiss()
                            }
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                    .listRowBackground(Color.clear)
                }
            }
            .navigationTitle("Extra Class")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .onAppear {
                if selectedSubjectId.isEmpty {
                    selectedSubjectId = store.activeSubjects.first?.id ?? ""
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

// MARK: - Quick Calendar Sheet (DayToneCalculator)

struct QuickCalendarSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore

    @State private var displayedYear: Int
    @State private var displayedMonth: Int
    @State private var selectedEpochDay: Int64
    @State private var holidayLabel: String = "Holiday"
    @State private var showHolidayPrompt = false

    init() {
        let today = BunkMathDate.todayEpochDay()
        let civil = EpochDayCalendar.shared.fromEpochDay(epochDay: today)
        _displayedYear = State(initialValue: Int(civil.year))
        _displayedMonth = State(initialValue: Int(civil.month))
        _selectedEpochDay = State(initialValue: today)
    }

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let firstOfMonth = EpochDayCalendar.shared.toEpochDay(year: Int32(displayedYear), month: Int32(displayedMonth), day: 1)
        let leadingBlanks = BunkMathDate.dayOfWeek(firstOfMonth) - 1
        let daysInMonth = Int(EpochDayCalendar.shared.daysInMonth(year: Int32(displayedYear), month: Int32(displayedMonth)))
        let selectedHoliday = store.holiday(for: selectedEpochDay)
        let dayOccurrences = store.scheduledOccurrences(for: selectedEpochDay)
        let dayExtras = store.extraClassRecords(for: selectedEpochDay)
        let today = BunkMathDate.todayEpochDay()

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        BunkMathCard(padding: 14) {
                            VStack(spacing: 12) {
                                HStack {
                                    Button {
                                        shiftMonth(by: -1)
                                    } label: {
                                        Image(systemName: "chevron.left")
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(palette.textPrimary)
                                            .frame(width: 32, height: 32)
                                    }
                                    Spacer()
                                    Text(BunkMathDate.formatMonthTitle(year: displayedYear, month: displayedMonth))
                                        .font(.headline.weight(.semibold))
                                        .foregroundStyle(palette.textPrimary)
                                    Spacer()
                                    Button {
                                        shiftMonth(by: 1)
                                    } label: {
                                        Image(systemName: "chevron.right")
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(palette.textPrimary)
                                            .frame(width: 32, height: 32)
                                    }
                                }

                                let columns = Array(repeating: GridItem(.flexible(), spacing: 4), count: 7)
                                LazyVGrid(columns: columns, spacing: 6) {
                                    ForEach(1...7, id: \.self) { isoDay in
                                        Text(String(BunkMathDate.shortWeekdayName(isoDay).prefix(2)))
                                            .font(.caption2.weight(.semibold))
                                            .foregroundStyle(palette.textMuted)
                                            .frame(maxWidth: .infinity)
                                    }

                                    ForEach(0..<leadingBlanks, id: \.self) { _ in
                                        Color.clear.frame(height: 36)
                                    }

                                    ForEach(1...daysInMonth, id: \.self) { day in
                                        let epochDay = firstOfMonth + Int64(day - 1)
                                        let tone = store.dayTone(for: epochDay)
                                        let isSelected = epochDay == selectedEpochDay
                                        let isToday = epochDay == today

                                        Button {
                                            selectedEpochDay = epochDay
                                        } label: {
                                            VStack(spacing: 2) {
                                                Text("\(day)")
                                                    .font(.subheadline.weight(isSelected || isToday ? .semibold : .regular).monospacedDigit())
                                                    .foregroundStyle(isSelected ? (palette.isDark ? Color.black : Color.white) : palette.textPrimary)
                                                Circle()
                                                    .fill(toneColor(tone, palette: palette, inverted: isSelected))
                                                    .frame(width: 5, height: 5)
                                                    .opacity(tone == .none ? 0 : 1)
                                            }
                                            .frame(maxWidth: .infinity)
                                            .frame(height: 38)
                                            .background(
                                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                                    .fill(isSelected ? palette.textPrimary : (isToday ? palette.subtleSurface : Color.clear))
                                            )
                                            .overlay(
                                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                                    .strokeBorder(isToday && !isSelected ? palette.borderHighlight : Color.clear, lineWidth: 1)
                                            )
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }

                                Divider().overlay(palette.border)

                                HStack(spacing: 12) {
                                    legendDot("Present", palette.status.presentAccent, palette: palette)
                                    legendDot("Absent", palette.status.absentAccent, palette: palette)
                                    legendDot("Cancel", palette.status.cancelledDot, palette: palette)
                                    legendDot("Holiday", palette.textMuted, palette: palette)
                                }
                                .frame(maxWidth: .infinity)
                            }
                        }

                        // Selected Day Header + Holiday Toggle
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(BunkMathDate.formatWeekdayDayMonth(selectedEpochDay))
                                    .font(.headline.weight(.semibold))
                                    .foregroundStyle(palette.textPrimary)
                                if let selectedHoliday {
                                    Text("Holiday · \(selectedHoliday.label)")
                                        .font(.caption)
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                            Spacer()

                            Button {
                                if selectedHoliday != nil {
                                    store.toggleHoliday(for: selectedEpochDay)
                                } else {
                                    holidayLabel = "Holiday"
                                    showHolidayPrompt = true
                                }
                            } label: {
                                Label(
                                    selectedHoliday != nil ? "Remove Holiday" : "Mark Holiday",
                                    systemImage: selectedHoliday != nil ? "sun.max.fill" : "sun.horizon"
                                )
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 11)
                                .padding(.vertical, 7)
                                .background(Capsule().fill(selectedHoliday != nil ? palette.textPrimary : palette.subtleSurface))
                                .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                                .foregroundStyle(selectedHoliday != nil ? (palette.isDark ? Color.black : Color.white) : palette.textPrimary)
                            }
                        }

                        if dayOccurrences.isEmpty && dayExtras.isEmpty {
                            BunkMathCard(padding: 16) {
                                Text(selectedHoliday != nil ? "This day is marked as a holiday." : "No classes scheduled on this day.")
                                    .font(.subheadline)
                                    .foregroundStyle(palette.textMuted)
                            }
                        } else {
                            ForEach(dayOccurrences, id: \.slot.id) { occurrence in
                                if let subject = store.subject(byId: occurrence.slot.subjectId) {
                                    ScheduledClassRow(
                                        occurrence: occurrence,
                                        subject: subject,
                                        record: store.record(forSlotId: occurrence.slot.id, dateEpochDay: selectedEpochDay),
                                        onMark: { status in
                                            store.markSlot(occurrence.slot, dateEpochDay: selectedEpochDay, status: status)
                                        }
                                    )
                                }
                            }

                            ForEach(dayExtras) { record in
                                if let subject = store.subject(byId: record.subjectId) {
                                    ExtraClassRow(
                                        record: record,
                                        subject: subject,
                                        onMark: { status in store.updateRecordStatus(record, status: status) },
                                        onDelete: { store.deleteRecord(record.id) }
                                    )
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                }
            }
            .navigationTitle("Calendar")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Today") {
                        let civil = EpochDayCalendar.shared.fromEpochDay(epochDay: today)
                        displayedYear = Int(civil.year)
                        displayedMonth = Int(civil.month)
                        selectedEpochDay = today
                    }
                    .fontWeight(.medium)
                    .foregroundStyle(palette.textPrimary)
                    .disabled(selectedEpochDay == today && displayedYear == Int(EpochDayCalendar.shared.fromEpochDay(epochDay: today).year) && displayedMonth == Int(EpochDayCalendar.shared.fromEpochDay(epochDay: today).month))
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                        .fontWeight(.medium)
                        .foregroundStyle(palette.textPrimary)
                }
            }
            .alert("Mark Holiday", isPresented: $showHolidayPrompt) {
                TextField("Holiday label", text: $holidayLabel)
                Button("Cancel", role: .cancel) {}
                Button("Save") {
                    store.toggleHoliday(for: selectedEpochDay, label: holidayLabel)
                }
            } message: {
                Text("Classes scheduled on \(BunkMathDate.formatDayMonthYear(selectedEpochDay)) will be excluded from attendance and Leave Planner.")
            }
        }
    }

    private func shiftMonth(by delta: Int) {
        var newMonth = displayedMonth + delta
        var newYear = displayedYear
        if newMonth < 1 {
            newMonth = 12
            newYear -= 1
        } else if newMonth > 12 {
            newMonth = 1
            newYear += 1
        }
        displayedMonth = newMonth
        displayedYear = newYear
    }

    private func toneColor(_ tone: CalendarDayTone, palette: BunkMathPalette, inverted: Bool) -> Color {
        switch tone {
        case .allAttended: palette.status.presentAccent
        case .hasAbsent: palette.status.absentAccent
        case .cancelled: palette.status.cancelledDot
        case .holiday: inverted ? (palette.isDark ? Color.black.opacity(0.6) : Color.white.opacity(0.75)) : palette.textMuted
        case .unmarked: inverted ? (palette.isDark ? Color.black.opacity(0.35) : Color.white.opacity(0.55)) : (palette.isDark ? palette.borderHighlight : palette.textMuted.opacity(0.45))
        case .none: .clear
        default: .clear
        }
    }

    private func legendDot(_ title: String, _ color: Color, palette: BunkMathPalette) -> some View {
        HStack(spacing: 4) {
            Circle().fill(color).frame(width: 6, height: 6)
            Text(title).font(.caption2).foregroundStyle(palette.textMuted)
        }
    }
}
