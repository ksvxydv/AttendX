import SwiftUI

struct SubjectsView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @EnvironmentObject private var store: BunkMathStore
    let onOpenSettings: () -> Void
    let onOpenWhatIf: (String) -> Void

    @State private var expandedSubjectId: String?
    @State private var showArchived = false
    @State private var searchQuery = ""
    @State private var searchExpanded = false
    @State private var editorContext: SubjectEditorContext?
    @State private var pendingDeleteSubject: IOSSubject?

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let favorites = store.preferences.favoriteSubjectIds
        let normalizedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let active = store.activeSubjects
            .filter { subject in
                guard !normalizedQuery.isEmpty else { return true }
                return subject.name.lowercased().contains(normalizedQuery)
                    || (subject.code?.lowercased().contains(normalizedQuery) ?? false)
                    || (subject.instructorName?.lowercased().contains(normalizedQuery) ?? false)
            }
            .sorted { lhs, rhs in
                let lf = favorites.contains(lhs.id)
                let rf = favorites.contains(rhs.id)
                if lf != rf { return lf }
                return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
            }
        let archived = store.archivedSubjects
            .filter { subject in
                guard !normalizedQuery.isEmpty else { return true }
                return subject.name.lowercased().contains(normalizedQuery)
                    || (subject.code?.lowercased().contains(normalizedQuery) ?? false)
            }

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                ScrollView {
                    VStack(alignment: .leading, spacing: 10) {
                        // Controls row: active count + ExpandableSearchPill + Archived filter chip
                        if !store.activeSubjects.isEmpty || !store.archivedSubjects.isEmpty {
                            HStack(spacing: 8) {
                                if !searchExpanded {
                                    Text("\(store.activeSubjects.count) active \(store.activeSubjects.count == 1 ? "subject" : "subjects")")
                                        .bunkMathTextStyle(BunkMathTypography.labelMedium)
                                        .foregroundStyle(palette.textMuted)
                                        .lineLimit(1)
                                        .transition(.opacity)
                                    Spacer(minLength: 4)
                                }

                                ExpandableSearchPill(
                                    query: $searchQuery,
                                    isExpanded: $searchExpanded,
                                    placeholder: "Search subjects..."
                                )

                                if !store.archivedSubjects.isEmpty && !searchExpanded {
                                    Button {
                                        BunkMathHaptics.selection()
                                        withAnimation(.easeInOut(duration: 0.2)) {
                                            showArchived.toggle()
                                        }
                                    } label: {
                                        Text("Archived (\(store.archivedSubjects.count))")
                                            .bunkMathTextStyle(BunkMathTypography.labelSmall)
                                            .foregroundStyle(showArchived ? palette.textPrimary : palette.textMuted)
                                            .padding(.horizontal, 11)
                                            .padding(.vertical, 8)
                                            .background(Capsule().fill(showArchived ? palette.navPill : palette.cardBackground))
                                            .overlay(
                                                Capsule().strokeBorder(
                                                    showArchived ? palette.borderHighlight : palette.border,
                                                    lineWidth: 1
                                                )
                                            )
                                    }
                                    .buttonStyle(.plain)
                                    .transition(.opacity)
                                }
                            }
                            .animation(.easeInOut(duration: 0.18), value: searchExpanded)
                        }

                        if active.isEmpty {
                            BunkMathCard(padding: 20) {
                                VStack(alignment: .leading, spacing: 10) {
                                    Image(systemName: normalizedQuery.isEmpty ? "books.vertical" : "magnifyingglass")
                                        .font(.title3)
                                        .foregroundStyle(palette.textPrimary)
                                    Text(normalizedQuery.isEmpty ? "No subjects yet" : "No matching subjects")
                                        .bunkMathTextStyle(BunkMathTypography.headlineMedium)
                                        .foregroundStyle(palette.textPrimary)
                                    Text(normalizedQuery.isEmpty
                                         ? "Add your courses to track per-subject attendance, baselines, and recovery targets."
                                         : "No active subjects match \"\(searchQuery)\".")
                                        .bunkMathTextStyle(BunkMathTypography.bodySmall)
                                        .foregroundStyle(palette.textMuted)
                                    if normalizedQuery.isEmpty {
                                        Button {
                                            BunkMathHaptics.impact(.light)
                                            editorContext = .create
                                        } label: {
                                            Label("Add Subject", systemImage: "plus")
                                                .bunkMathTextStyle(BunkMathTypography.labelMedium)
                                                .padding(.horizontal, 14)
                                                .padding(.vertical, 9)
                                                .background(Capsule().fill(palette.textPrimary))
                                                .foregroundStyle(palette.isDark ? Color.black : Color.white)
                                        }
                                        .magneticPressFeedback()
                                        .padding(.top, 2)
                                    }
                                }
                            }
                        } else {
                            ForEach(active) { subject in
                                let snapshot = store.subjectSummary(for: subject)
                                CompactSubjectCard(
                                    subject: subject,
                                    snapshot: snapshot,
                                    baselines: store.baselines(forSubjectId: subject.id),
                                    isFavorite: favorites.contains(subject.id),
                                    isExpanded: expandedSubjectId == subject.id,
                                    onToggleExpand: {
                                        withAnimation(.spring(response: 0.30, dampingFraction: 0.85)) {
                                            expandedSubjectId = expandedSubjectId == subject.id ? nil : subject.id
                                        }
                                    },
                                    onToggleFavorite: {
                                        withAnimation(.spring(response: 0.32, dampingFraction: 0.8)) {
                                            store.toggleFavoriteSubject(subject.id)
                                        }
                                    },
                                    onEdit: { editorContext = .edit(subject) },
                                    onToggleArchive: {
                                        withAnimation(.easeInOut(duration: 0.2)) {
                                            store.setSubjectArchived(subject.id, isArchived: true)
                                            if expandedSubjectId == subject.id {
                                                expandedSubjectId = nil
                                            }
                                        }
                                    },
                                    onDelete: { pendingDeleteSubject = subject },
                                    onOpenWhatIf: { onOpenWhatIf(subject.id) },
                                    onSaveBaseline: { component, attended, total in
                                        store.saveBaseline(
                                            IOSSubjectBaseline(
                                                subjectId: subject.id,
                                                componentType: component,
                                                attendedUnits: attended,
                                                totalUnits: total
                                            )
                                        )
                                    }
                                )
                            }
                        }

                        if !archived.isEmpty {
                            BunkMathCard(padding: 14) {
                                DisclosureGroup(isExpanded: $showArchived) {
                                    VStack(spacing: 10) {
                                        ForEach(archived) { subject in
                                            HStack(spacing: 10) {
                                                Circle()
                                                    .fill(subject.swiftUIColor.opacity(0.6))
                                                    .frame(width: 8, height: 8)
                                                VStack(alignment: .leading, spacing: 1) {
                                                    Text(subject.name)
                                                        .font(.subheadline.weight(.medium))
                                                        .foregroundStyle(palette.textMuted)
                                                        .lineLimit(1)
                                                    if let code = subject.code, !code.isEmpty {
                                                        Text(code)
                                                            .font(.caption2)
                                                            .foregroundStyle(palette.textMuted)
                                                    }
                                                }
                                                Spacer()
                                                Button("Restore") {
                                                    withAnimation(.easeInOut(duration: 0.2)) {
                                                        store.setSubjectArchived(subject.id, isArchived: false)
                                                    }
                                                }
                                                .font(.caption.weight(.semibold))
                                                .foregroundStyle(palette.textPrimary)
                                                .padding(.horizontal, 10)
                                                .padding(.vertical, 5)
                                                .background(Capsule().fill(palette.subtleSurface))
                                                .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                                            }
                                            .padding(.top, 4)
                                        }
                                    }
                                    .padding(.top, 8)
                                } label: {
                                    HStack {
                                        Text("Archived Subjects")
                                            .font(.subheadline.weight(.medium))
                                            .foregroundStyle(palette.textMuted)
                                        Spacer()
                                        Text("\(archived.count)")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(palette.textMuted)
                                    }
                                }
                                .tint(palette.textMuted)
                            }
                            .padding(.top, 6)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                }
            }
            .navigationTitle("Subjects")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        editorContext = .create
                    } label: {
                        Image(systemName: "plus")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Add Subject")

                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape")
                            .foregroundStyle(palette.textPrimary)
                    }
                    .accessibilityLabel("Settings")
                }
            }
            .sheet(item: $editorContext) { context in
                SubjectEditorSheet(context: context)
                    .environmentObject(store)
            }
            .sheet(item: $pendingDeleteSubject) { subject in
                DeleteConfirmSheet(
                    title: "Delete \(subject.name)?",
                    message: "This removes the subject along with its timetable slots, baselines, and attendance history.",
                    confirmTitle: "Hold to Delete Subject"
                ) {
                    store.deleteSubject(subject.id)
                    if expandedSubjectId == subject.id {
                        expandedSubjectId = nil
                    }
                    pendingDeleteSubject = nil
                }
            }
        }
    }
}

