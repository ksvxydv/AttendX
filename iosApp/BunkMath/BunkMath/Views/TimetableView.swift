import SwiftUI

struct TimetableView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @EnvironmentObject private var store: BunkMathStore
    let onOpenSettings: () -> Void

    @State private var selectedDayOfWeek: Int = BunkMathDate.dayOfWeek(BunkMathDate.todayEpochDay())
    @State private var editorContext: SlotEditorContext?
    @State private var pendingRemoveSlot: IOSTimetableSlot?
    @State private var showTimetableScanner = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let slots = store.visibleSlots(forDayOfWeek: selectedDayOfWeek)

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        // Day-of-Week Selector (Mon–Sun) with gliding pill
                        GlidingSegmentedControl(
                            options: Array(1...7),
                            selection: $selectedDayOfWeek,
                            cornerRadius: 11,
                            minItemHeight: 36,
                            horizontalPadding: 2,
                            label: { String(BunkMathDate.shortWeekdayName($0).prefix(3)) }
                        )

                        // 2-Tier Timetable Scanner Banner
                        Button {
                            showTimetableScanner = true
                        } label: {
                            BunkMathCard(padding: 12) {
                                HStack(spacing: 10) {
                                    Image(systemName: "doc.viewfinder")
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(palette.textPrimary)
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text("Scan Timetable")
                                            .font(.subheadline.weight(.medium))
                                            .foregroundStyle(palette.textPrimary)
                                        Text("On-device PDF & Vision OCR · Opt-in AI Vision")
                                            .font(.caption2)
                                            .foregroundStyle(palette.textMuted)
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                        }
                        .buttonStyle(.plain)

                        SectionHeaderLabel(
                            title: "\(fullWeekdayName(selectedDayOfWeek)) Schedule",
                            trailing: slots.isEmpty ? nil : "\(slots.count) \(slots.count == 1 ? "slot" : "slots")"
                        )

                        if slots.isEmpty {
                            BunkMathCard(padding: 18) {
                                VStack(alignment: .leading, spacing: 8) {
                                    Text("No classes on \(fullWeekdayName(selectedDayOfWeek))")
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(palette.textPrimary)
                                    Text(store.activeSubjects.isEmpty
                                         ? "Add a subject first, then schedule its weekly classes here."
                                         : "Tap + to add a recurring lecture, tutorial, or lab slot.")
                                        .font(.caption)
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                        } else {
                            ForEach(slots) { slot in
                                if let subject = store.subject(byId: slot.subjectId) {
                                    TimetableSlotRow(
                                        slot: slot,
                                        subject: subject,
                                        onEdit: { editorContext = .edit(slot) },
                                        onRemove: { pendingRemoveSlot = slot }
                                    )
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                }
            }
            .navigationTitle("Timetable")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        showTimetableScanner = true
                    } label: {
                        Image(systemName: "doc.viewfinder")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Scan Timetable")

                    Button {
                        editorContext = .create(dayOfWeek: selectedDayOfWeek)
                    } label: {
                        Image(systemName: "plus")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .disabled(store.activeSubjects.isEmpty)
                    .accessibilityLabel("Add Slot")

                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Settings")
                }
            }
            .sheet(item: $editorContext) { context in
                SlotEditorSheet(context: context)
                    .environmentObject(store)
            }
            .sheet(isPresented: $showTimetableScanner) {
                TimetableImportView()
                    .environmentObject(store)
            }
            .sheet(item: $pendingRemoveSlot) { slot in
                let subjectName = store.subject(byId: slot.subjectId)?.name ?? "Slot"
                SlotRemoveConfirmSheet(
                    title: "Remove \(subjectName)?",
                    message: "If this slot has past records, it will close before today while keeping your attendance history intact."
                ) {
                    store.deleteOrCloseSlot(slot)
                    pendingRemoveSlot = nil
                }
            }
        }
    }

    private func fullWeekdayName(_ isoDay: Int) -> String {
        switch isoDay {
        case 1: "Monday"
        case 2: "Tuesday"
        case 3: "Wednesday"
        case 4: "Thursday"
        case 5: "Friday"
        case 6: "Saturday"
        case 7: "Sunday"
        default: "Day"
        }
    }
}

private enum SlotEditorContext: Identifiable {
    case create(dayOfWeek: Int)
    case edit(IOSTimetableSlot)

    var id: String {
        switch self {
        case .create(let day): "create-\(day)"
        case .edit(let slot): slot.id
        }
    }
}

// MARK: - Slot Card

private struct TimetableSlotRow: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let slot: IOSTimetableSlot
    let subject: IOSSubject
    let onEdit: () -> Void
    let onRemove: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let cleanRoom = BunkMathDate.cleanRoomLabel(slot.roomNumber)
        let meetingURL = BunkMathDate.parseMeetingURL(subject.meetingUrl)

        BunkMathCard(padding: 13) {
            HStack(spacing: 12) {
                Button(action: onEdit) {
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(BunkMathDate.formatTime(minutes: slot.startTimeMinutes))
                                .font(.subheadline.weight(.semibold).monospacedDigit())
                                .foregroundStyle(palette.textPrimary)
                            Text(BunkMathDate.formatTime(minutes: slot.endTimeMinutes))
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(palette.textMuted)
                        }
                        .frame(width: 52, alignment: .leading)

                        RoundedRectangle(cornerRadius: 2, style: .continuous)
                            .fill(subject.swiftUIColor)
                            .frame(width: 3.5, height: 34)

                        VStack(alignment: .leading, spacing: 3) {
                            HStack(spacing: 6) {
                                Text(subject.name)
                                    .bunkMathTextStyle(BunkMathTypography.titleSmall)
                                    .foregroundStyle(palette.textPrimary)
                                    .lineLimit(1)
                                ComponentBadge(type: slot.componentType)
                                UnitsBadge(units: slot.units)
                            }

                            HStack(spacing: 8) {
                                if let code = subject.code, !code.isEmpty {
                                    Text(code)
                                        .bunkMathTextStyle(BunkMathMetricText.code)
                                        .foregroundStyle(palette.textMuted)
                                }
                                if let cleanRoom {
                                    Text(cleanRoom)
                                        .font(.caption)
                                        .foregroundStyle(palette.textMuted)
                                        .lineLimit(1)
                                }
                                if meetingURL != nil {
                                    Image(systemName: "video.fill")
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                        }

                        Spacer(minLength: 4)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                OriginAwareMenuAnchor(actions: [
                    OriginMenuAction(title: "Edit Slot", systemImage: "pencil", action: onEdit),
                    OriginMenuAction(title: "Remove Slot", systemImage: "trash", isDestructive: true, action: onRemove)
                ]) {
                    Image(systemName: "ellipsis")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.textMuted)
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(palette.subtleSurface))
                        .overlay(Circle().strokeBorder(palette.border, lineWidth: 1))
                }
                .accessibilityLabel("Slot options")
            }
        }
    }
}

