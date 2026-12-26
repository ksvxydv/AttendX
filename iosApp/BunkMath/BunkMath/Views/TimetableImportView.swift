import BunkMathShared
import Combine
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// SwiftUI view model driving BunkMath's 2-Tier Timetable Scanner & Review flow.
@MainActor
final class TimetableImportViewModel: ObservableObject {
    enum Phase: Equatable {
        case picker
        case scanning(String)
        case review
        case failed(String)
    }

    @Published var phase: Phase = .picker
    @Published var isScanningAiVision = false
    @Published var hasManualEdits = false
    @Published var showAiOverwriteAlert = false
    @Published var aiVisionScopeNotice: String?
    @Published var statusBanner: String?
    @Published var errorBanner: String?

    @Published var charts: [ChartParseResult] = []
    @Published var selectedChartIndex = 0
    @Published var availableSections: [String] = []
    @Published var selectedSection: String?
    @Published var availableBatches: [String] = []
    @Published var selectedBatch: String?

    @Published var subjects: [ImportedSubjectDraft] = []
    @Published var slots: [ImportedSlotDraft] = []
    @Published var warnings: [String] = []
    @Published var structuredWarnings: [ScanWarning] = []
    @Published var columns: [ColumnModel] = []
    @Published var headerWarnings: [ScanWarning] = []
    @Published var isOfflinePdf = false

    @Published var shareFileURL: URL?
    @Published var showShareSheet = false

    private var cachedPdfURL: URL?
    private var cachedPdfPages: [PageGeometry] = []
    private var cachedPdfPageCount: Int = 0
    private var cachedImages: [UIImage] = []
    private let scannerClient: IOSScannerClient

    init(scannerClient: IOSScannerClient = IOSScannerClient()) {
        self.scannerClient = scannerClient
    }

    deinit {
        if let url = cachedPdfURL {
            try? FileManager.default.removeItem(at: url)
        }
    }

    static func cleanupStaleScanTempFiles(fileManager: FileManager = .default) {
        let tempDir = fileManager.temporaryDirectory
        guard let items = try? fileManager.contentsOfDirectory(
            at: tempDir,
            includingPropertiesForKeys: nil,
            options: [.skipsHiddenFiles]
        ) else { return }
        for url in items where url.lastPathComponent.hasPrefix("bunkmath-scan-") {
            try? fileManager.removeItem(at: url)
        }
    }

    var canRunAiVision: Bool {
        !cachedImages.isEmpty || cachedPdfURL != nil
    }

    var includedSlotCount: Int {
        let includedSubjectIds = Set(subjects.filter(\.isIncluded).map(\.draftId))
        return slots.filter { $0.isIncluded && includedSubjectIds.contains($0.subjectDraftId) && $0.componentType != nil }.count
    }

    var groupedSlotsByDay: [(dayOfWeek: Int, slots: [ImportedSlotDraft])] {
        let grouped = Dictionary(grouping: slots, by: { Int($0.dayOfWeek) })
        return grouped.keys.sorted().map { day in
            let sorted = (grouped[day] ?? []).sorted {
                if $0.startTimeMinutes != $1.startTimeMinutes { return $0.startTimeMinutes < $1.startTimeMinutes }
                return $0.endTimeMinutes < $1.endTimeMinutes
            }
            return (day, sorted)
        }
    }

    // MARK: - Tier 1: On-Device PDF Scan

    func scanPDF(url: URL, store: BunkMathStore) {
        let didAccess = url.startAccessingSecurityScopedResource()
        defer {
            if didAccess { url.stopAccessingSecurityScopedResource() }
        }

        // Copy to a temporary sandbox file so page-1 AI Vision fallback remains accessible safely.
        let tempCopy = FileManager.default.temporaryDirectory
            .appendingPathComponent("bunkmath-scan-\(UUID().uuidString).pdf")
        do {
            if FileManager.default.fileExists(atPath: tempCopy.path) {
                try FileManager.default.removeItem(at: tempCopy)
            }
            try FileManager.default.copyItem(at: url, to: tempCopy)
        } catch {
            phase = .failed("Could not open PDF file: \(error.localizedDescription)")
            return
        }

        if let previous = cachedPdfURL {
            try? FileManager.default.removeItem(at: previous)
        }
        cachedPdfURL = tempCopy
        cachedImages = []
        isOfflinePdf = true
        hasManualEdits = false
        errorBanner = nil
        statusBanner = nil
        aiVisionScopeNotice = nil
        phase = .scanning("Extracting PDF geometry on-device...")

        let existingSubjects = store.subjects.map(\.toKotlin)
        let existingSlots = store.activeSlots.map(\.toKotlin)
        let defaultLabUnits = store.preferences.defaultLabUnits
        let todayEpoch = BunkMathDate.todayEpochDay()

        Task {
            let outcome = await Task.detached(priority: .userInitiated) {
                PDFKitGeometryExtractor.extract(url: tempCopy)
            }.value

            switch outcome {
            case .failure(_, let message):
                phase = .failed(message)
            case .success(let doc):
                cachedPdfPageCount = Int(doc.pageCount)
                let pages = doc.pages.map(\.geometry)
                cachedPdfPages = pages

                phase = .scanning("Parsing timetable layout offline...")
                let parsedCharts = DeterministicTimetableParser.shared.parseCharts(
                    pages: pages,
                    selectedSection: nil,
                    selectedBatch: nil,
                    defaultLabUnits: Int32(defaultLabUnits)
                )

                guard !parsedCharts.isEmpty else {
                    phase = .failed("No vector timetable grid found in this PDF. You can scan page 1 with AI Vision or pick a screenshot.")
                    return
                }

                charts = parsedCharts
                selectedChartIndex = 0
                let first = parsedCharts[0]
                availableSections = first.vocabulary.sections.sorted()
                availableBatches = first.vocabulary.batches.sorted()
                selectedSection = nil
                selectedBatch = nil

                applyPlan(
                    from: first.scanResult,
                    columns: first.columns,
                    headerWarnings: first.headerWarnings,
                    existingSubjects: existingSubjects,
                    existingSlots: existingSlots,
                    referenceEpochDay: todayEpoch,
                    defaultLabUnits: defaultLabUnits
                )
                statusBanner = "Parsed 100% offline from PDF geometry."
                phase = .review
            }
        }
    }