private enum SubjectEditorContext: Identifiable {
    case create
    case edit(IOSSubject)

    var id: String {
        switch self {
        case .create: "create"
        case .edit(let subject): subject.id
        }
    }
}

// MARK: - Compact Expandable Subject Card (4–5 Visible Without Scrolling)

private struct CompactSubjectCard: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let subject: IOSSubject
    let snapshot: AttendanceSnapshot?
    let baselines: [IOSSubjectBaseline]
    let isFavorite: Bool
    let isExpanded: Bool
    let onToggleExpand: () -> Void
    let onToggleFavorite: () -> Void
    let onEdit: () -> Void
    let onToggleArchive: () -> Void
    let onDelete: () -> Void
    let onOpenWhatIf: () -> Void
    let onSaveBaseline: (IOSComponentType, Int, Int) -> Void

    @State private var showBaselineEditor = false
    @State private var baselineAttended = 0
    @State private var baselineTotal = 0

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let isOnTrack = snapshot?.isOnTrack ?? true
        let percentText = snapshot?.formattedPercentage ?? "—"
        let ratioText = snapshot.map { "\($0.presentUnits)/\($0.totalCountedUnits)" } ?? "0/0"
        let badgeText = isOnTrack ? "Safe" : "Low"
        let lectureBaseline = baselines.first { $0.componentType == .lecture }
        let meetingURL = BunkMathDate.parseMeetingURL(subject.meetingUrl)

        BunkMathCard(padding: 12) {
            VStack(alignment: .leading, spacing: isExpanded ? 12 : 0) {
                // Collapsed compact row (~40pt inner height + 24pt padding = ~64pt total)
                Button(action: onToggleExpand) {
                    HStack(spacing: 10) {
                        RoundedRectangle(cornerRadius: 2, style: .continuous)
                            .fill(subject.swiftUIColor)
                            .frame(width: 4, height: 34)

                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 5) {
                                Text(subject.name)
                                    .bunkMathTextStyle(BunkMathTypography.titleSmall)
                                    .foregroundStyle(palette.textPrimary)
                                    .lineLimit(1)
                                if isFavorite {
                                    Image(systemName: "heart.fill")
                                        .font(.system(size: 10))
                                        .foregroundStyle(Color(hex: 0xFF3B5C))
                                }
                            }

                            HStack(spacing: 6) {
                                if let code = subject.code, !code.isEmpty {
                                    Text(code)
                                        .bunkMathTextStyle(BunkMathMetricText.code)
                                        .foregroundStyle(palette.textMuted)
                                    Text("·")
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)
                                }
                                Text("\(ratioText) classes")
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(palette.textMuted)
                            }
                        }

                        Spacer(minLength: 6)

                        VStack(alignment: .trailing, spacing: 3) {
                            Text(percentText)
                                .font(.subheadline.weight(.semibold).monospacedDigit())
                                .foregroundStyle(palette.textPrimary)
                            SharedStatusPill(title: badgeText, isOnTrack: isOnTrack, compact: true)
                        }

                        Image(systemName: "chevron.down")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(palette.textMuted)
                            .rotationEffect(.degrees(isExpanded ? 180 : 0))
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isExpanded, let snapshot {
                    VStack(alignment: .leading, spacing: 10) {
                        BunkMathEligibilityBar(
                            progressFraction: snapshot.progressFraction,
                            targetPercent: snapshot.targetPercent,
                            isOnTrack: snapshot.isOnTrack
                        )

                        HStack {
                            Text(snapshot.standing.title)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(palette.textPrimary)
                            Spacer()
                            Text("Target \(snapshot.targetPercent)%")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(palette.textMuted)
                        }

                        if let baseline = lectureBaseline, baseline.totalUnits > 0 {
                            Text("Baseline: \(baseline.attendedUnits)/\(baseline.totalUnits) prior classes")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(palette.textMuted)
                        }

                        if showBaselineEditor {
                            VStack(alignment: .leading, spacing: 8) {
                                HStack(spacing: 12) {
                                    Stepper("Att: \(baselineAttended)", value: $baselineAttended, in: 0...max(baselineTotal, 500))
                                        .font(.caption.monospacedDigit())
                                        .onChange(of: baselineAttended) { _, newValue in
                                            if newValue > baselineTotal { baselineTotal = newValue }
                                        }
                                    Stepper("Tot: \(baselineTotal)", value: $baselineTotal, in: baselineAttended...max(baselineTotal, baselineAttended, 500))
                                        .font(.caption.monospacedDigit())
                                }
                                HStack {
                                    Button("Cancel") {
                                        showBaselineEditor = false
                                    }
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted)
                                    Spacer()
                                    Button("Save Baseline") {
                                        onSaveBaseline(.lecture, baselineAttended, baselineTotal)
                                        showBaselineEditor = false
                                    }
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(palette.textPrimary)
                                }
                            }
                            .padding(10)
                            .background(
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .fill(palette.subtleSurface)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .strokeBorder(palette.border, lineWidth: 1)
                            )
                        }

                        Divider().overlay(palette.border)

                        HStack(spacing: 8) {
                            compactActionButton("Edit", icon: "pencil", palette: palette, action: onEdit)

                            if let meetingURL {
                                Link(destination: meetingURL) {
                                    HStack(spacing: 4) {
                                        Image(systemName: "video")
                                            .font(.caption2)
                                        Text("Join")
                                            .font(.caption.weight(.medium))
                                    }
                                    .foregroundStyle(palette.textPrimary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(Capsule().fill(palette.subtleSurface))
                                    .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                                }
                            } else {
                                compactActionButton("What-If", icon: "slider.horizontal.3", palette: palette, action: onOpenWhatIf)
                            }

                            Spacer()

                            LiquidHeartButton(
                                isLiked: isFavorite,
                                iconSize: 18,
                                onToggle: onToggleFavorite
                            )

                            OriginAwareMenuAnchor(actions: [
                                OriginMenuAction(title: "What-If Simulator", systemImage: "slider.horizontal.3", action: onOpenWhatIf),
                                OriginMenuAction(title: "Edit Baseline", systemImage: "plusminus") {
                                    baselineAttended = lectureBaseline?.attendedUnits ?? 0
                                    baselineTotal = lectureBaseline?.totalUnits ?? 0
                                    withAnimation(.easeInOut(duration: 0.2)) {
                                        showBaselineEditor.toggle()
                                    }
                                },
                                OriginMenuAction(title: "Archive Subject", systemImage: "archivebox", action: onToggleArchive),
                                OriginMenuAction(title: "Delete Subject", systemImage: "trash", isDestructive: true, action: onDelete)
                            ]) {
                                Image(systemName: "ellipsis")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(palette.textMuted)
                                    .frame(width: 32, height: 32)
                                    .background(Circle().fill(palette.subtleSurface))
                                    .overlay(Circle().strokeBorder(palette.border, lineWidth: 1))
                            }
                            .accessibilityLabel("Subject options")
                        }
                    }
                    .transition(.opacity.combined(with: .move(edge: .top)))
                }
            }
        }
    }

    private func compactActionButton(
        _ title: String,
        icon: String,
        palette: BunkMathPalette,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption2)
                Text(title)
                    .font(.caption.weight(.medium))
            }
            .foregroundStyle(palette.textPrimary)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(Capsule().fill(palette.subtleSurface))
            .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Add / Edit Subject Sheet