private struct SlotRemoveConfirmSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    let title: String
    let message: String
    let onConfirm: () -> Void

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
                HoldToConfirmButton(title: "Hold to Remove Slot", systemImage: "trash") {
                    onConfirm()
                    dismiss()
                }
                Button("Cancel") { dismiss() }
                    .bunkMathTextStyle(BunkMathTypography.labelLarge)
                    .foregroundStyle(palette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            .padding(20)
            .obsidianSheetBacking()
            .presentationDragIndicator(.visible)
            .presentationDetents([.height(280), .medium])
        }
    }
}

// MARK: - Add / Edit / Delete Slot Sheet

private struct SlotEditorSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore

    let context: SlotEditorContext

    @State private var selectedSubjectId = ""
    @State private var dayOfWeek = 1
    @State private var startTime = BunkMathDate.timeDate(minutesFromMidnight: 540)
    @State private var endTime = BunkMathDate.timeDate(minutesFromMidnight: 600)
    @State private var componentType: IOSComponentType = .lecture
    @State private var units = 1
    @State private var roomNumber = ""
    @State private var meetingUrl = ""
    @State private var saveState: PulseConfirmState = .idle
    @State private var isInitialized = false

    private var editingSlot: IOSTimetableSlot? {
        if case .edit(let slot) = context { return slot }
        return nil
    }

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let startMins = BunkMathDate.minutesFromMidnight(from: startTime)
        let endMins = BunkMathDate.minutesFromMidnight(from: endTime)
        let isValidTime = endMins > startMins
        let canSave = store.subject(byId: selectedSubjectId) != nil && isValidTime

        NavigationStack {
            Form {
                Section("Slot Details") {
                    Picker("Subject", selection: $selectedSubjectId) {
                        ForEach(store.activeSubjects) { subject in
                            Text(subject.code.map { "\($0) · \(subject.name)" } ?? subject.name)
                                .tag(subject.id)
                        }
                    }
                    .onChange(of: selectedSubjectId) { _, newId in
                        if editingSlot == nil, let subject = store.subject(byId: newId) {
                            meetingUrl = subject.meetingUrl ?? ""
                        }
                    }

                    Picker("Day", selection: $dayOfWeek) {
                        ForEach(1...7, id: \.self) { isoDay in
                            Text(BunkMathDate.shortWeekdayName(isoDay)).tag(isoDay)
                        }
                    }

                    DatePicker("Start Time", selection: $startTime, displayedComponents: .hourAndMinute)
                    DatePicker("End Time", selection: $endTime, displayedComponents: .hourAndMinute)

                    if !isValidTime {
                        Text("End time must be after start time.")
                            .font(.caption)
                            .foregroundStyle(palette.status.absentAccent)
                    }
                }

                Section("Type & Weight") {
                    GlidingSegmentedControl(
                        options: IOSComponentType.allCases,
                        selection: $componentType,
                        label: { "\($0.displayName) (\($0.shortBadge))" }
                    )
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .onChange(of: componentType) { _, newValue in
                        if newValue == .lab && editingSlot == nil {
                            units = store.preferences.defaultLabUnits
                        }
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Text("Units")
                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                        GlidingSegmentedControl(
                            options: [1, 2, 3],
                            selection: $units,
                            label: { "\($0)x" }
                        )
                    }
                }

                Section("Location & Link") {
                    TextField("Room (e.g. LH-101, B-204)", text: $roomNumber)
                    TextField("Subject meeting URL (optional)", text: $meetingUrl)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }

                Section {
                    PulseConfirmButton(
                        title: editingSlot == nil ? "Add Slot" : "Save Slot",
                        state: saveState,
                        confirmedTitle: "Saved",
                        isEnabled: canSave
                    ) {
                        save()
                    }
                    .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                    .listRowBackground(Color.clear)
                }

                if let editingSlot {
                    Section {
                        HoldToConfirmButton(
                            title: "Hold to Remove Slot",
                            systemImage: "trash",
                            isCapsule: false
                        ) {
                            store.deleteOrCloseSlot(editingSlot)
                            dismiss()
                        }
                        .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
                    } footer: {
                        Text("If this slot has past records, it will close before today while keeping your history intact.")
                    }
                }
            }
            .navigationTitle(editingSlot == nil ? "Add Slot" : "Edit Slot")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .onAppear(perform: populateIfNeeded)
        }
    }

    private func populateIfNeeded() {
        guard !isInitialized else { return }
        isInitialized = true
        switch context {
        case .create(let day):
            selectedSubjectId = store.activeSubjects.first?.id ?? ""
            dayOfWeek = day
            startTime = BunkMathDate.timeDate(minutesFromMidnight: 540)
            endTime = BunkMathDate.timeDate(minutesFromMidnight: 600)
            componentType = .lecture
            units = 1
            if let subject = store.subject(byId: selectedSubjectId) {
                meetingUrl = subject.meetingUrl ?? ""
            }
        case .edit(let slot):
            selectedSubjectId = slot.subjectId
            dayOfWeek = slot.dayOfWeek
            startTime = BunkMathDate.timeDate(minutesFromMidnight: slot.startTimeMinutes)
            endTime = BunkMathDate.timeDate(minutesFromMidnight: slot.endTimeMinutes)
            componentType = slot.componentType
            units = slot.units
            roomNumber = BunkMathDate.cleanRoomLabel(slot.roomNumber) ?? ""
            meetingUrl = store.subject(byId: slot.subjectId)?.meetingUrl ?? ""
        }
    }

    private func save() {
        guard let subject = store.subject(byId: selectedSubjectId),
              let semester = store.activeSemester else { return }

        let startMins = BunkMathDate.minutesFromMidnight(from: startTime)
        let endMins = BunkMathDate.minutesFromMidnight(from: endTime)
        let today = BunkMathDate.todayEpochDay()
        let cleanedRoom = BunkMathDate.cleanRoomLabel(roomNumber)

        // Persist updated meeting URL on the owning subject if changed.
        let trimmedUrl = meetingUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalizedUrl = trimmedUrl.isEmpty ? nil : trimmedUrl
        if subject.meetingUrl != normalizedUrl {
            var updatedSubject = subject
            updatedSubject.meetingUrl = normalizedUrl
            _ = store.saveSubject(updatedSubject)
        }

        if let existing = editingSlot {
            saveState = .saving
            let replacement = IOSTimetableSlot(
                id: UUID().uuidString,
                subjectId: selectedSubjectId,
                componentType: componentType,
                units: units,
                dayOfWeek: dayOfWeek,
                startTimeMinutes: startMins,
                endTimeMinutes: endMins,
                roomNumber: cleanedRoom,
                effectiveFromEpochDay: max(existing.effectiveFromEpochDay, today),
                effectiveToEpochDay: existing.effectiveToEpochDay
            )
            if store.saveSlot(replacement, replacingOldSlotId: existing.id) {
                saveState = .confirmed
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                    dismiss()
                }
            } else {
                saveState = .idle
            }
        } else {
            saveState = .saving
            let newSlot = IOSTimetableSlot(
                subjectId: selectedSubjectId,
                componentType: componentType,
                units: units,
                dayOfWeek: dayOfWeek,
                startTimeMinutes: startMins,
                endTimeMinutes: endMins,
                roomNumber: cleanedRoom,
                effectiveFromEpochDay: semester.startDateEpochDay
            )
            if store.saveSlot(newSlot) {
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