    func applySectionOrBatchFilter(section: String?, batch: String?, store: BunkMathStore) {
        selectedSection = section
        selectedBatch = batch
        guard !cachedPdfPages.isEmpty else { return }

        let parsedCharts = DeterministicTimetableParser.shared.parseCharts(
            pages: cachedPdfPages,
            selectedSection: section,
            selectedBatch: batch,
            defaultLabUnits: Int32(store.preferences.defaultLabUnits)
        )
        guard !parsedCharts.isEmpty else { return }
        let idx = min(selectedChartIndex, parsedCharts.count - 1)
        charts = parsedCharts
        selectedChartIndex = idx
        applyPlan(
            from: parsedCharts[idx].scanResult,
            columns: parsedCharts[idx].columns,
            headerWarnings: parsedCharts[idx].headerWarnings,
            existingSubjects: store.subjects.map(\.toKotlin),
            existingSlots: store.activeSlots.map(\.toKotlin),
            referenceEpochDay: BunkMathDate.todayEpochDay(),
            defaultLabUnits: store.preferences.defaultLabUnits
        )
        hasManualEdits = false
    }

    func selectChart(index: Int, store: BunkMathStore) {
        guard charts.indices.contains(index) else { return }
        selectedChartIndex = index
        let chart = charts[index]
        availableSections = chart.vocabulary.sections.sorted()
        availableBatches = chart.vocabulary.batches.sorted()
        selectedSection = nil
        selectedBatch = nil
        applyPlan(
            from: chart.scanResult,
            columns: chart.columns,
            headerWarnings: chart.headerWarnings,
            existingSubjects: store.subjects.map(\.toKotlin),
            existingSlots: store.activeSlots.map(\.toKotlin),
            referenceEpochDay: BunkMathDate.todayEpochDay(),
            defaultLabUnits: store.preferences.defaultLabUnits
        )
        hasManualEdits = false
    }

    // MARK: - Tier 1: On-Device Apple Vision OCR

    func scanImages(_ images: [UIImage], store: BunkMathStore) {
        guard !images.isEmpty else { return }
        cachedImages = images
        if let previous = cachedPdfURL {
            try? FileManager.default.removeItem(at: previous)
        }
        cachedPdfURL = nil
        cachedPdfPages = []
        cachedPdfPageCount = 0
        isOfflinePdf = false
        hasManualEdits = false
        errorBanner = nil
        statusBanner = nil
        if images.count > IOSScannerClient.maxFullImages {
            aiVisionScopeNotice = "Offline OCR scans image 1 of \(images.count). If you opt into AI Vision, only the first 2 of \(images.count) images will be scanned."
        } else if images.count > 1 {
            aiVisionScopeNotice = "Offline OCR scans only image 1 of \(images.count). Opt into AI Vision to scan both images."
        } else {
            aiVisionScopeNotice = nil
        }
        phase = .scanning("Running Apple Vision OCR on-device...")

        let primaryImage = images[0]
        let defaultLabUnits = store.preferences.defaultLabUnits
        let existingSubjects = store.subjects.map(\.toKotlin)
        let existingSlots = store.activeSlots.map(\.toKotlin)
        let todayEpoch = BunkMathDate.todayEpochDay()

        Task { [weak self] in
            let outcomeTuple = await VisionImageOcrExtractor.process(
                image: primaryImage,
                pageNumber: 1,
                defaultLabUnits: defaultLabUnits
            ) { [weak self] stage in
                let label: String = switch stage {
                case .checkingQuality: "Checking image quality..."
                case .detectingGrid: "Detecting table grid..."
                case .readingCells: "Reading cells on-device..."
                case .validatingTimetable: "Validating timetable..."
                default: "Processing image..."
                }
                Task { @MainActor [weak self] in
                    self?.phase = .scanning(label)
                }
            }
            guard let self else { return }

            if let error = outcomeTuple.error {
                phase = .failed(error.localizedDescription)
                return
            }

            switch outcomeTuple.outcome {
            case let rejected as ImagePipelineResultQualityRejected:
                let msg = rejected.report.primaryMessage ?? "Image quality is too low for reliable offline OCR. Try a clearer photo or opt into AI Vision."
                phase = .failed(msg)
            case is ImagePipelineResultGridNotFound:
                phase = .failed("Could not detect a clear timetable grid offline. You can opt into Scan with AI Vision below.")
            case let success as ImagePipelineResultSuccess:
                charts = [success.chart]
                selectedChartIndex = 0
                availableSections = success.chart.vocabulary.sections.sorted()
                availableBatches = success.chart.vocabulary.batches.sorted()
                selectedSection = nil
                selectedBatch = nil
                applyPlan(
                    from: success.scanResult,
                    columns: success.chart.columns,
                    headerWarnings: success.chart.headerWarnings,
                    existingSubjects: existingSubjects,
                    existingSlots: existingSlots,
                    referenceEpochDay: todayEpoch,
                    defaultLabUnits: defaultLabUnits
                )
                statusBanner = "Parsed on-device with Apple Vision OCR. Review highlighted slots."
                phase = .review
            default:
                phase = .failed("On-device image scan returned an unexpected result. You can try Scan with AI Vision.")
            }
        }
    }