private struct SubjectEditorSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore

    let context: SubjectEditorContext

    @State private var name = ""
    @State private var code = ""
    @State private var instructor = ""
    @State private var meetingUrl = ""
    @State private var colorArgb: Int64 = BunkMathSubjectColors.defaultColor(forIndex: 0)
    @State private var hasCustomTarget = false
    @State private var customTarget: Int = 75
    @State private var baselineAttended = 0
    @State private var baselineTotal = 0
    @State private var isArchived = false
    @State private var saveState: PulseConfirmState = .idle

    private var editingSubject: IOSSubject? {
        if case .edit(let subject) = context { return subject }
        return nil
    }

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let canSave = !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty

        NavigationStack {
            Form {
                Section("Course Info") {
                    TextField("Subject name", text: $name)
                        .textInputAutocapitalization(.words)
                    TextField("Code (optional, e.g. CS301)", text: $code)
                        .textInputAutocapitalization(.characters)
                    TextField("Instructor (optional)", text: $instructor)
                    TextField("Meeting URL (optional)", text: $meetingUrl)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }

                Section("Accent Marker") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) {
                            ForEach(BunkMathSubjectColors.palette, id: \.self) { argb in
                                let swatchColor = Color(hex: UInt32(truncatingIfNeeded: argb) & 0x00FF_FFFF)
                                Button {
                                    colorArgb = argb
                                } label: {
                                    Circle()
                                        .fill(swatchColor)
                                        .frame(width: 28, height: 28)
                                        .overlay(
                                            Circle()
                                                .strokeBorder(palette.textPrimary, lineWidth: colorArgb == argb ? 2.5 : 0)
                                                .padding(-3)
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                }

                Section("Target Override") {
                    HStack {
                        Text("Custom target %")
                            .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                            .foregroundStyle(palette.textPrimary)
                        Spacer()
                        SquashSwitch(isOn: $hasCustomTarget, accessibilityLabelText: "Custom target percentage")
                    }
                    if hasCustomTarget {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("\(customTarget)%")
                                .bunkMathTextStyle(BunkMathMetricText.title)
                                .foregroundStyle(palette.textPrimary)
                            VelocityTiltSlider(value: $customTarget, range: 1...100)
                                .padding(.top, 26)
                        }
                    } else if let semester = store.activeSemester {
                        Text("Uses semester default (\(semester.defaultTargetPercent)%)")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                    }
                }

                Section("Prior Attendance Baseline") {
                    Stepper("Attended: \(baselineAttended)", value: $baselineAttended, in: 0...max(baselineTotal, baselineAttended, 500))
                        .onChange(of: baselineAttended) { _, newValue in
                            if newValue > baselineTotal { baselineTotal = newValue }
                        }
                    Stepper("Total Held: \(baselineTotal)", value: $baselineTotal, in: baselineAttended...max(baselineTotal, baselineAttended, 500))
                }

                Section {
                    PulseConfirmButton(
                        title: editingSubject == nil ? "Create Subject" : "Save Changes",
                        state: saveState,
                        confirmedTitle: "Saved",
                        isEnabled: canSave
                    ) {
                        save()
                    }
                    .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                    .listRowBackground(Color.clear)
                }

                if let editingSubject {
                    Section("Danger Zone") {
                        HStack {
                            Text("Archived")
                                .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                            Spacer()
                            SquashSwitch(isOn: $isArchived, accessibilityLabelText: "Archived")
                        }
                        HoldToConfirmButton(
                            title: "Hold to Delete Subject",
                            systemImage: "trash",
                            isCapsule: false
                        ) {
                            store.deleteSubject(editingSubject.id)
                            dismiss()
                        }
                        .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
                    }
                }
            }
            .navigationTitle(editingSubject == nil ? "New Subject" : "Edit Subject")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .onAppear(perform: populateInitialValues)
        }
    }

    private func populateInitialValues() {
        if let subject = editingSubject {
            name = subject.name
            code = subject.code ?? ""
            instructor = subject.instructorName ?? ""
            meetingUrl = subject.meetingUrl ?? ""
            colorArgb = subject.colorArgb
            if let override = subject.targetPercentOverride {
                hasCustomTarget = true
                customTarget = override
            } else {
                hasCustomTarget = false
                customTarget = store.activeSemester?.defaultTargetPercent ?? 75
            }
            isArchived = subject.isArchived
            let existingBaseline = store.baseline(subjectId: subject.id, component: .lecture)
            baselineAttended = existingBaseline?.attendedUnits ?? 0
            baselineTotal = existingBaseline?.totalUnits ?? 0
        } else {
            colorArgb = BunkMathSubjectColors.defaultColor(forIndex: store.subjects.count)
            customTarget = store.activeSemester?.defaultTargetPercent ?? 75
        }
    }

    private func save() {
        guard let semesterId = store.activeSemester?.id else { return }
        saveState = .saving
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCode = code.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedInstructor = instructor.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedUrl = meetingUrl.trimmingCharacters(in: .whitespacesAndNewlines)

        let subject = IOSSubject(
            id: editingSubject?.id ?? UUID().uuidString,
            semesterId: semesterId,
            name: trimmedName,
            code: trimmedCode.isEmpty ? nil : trimmedCode,
            colorArgb: colorArgb,
            targetPercentOverride: hasCustomTarget ? min(max(customTarget, 1), 100) : nil,
            instructorName: trimmedInstructor.isEmpty ? nil : trimmedInstructor,
            meetingUrl: trimmedUrl.isEmpty ? nil : trimmedUrl,
            isArchived: isArchived
        )

        var baselines: [IOSSubjectBaseline] = []
        if baselineTotal > 0 || store.baseline(subjectId: subject.id, component: .lecture) != nil {
            baselines.append(
                IOSSubjectBaseline(
                    subjectId: subject.id,
                    componentType: .lecture,
                    attendedUnits: baselineAttended,
                    totalUnits: baselineTotal
                )
            )
        }

        if store.saveSubject(subject, baselines: baselines) {
            saveState = .confirmed
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                dismiss()
            }
        } else {
            saveState = .idle
        }
    }
}

private struct DeleteConfirmSheet: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    let title: String
    let message: String
    let confirmTitle: String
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
                HoldToConfirmButton(title: confirmTitle, systemImage: "trash") {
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