    // MARK: - Tier 2: Opt-In AI Vision

    func requestAiVisionScan(store: BunkMathStore, confirmedOverwrite: Bool = false) {
        guard canRunAiVision else {
            errorBanner = "Select a PDF or image before running AI Vision."
            return
        }
        if case .review = phase, hasManualEdits, !confirmedOverwrite, !slots.isEmpty {
            showAiOverwriteAlert = true
            return
        }

        // Compute explicit scope notice before upload.
        if cachedImages.count > IOSScannerClient.maxFullImages {
            aiVisionScopeNotice = "AI Vision scanned only the first 2 of \(cachedImages.count) images."
        } else if cachedImages.isEmpty, cachedPdfURL != nil, cachedPdfPageCount > 1 {
            aiVisionScopeNotice = "AI Vision scanned only page 1 of \(cachedPdfPageCount) PDF pages (raw PDFs are never uploaded)."
        } else if cachedImages.isEmpty, cachedPdfURL != nil {
            aiVisionScopeNotice = "AI Vision scanned page 1 of the PDF (raw PDFs are never uploaded)."
        } else {
            aiVisionScopeNotice = nil
        }

        isScanningAiVision = true
        errorBanner = nil
        let defaultLabUnits = store.preferences.defaultLabUnits
        let existingSubjects = store.subjects.map(\.toKotlin)
        let existingSlots = store.activeSlots.map(\.toKotlin)
        let todayEpoch = BunkMathDate.todayEpochDay()

        Task {
            defer { isScanningAiVision = false }

            let uploadImages: [UIImage]
            if !cachedImages.isEmpty {
                uploadImages = Array(cachedImages.prefix(IOSScannerClient.maxFullImages))
            } else if let pdfURL = cachedPdfURL,
                      let page1 = PDFKitGeometryExtractor.renderPageAsUIImage(url: pdfURL, pageIndex: 0) {
                uploadImages = [page1]
            } else {
                errorBanner = "Could not render source image for AI Vision."
                return
            }

            let prepared = IOSScannerClient.prepareImagesForUpload(uploadImages)
            guard !prepared.isEmpty else {
                errorBanner = "Could not compress image under the 1.26 MB upload limit."
                return
            }

            let outcome = await scannerClient.parseTimetableImage(
                images: prepared,
                defaultLabUnits: defaultLabUnits
            )

            switch outcome {
            case .failure(let err, _):
                errorBanner = err.localizedDescription
            case .success(let scanResult, let meta):
                hasManualEdits = false
                availableSections = []
                availableBatches = []
                selectedSection = nil
                selectedBatch = nil
                applyPlan(
                    from: scanResult,
                    columns: scanResult.cellGrid?.columns ?? [],
                    headerWarnings: scanResult.cellGrid?.headerWarnings ?? [],
                    existingSubjects: existingSubjects,
                    existingSlots: existingSlots,
                    referenceEpochDay: todayEpoch,
                    defaultLabUnits: defaultLabUnits
                )
                let route = meta.provider == "gemini-byok" ? "direct Gemini BYOK" : "Cloudflare Worker v2"
                let degradedSuffix = meta.degraded ? " (fallback model)" : ""
                statusBanner = "Parsed via \(route)\(degradedSuffix). All slots capped at AMBER/RED — verify before importing."
                phase = .review
            }
        }
    }

    // MARK: - Review Mutations & Live Re-analysis

    func toggleSlotIncluded(_ slotId: String, store: BunkMathStore) {
        guard let idx = slots.firstIndex(where: { $0.draftId == slotId }) else { return }
        let current = slots[idx]
        guard current.componentType != nil else { return }
        slots[idx] = copySlot(current, isIncluded: !current.isIncluded)
        hasManualEdits = true
        reanalyze(store: store)
    }

    func deleteSlot(_ slotId: String, store: BunkMathStore) {
        slots.removeAll { $0.draftId == slotId }
        hasManualEdits = true
        reanalyze(store: store)
    }

    func updateSlot(
        draftId: String,
        subjectName: String,
        componentType: IOSComponentType,
        dayOfWeek: Int,
        startMinutes: Int,
        endMinutes: Int,
        room: String?,
        units: Int,
        store: BunkMathStore
    ) {
        guard let idx = slots.firstIndex(where: { $0.draftId == draftId }) else { return }
        let old = slots[idx]
        let cleanRoom = RoomNameSanitizer.shared.sanitize(raw: room)
        let cleanName = subjectName.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedName = cleanName.isEmpty ? old.subjectName : cleanName

        var targetSubjectDraftId = old.subjectDraftId
        if resolvedName != old.subjectName {
            let normalizedNew = resolvedName.lowercased()
            if let existingDraft = subjects.first(where: { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == normalizedNew }) {
                targetSubjectDraftId = existingDraft.draftId
            } else {
                let siblingCount = slots.filter { $0.subjectDraftId == old.subjectDraftId && $0.draftId != old.draftId }.count
                if siblingCount == 0, let subjectIdx = subjects.firstIndex(where: { $0.draftId == old.subjectDraftId }) {
                    let existing = subjects[subjectIdx]
                    let matchedExisting = store.subjects.first { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == normalizedNew }
                    let newMatch: SubjectMatchStatus = matchedExisting.map { SubjectMatchStatusMatchedExisting(existingId: $0.id) } ?? SubjectMatchStatusNewSubject.shared
                    subjects[subjectIdx] = existing.doCopy(
                        draftId: existing.draftId,
                        code: existing.code,
                        name: resolvedName,
                        instructorName: existing.instructorName,
                        colorArgb: existing.colorArgb,
                        matchStatus: newMatch,
                        isIncluded: true
                    )
                } else {
                    let newDraftId = "sub_edit_\(UUID().uuidString)"
                    let matchedExisting = store.subjects.first { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == normalizedNew }
                    let newMatch: SubjectMatchStatus = matchedExisting.map { SubjectMatchStatusMatchedExisting(existingId: $0.id) } ?? SubjectMatchStatusNewSubject.shared
                    let colorArgb = BunkMathSubjectColors.defaultColor(forIndex: subjects.count)
                    subjects.append(
                        ImportedSubjectDraft(
                            draftId: newDraftId,
                            code: nil,
                            name: resolvedName,
                            instructorName: nil,
                            colorArgb: colorArgb,
                            matchStatus: newMatch,
                            isIncluded: true
                        )
                    )
                    targetSubjectDraftId = newDraftId
                }
            }
        }

        slots[idx] = old.doCopy(
            draftId: old.draftId,
            subjectDraftId: targetSubjectDraftId,
            subjectName: resolvedName,
            componentType: componentType.toKotlin,
            rawComponentType: componentType.shortBadge,
            units: Int32(min(max(units, 1), 3)),
            hasExplicitUnitsOverride: true,
            dayOfWeek: Int32(dayOfWeek),
            startTimeMinutes: Int32(startMinutes),
            endTimeMinutes: Int32(endMinutes),
            roomNumber: cleanRoom,
            section: old.section,
            batch: old.batch,
            instructor: old.instructor,
            confidence: old.confidence,
            flags: old.flags,
            provenance: old.provenance,
            isDuplicateOfExisting: old.isDuplicateOfExisting,
            isDuplicateInDraft: old.isDuplicateInDraft,
            overlapWarning: nil,
            warningMessage: nil,
            isIncluded: true
        )
        hasManualEdits = true
        reanalyze(store: store)
    }

    // MARK: - Diagnostic Export (Zero PII)

    func exportDiagnosticJSON() {
        let hasGap = headerWarnings.contains { $0.flag == ScanFlag.headerGap }
            || structuredWarnings.contains { $0.flag == ScanFlag.headerGap }
        let json = ScanDiagnosticExporter.shared.exportJson(
            columns: columns,
            slots: slots,
            subjectCount: Int32(subjects.count),
            structuredWarnings: structuredWarnings,
            headerWarnings: headerWarnings,
            isOfflinePdf: isOfflinePdf,
            hasHeaderGapWarning: hasGap
        )
        let outURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("bunkmath-scan-diagnostic-\(Int(Date().timeIntervalSince1970)).json")
        do {
            try Data(json.utf8).write(to: outURL, options: .atomic)
            shareFileURL = outURL
            showShareSheet = true
        } catch {
            errorBanner = "Could not export diagnostic JSON: \(error.localizedDescription)"
        }
    }

    // MARK: - Commit to SQLite

    func commit(store: BunkMathStore) -> IOSTimetableImportSummary? {
        guard includedSlotCount > 0 else {
            errorBanner = "Select at least one valid class slot to import."
            return nil
        }
        return store.commitTimetableImport(subjects: subjects, slots: slots)
    }

    func reset() {
        if let url = cachedPdfURL {
            try? FileManager.default.removeItem(at: url)
        }
        cachedPdfURL = nil
        cachedPdfPages = []
        cachedPdfPageCount = 0
        cachedImages = []
        phase = .picker
        errorBanner = nil
        statusBanner = nil
        aiVisionScopeNotice = nil
        hasManualEdits = false
        subjects = []
        slots = []
        warnings = []
        structuredWarnings = []
    }

    // MARK: - Helpers

    private func applyPlan(
        from scanResult: ScanResult,
        columns: [ColumnModel],
        headerWarnings: [ScanWarning],
        existingSubjects: [BunkMathShared.Subject],
        existingSlots: [BunkMathShared.TimetableSlot],
        referenceEpochDay: Int64,
        defaultLabUnits: Int
    ) {
        let plan = TimetableImportMapper.shared.map(
            extracted: scanResult,
            existingSubjects: existingSubjects,
            existingSlots: existingSlots,
            referenceEpochDay: KotlinLong(value: referenceEpochDay),
            defaultLabUnits: Int32(defaultLabUnits),
            colorPalette: TimetableImportMapper.shared.DefaultSubjectPalette
        )
        self.subjects = plan.subjects
        self.slots = plan.slots
        self.warnings = plan.warnings
        self.structuredWarnings = plan.structuredWarnings
        self.columns = columns
        self.headerWarnings = headerWarnings
    }

    private func reanalyze(store: BunkMathStore) {
        let analysis = ReviewAnalyzer.shared.analyze(
            draftSubjects: subjects,
            draftSlots: slots,
            existingSubjects: store.subjects.map(\.toKotlin),
            existingSlots: store.activeSlots.map(\.toKotlin),
            referenceEpochDay: KotlinLong(value: BunkMathDate.todayEpochDay()),
            baseWarnings: structuredWarnings
        )
        slots = analysis.slots
        warnings = analysis.warningMessages
        structuredWarnings = analysis.warnings
    }

    private func copySlot(_ old: ImportedSlotDraft, isIncluded: Bool) -> ImportedSlotDraft {
        old.doCopy(
            draftId: old.draftId,
            subjectDraftId: old.subjectDraftId,
            subjectName: old.subjectName,
            componentType: old.componentType,
            rawComponentType: old.rawComponentType,
            units: old.units,
            hasExplicitUnitsOverride: old.hasExplicitUnitsOverride,
            dayOfWeek: old.dayOfWeek,
            startTimeMinutes: old.startTimeMinutes,
            endTimeMinutes: old.endTimeMinutes,
            roomNumber: old.roomNumber,
            section: old.section,
            batch: old.batch,
            instructor: old.instructor,
            confidence: old.confidence,
            flags: old.flags,
            provenance: old.provenance,
            isDuplicateOfExisting: old.isDuplicateOfExisting,
            isDuplicateInDraft: old.isDuplicateInDraft,
            overlapWarning: old.overlapWarning,
            warningMessage: old.warningMessage,
            isIncluded: isIncluded
        )
    }
}

// MARK: - Main Scanner & Review View

struct TimetableImportView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: BunkMathStore
    @StateObject private var viewModel = TimetableImportViewModel()

    @State private var showPdfImporter = false
    @State private var showCameraPicker = false
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var editingSlot: ImportedSlotDraft?
    @State private var showNoSemesterAlert = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        NavigationStack {
            ZStack {
                BunkMathBackdrop()

                Group {
                    switch viewModel.phase {
                    case .picker:
                        sourcePickerContent(palette: palette)
                    case .scanning(let message):
                        scanningProgressContent(message: message, palette: palette)
                    case .failed(let message):
                        failureContent(message: message, palette: palette)
                    case .review:
                        reviewContent(palette: palette)
                    }
                }
            }
            .navigationTitle("Scan Timetable")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                        .foregroundStyle(palette.textPrimary)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    if case .review = viewModel.phase {
                        Menu {
                            if viewModel.canRunAiVision {
                                Button {
                                    viewModel.requestAiVisionScan(store: store)
                                } label: {
                                    Label("Scan with AI Vision", systemImage: "sparkles")
                                }
                            }
                            Button {
                                viewModel.exportDiagnosticJSON()
                            } label: {
                                Label("Save Diagnostic JSON", systemImage: "square.and.arrow.up")
                            }
                            Button {
                                viewModel.reset()
                            } label: {
                                Label("Choose Different Source", systemImage: "arrow.counterclockwise")
                            }
                        } label: {
                            Image(systemName: "ellipsis.circle")
                                .foregroundStyle(palette.textPrimary)
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                if case .review = viewModel.phase {
                    commitBar(palette: palette)
                }
            }
            .fileImporter(
                isPresented: $showPdfImporter,
                allowedContentTypes: [.pdf],
                allowsMultipleSelection: false
            ) { result in
                switch result {
                case .success(let urls):
                    if let url = urls.first {
                        viewModel.scanPDF(url: url, store: store)
                    }
                case .failure(let error):
                    viewModel.phase = .failed("Could not import PDF: \(error.localizedDescription)")
                }
            }
            .onChange(of: selectedPhotoItems) { _, items in
                guard !items.isEmpty else { return }
                Task {
                    var loaded: [UIImage] = []
                    var firstError: Error?
                    for item in items.prefix(4) {
                        do {
                            if let data = try await item.loadTransferable(type: Data.self),
                               let image = UIImage(data: data) {
                                loaded.append(image)
                            }
                        } catch {
                            if firstError == nil { firstError = error }
                        }
                    }
                    selectedPhotoItems = []
                    if !loaded.isEmpty {
                        viewModel.scanImages(loaded, store: store)
                    } else {
                        let detail = firstError?.localizedDescription ?? "The selected photo could not be decoded."
                        viewModel.phase = .failed("Could not load photo: \(detail)")
                    }
                }
            }
            .fullScreenCover(isPresented: $showCameraPicker) {
                DocumentCameraPicker(
                    onImagesCaptured: { images in
                        showCameraPicker = false
                        viewModel.scanImages(images, store: store)
                    },
                    onCancel: {
                        showCameraPicker = false
                    },
                    onFailure: { error in
                        showCameraPicker = false
                        viewModel.phase = .failed("Camera scan failed: \(error.localizedDescription)")
                    }
                )
                .ignoresSafeArea()
            }
            .sheet(item: $editingSlot) { slot in
                DraftSlotEditorSheet(slot: slot) { name, type, day, start, end, room, units in
                    viewModel.updateSlot(
                        draftId: slot.draftId,
                        subjectName: name,
                        componentType: type,
                        dayOfWeek: day,
                        startMinutes: start,
                        endMinutes: end,
                        room: room,
                        units: units,
                        store: store
                    )
                } onDelete: {
                    viewModel.deleteSlot(slot.draftId, store: store)
                }
            }
            .sheet(isPresented: $viewModel.showShareSheet) {
                if let url = viewModel.shareFileURL {
                    BunkMathShareSheet(activityItems: [url])
                }
            }
            .alert("Overwrite Manual Edits?", isPresented: $viewModel.showAiOverwriteAlert) {
                Button("Cancel", role: .cancel) {}
                Button("Scan & Replace", role: .destructive) {
                    viewModel.requestAiVisionScan(store: store, confirmedOverwrite: true)
                }
            } message: {
                Text("Running Scan with AI Vision will replace your manual edits in this review draft.")
            }
            .alert("No Active Semester", isPresented: $showNoSemesterAlert) {
                Button("OK", role: .cancel) {}
            } message: {
                Text("Create or activate a semester in Settings before importing a timetable.")
            }
        }
    }

    // MARK: - Source Picker

    private func sourcePickerContent(palette: BunkMathPalette) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                BunkMathCard {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 8) {
                            Image(systemName: "lock.shield")
                                .foregroundStyle(palette.textPrimary)
                            Text("On-Device First")
                                .font(.headline.weight(.medium))
                                .foregroundStyle(palette.textPrimary)
                        }
                        Text("Digital PDFs and clear screenshots are parsed 100% on-device with zero network calls. Cloud AI Vision is strictly opt-in.")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted)
                    }
                }

                Button {
                    showPdfImporter = true
                } label: {
                    sourceOptionCard(
                        icon: "doc.text.magnifyingglass",
                        title: "Import PDF",
                        subtitle: "Deterministic vector parser (offline)",
                        palette: palette
                    )
                }
                .buttonStyle(.plain)

                PhotosPicker(selection: $selectedPhotoItems, maxSelectionCount: 4, matching: .images) {
                    sourceOptionCard(
                        icon: "photo.on.rectangle.angled",
                        title: "Pick Photos",
                        subtitle: "Apple Vision OCR on screenshots or photos",
                        palette: palette
                    )
                }
                .buttonStyle(.plain)

                if DocumentCameraPicker.isSupported {
                    Button {
                        showCameraPicker = true
                    } label: {
                        sourceOptionCard(
                            icon: "camera.viewfinder",
                            title: "Scan with Camera",
                            subtitle: "Capture printed or displayed timetables",
                            palette: palette
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(16)
        }
    }

    private func sourceOptionCard(icon: String, title: String, subtitle: String, palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 15) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.title3)
                    .frame(width: 32)
                    .foregroundStyle(palette.textPrimary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.textPrimary)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.textMuted)
            }
        }
    }

    // MARK: - Progress & Failure

    private func scanningProgressContent(message: String, palette: BunkMathPalette) -> some View {
        VStack(spacing: 16) {
            ProgressView()
                .controlSize(.large)
                .tint(palette.textPrimary)
            Text(message)
                .font(.subheadline)
                .foregroundStyle(palette.textMuted)
                .multilineTextAlignment(.center)
        }
        .padding(32)
    }

    private func failureContent(message: String, palette: BunkMathPalette) -> some View {
        ScrollView {
            VStack(spacing: 14) {
                BunkMathCard(padding: 18) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(spacing: 8) {
                            Image(systemName: "exclamationmark.triangle")
                                .foregroundStyle(palette.status.absentAccent)
                            Text("Couldn't Parse Offline")
                                .font(.headline.weight(.medium))
                                .foregroundStyle(palette.textPrimary)
                        }
                        Text(message)
                            .font(.subheadline)
                            .foregroundStyle(palette.textMuted)
                    }
                }

                if let notice = viewModel.aiVisionScopeNotice {
                    scopeNoticeBanner(notice, palette: palette)
                }

                if let errorBanner = viewModel.errorBanner {
                    errorBannerView(errorBanner, palette: palette)
                }

                if viewModel.canRunAiVision {
                    MorphingProgressButton(
                        label: "Scan with AI Vision (Opt-In)",
                        systemImage: "sparkles",
                        isBusy: viewModel.isScanningAiVision,
                        style: .primary
                    ) {
                        viewModel.requestAiVisionScan(store: store)
                    }
                }

                Button {
                    viewModel.reset()
                } label: {
                    Text("Choose Another File")
                        .font(.subheadline.weight(.medium))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 11)
                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(palette.subtleSurface))
                        .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(palette.border, lineWidth: 1))
                        .foregroundStyle(palette.textPrimary)
                }
                .buttonStyle(.plain)
            }
            .padding(16)
        }
    }

    // MARK: - Review List

    private func reviewContent(palette: BunkMathPalette) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if let banner = viewModel.statusBanner {
                    BunkMathCard(padding: 12) {
                        HStack(spacing: 8) {
                            Image(systemName: "checkmark.shield")
                                .foregroundStyle(palette.status.presentAccent)
                            Text(banner)
                                .font(.caption)
                                .foregroundStyle(palette.textPrimary)
                        }
                    }
                }

                if let notice = viewModel.aiVisionScopeNotice {
                    scopeNoticeBanner(notice, palette: palette)
                }

                if let errorBanner = viewModel.errorBanner {
                    errorBannerView(errorBanner, palette: palette)
                }

                if viewModel.isScanningAiVision {
                    BunkMathCard(padding: 12) {
                        HStack(spacing: 10) {
                            ProgressView().tint(palette.textPrimary)
                            Text("Running opt-in AI Vision scan...")
                                .font(.caption)
                                .foregroundStyle(palette.textMuted)
                        }
                    }
                }

                // Multi-chart picker if PDF contains multiple charts
                if viewModel.charts.count > 1 {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(viewModel.charts.indices, id: \.self) { idx in
                                let isSelected = viewModel.selectedChartIndex == idx
                                Button {
                                    viewModel.selectChart(index: idx, store: store)
                                } label: {
                                    Text("Chart \(idx + 1)")
                                        .font(.caption.weight(.semibold))
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 6)
                                        .background(Capsule().fill(isSelected ? palette.textPrimary : palette.cardBackground))
                                        .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                                        .foregroundStyle(isSelected ? (palette.isDark ? Color.black : Color.white) : palette.textPrimary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }

                // Section / Batch Filter for multi-section PDFs
                if !viewModel.availableSections.isEmpty || !viewModel.availableBatches.isEmpty {
                    BunkMathCard(padding: 12) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Filter Section / Batch")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.textMuted)
                            if !viewModel.availableSections.isEmpty {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 6) {
                                        filterChip(title: "All Sections", selected: viewModel.selectedSection == nil, palette: palette) {
                                            viewModel.applySectionOrBatchFilter(section: nil, batch: viewModel.selectedBatch, store: store)
                                        }
                                        ForEach(viewModel.availableSections, id: \.self) { section in
                                            filterChip(title: section, selected: viewModel.selectedSection == section, palette: palette) {
                                                viewModel.applySectionOrBatchFilter(section: section, batch: viewModel.selectedBatch, store: store)
                                            }
                                        }
                                    }
                                }
                            }
                            if !viewModel.availableBatches.isEmpty {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 6) {
                                        filterChip(title: "All Batches", selected: viewModel.selectedBatch == nil, palette: palette) {
                                            viewModel.applySectionOrBatchFilter(section: viewModel.selectedSection, batch: nil, store: store)
                                        }
                                        ForEach(viewModel.availableBatches, id: \.self) { batch in
                                            filterChip(title: batch, selected: viewModel.selectedBatch == batch, palette: palette) {
                                                viewModel.applySectionOrBatchFilter(section: viewModel.selectedSection, batch: batch, store: store)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Warnings summary
                if !viewModel.warnings.isEmpty {
                    BunkMathCard(padding: 12) {
                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(viewModel.warnings.prefix(4), id: \.self) { msg in
                                HStack(alignment: .top, spacing: 6) {
                                    Image(systemName: "info.circle")
                                        .font(.caption2)
                                        .foregroundStyle(Color(hex: 0xD97706))
                                        .padding(.top, 2)
                                    Text(msg)
                                        .font(.caption2)
                                        .foregroundStyle(palette.textMuted)
                                }
                            }
                            let flaggedCount = viewModel.slots.filter { $0.confidence == .red }.count
                            if flaggedCount > 0 && viewModel.canRunAiVision {
                                MorphingProgressButton(
                                    label: flaggedCount == 1
                                        ? "Repair 1 Flagged Cell with AI"
                                        : "Repair \(flaggedCount) Flagged Cells with AI",
                                    systemImage: "wand.and.stars",
                                    isBusy: viewModel.isScanningAiVision,
                                    style: .secondary
                                ) {
                                    viewModel.requestAiVisionScan(store: store)
                                }
                                .padding(.top, 4)
                            }
                        }
                    }
                }

                // Grouped slots by day
                if viewModel.groupedSlotsByDay.isEmpty {
                    BunkMathCard(padding: 18) {
                        Text("No slots parsed. Try a different filter or run Scan with AI Vision.")
                            .font(.subheadline)
                            .foregroundStyle(palette.textMuted)
                    }
                } else {
                    ForEach(viewModel.groupedSlotsByDay, id: \.dayOfWeek) { group in
                        SectionHeaderLabel(
                            title: fullWeekdayName(group.dayOfWeek),
                            trailing: "\(group.slots.count)"
                        )
                        ForEach(group.slots, id: \.draftId) { slot in
                            draftSlotRow(slot: slot, palette: palette)
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
    }

    private func draftSlotRow(slot: ImportedSlotDraft, palette: BunkMathPalette) -> some View {
        let cleanRoom = RoomNameSanitizer.shared.sanitize(raw: slot.roomNumber)
        let confidenceInfo = confidenceBadge(slot.confidence, isDark: palette.isDark)

        return BunkMathCard(padding: 12) {
            HStack(alignment: .top, spacing: 10) {
                Button {
                    viewModel.toggleSlotIncluded(slot.draftId, store: store)
                } label: {
                    Image(systemName: slot.isIncluded ? "checkmark.circle.fill" : "circle")
                        .font(.title3)
                        .foregroundStyle(slot.isIncluded ? palette.textPrimary : palette.textMuted)
                        .padding(.top, 2)
                }
                .buttonStyle(.plain)

                Button {
                    editingSlot = slot
                } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(slot.subjectName)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(slot.isIncluded ? palette.textPrimary : palette.textMuted)
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            Text(confidenceInfo.label)
                                .font(.caption2.weight(.bold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(Capsule().fill(confidenceInfo.background))
                                .foregroundStyle(confidenceInfo.foreground)
                        }

                        HStack(spacing: 8) {
                            Text(BunkMathDate.formatTimeRange(
                                startMinutes: Int(slot.startTimeMinutes),
                                endMinutes: Int(slot.endTimeMinutes)
                            ))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(palette.textMuted)

                            if let kt = slot.componentType {
                                ComponentBadge(type: IOSComponentType(kotlin: kt))
                            } else {
                                Text("?")
                                    .font(.caption2.weight(.bold))
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 2)
                                    .background(Capsule().fill(palette.status.absentSoftBackground))
                                    .foregroundStyle(palette.status.onAbsentSoft)
                            }
                            UnitsBadge(units: Int(slot.units))

                            if let cleanRoom {
                                Text(cleanRoom)
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted)
                                    .lineLimit(1)
                            }
                        }

                        if let warning = slot.overlapWarning ?? slot.warningMessage {
                            Text(warning)
                                .font(.caption2)
                                .foregroundStyle(palette.status.absentAccent)
                        }
                    }
                }
                .buttonStyle(.plain)

                Button(role: .destructive) {
                    viewModel.deleteSlot(slot.draftId, store: store)
                } label: {
                    Image(systemName: "trash")
                        .font(.caption)
                        .foregroundStyle(palette.textMuted)
                        .padding(4)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func commitBar(palette: BunkMathPalette) -> some View {
        VStack(spacing: 8) {
            Divider().overlay(palette.border)
            HStack(spacing: 10) {
                if viewModel.canRunAiVision {
                    Button {
                        viewModel.requestAiVisionScan(store: store)
                    } label: {
                        Image(systemName: "sparkles")
                            .font(.subheadline.weight(.semibold))
                            .frame(width: 44, height: 44)
                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(palette.subtleSurface))
                            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(palette.border, lineWidth: 1))
                            .foregroundStyle(palette.textPrimary)
                    }
                    .buttonStyle(.plain)
                    .disabled(viewModel.isScanningAiVision)
                    .accessibilityLabel("Scan with AI Vision")
                }

                PulseConfirmButton(
                    title: "Commit \(viewModel.includedSlotCount) \(viewModel.includedSlotCount == 1 ? "Slot" : "Slots") to Timetable",
                    confirmedTitle: "Imported",
                    isEnabled: viewModel.includedSlotCount > 0 && !viewModel.isScanningAiVision
                ) {
                    guard store.activeSemester != nil else {
                        showNoSemesterAlert = true
                        return
                    }
                    if viewModel.commit(store: store) != nil {
                        dismiss()
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 10)
        }
        .background(palette.canvas.opacity(0.96))
    }

    private func filterChip(title: String, selected: Bool, palette: BunkMathPalette, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(.medium))
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Capsule().fill(selected ? palette.textPrimary : palette.subtleSurface))
                .overlay(Capsule().strokeBorder(palette.border, lineWidth: 1))
                .foregroundStyle(selected ? (palette.isDark ? Color.black : Color.white) : palette.textPrimary)
        }
        .buttonStyle(.plain)
    }

    private func scopeNoticeBanner(_ text: String, palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 11) {
            HStack(spacing: 8) {
                Image(systemName: "doc.badge.ellipsis")
                    .font(.caption)
                    .foregroundStyle(Color(hex: 0xD97706))
                Text(text)
                    .font(.caption)
                    .foregroundStyle(palette.textPrimary)
            }
        }
    }

    private func errorBannerView(_ text: String, palette: BunkMathPalette) -> some View {
        BunkMathCard(padding: 11) {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(palette.status.absentAccent)
                Text(text)
                    .font(.caption)
                    .foregroundStyle(palette.status.absentAccent)
            }
        }
    }

    private func confidenceBadge(_ confidence: Confidence, isDark: Bool) -> (label: String, background: Color, foreground: Color) {
        switch confidence {
        case .green:
            ("GREEN", Color(hex: 0x10B981, opacity: 0.18), isDark ? Color(hex: 0x34D399) : Color(hex: 0x047857))
        case .amber:
            ("AMBER", Color(hex: 0xF59E0B, opacity: 0.20), isDark ? Color(hex: 0xFBBF24) : Color(hex: 0xB45309))
        default:
            ("RED", Color(hex: 0xEF4444, opacity: 0.20), isDark ? Color(hex: 0xF87171) : Color(hex: 0xDC2626))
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

extension ImportedSlotDraft: @retroactive Identifiable {
    public var id: String { draftId }
}

// MARK: - Tap-to-Edit Draft Slot Sheet

private struct DraftSlotEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    let slot: ImportedSlotDraft
    let onSave: (String, IOSComponentType, Int, Int, Int, String?, Int) -> Void
    let onDelete: () -> Void

    @State private var subjectName: String = ""
    @State private var componentType: IOSComponentType = .lecture
    @State private var dayOfWeek: Int = 1
    @State private var startTime: Date = BunkMathDate.timeDate(minutesFromMidnight: 540)
    @State private var endTime: Date = BunkMathDate.timeDate(minutesFromMidnight: 600)
    @State private var room: String = ""
    @State private var units: Int = 1

    var body: some View {
        let startMins = BunkMathDate.minutesFromMidnight(from: startTime)
        let endMins = BunkMathDate.minutesFromMidnight(from: endTime)

        NavigationStack {
            Form {
                Section("Class") {
                    TextField("Subject", text: $subjectName)
                    Picker("Type", selection: $componentType) {
                        ForEach(IOSComponentType.allCases, id: \.self) { type in
                            Text("\(type.displayName) (\(type.shortBadge))").tag(type)
                        }
                    }
                    .pickerStyle(.segmented)
                    Stepper("Units: \(units)x", value: $units, in: 1...3)
                }
                Section("Schedule") {
                    Picker("Day", selection: $dayOfWeek) {
                        ForEach(1...7, id: \.self) { day in
                            Text(BunkMathDate.shortWeekdayName(day)).tag(day)
                        }
                    }
                    DatePicker("Start", selection: $startTime, displayedComponents: .hourAndMinute)
                    DatePicker("End", selection: $endTime, displayedComponents: .hourAndMinute)
                    TextField("Room (optional)", text: $room)
                }
                Section {
                    Button("Delete Draft Slot", role: .destructive) {
                        onDelete()
                        dismiss()
                    }
                }
            }
            .navigationTitle("Edit Draft Slot")
            .navigationBarTitleDisplayMode(.inline)
            .obsidianSheetBacking()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(subjectName, componentType, dayOfWeek, startMins, endMins, room, units)
                        dismiss()
                    }
                    .disabled(endMins <= startMins)
                }
            }
            .onAppear {
                subjectName = slot.subjectName
                componentType = slot.componentType.map(IOSComponentType.init(kotlin:)) ?? .lecture
                dayOfWeek = Int(slot.dayOfWeek)
                startTime = BunkMathDate.timeDate(minutesFromMidnight: Int(slot.startTimeMinutes))
                endTime = BunkMathDate.timeDate(minutesFromMidnight: Int(slot.endTimeMinutes))
                room = RoomNameSanitizer.shared.sanitize(raw: slot.roomNumber) ?? ""
                units = max(1, Int(slot.units))
            }
        }
    }
}
