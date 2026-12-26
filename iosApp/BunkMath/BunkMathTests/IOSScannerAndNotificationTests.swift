import BunkMathShared
@testable import BunkMath
import Foundation
import PDFKit
import UIKit
import XCTest

final class IOSScannerAndNotificationTests: XCTestCase {

    // MARK: - 1. PDFKitGeometryExtractor Top-Left Coordinate Extraction

    func testPDFKitGeometryExtractor_extractsTopLeftWordsFromRenderedPDF() throws {
        let pageBounds = CGRect(x: 0, y: 0, width: 612, height: 792)
        let renderer = UIGraphicsPDFRenderer(bounds: pageBounds)
        let pdfData = renderer.pdfData { ctx in
            ctx.beginPage()
            let font = UIFont.systemFont(ofSize: 12)
            let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.black]

            // Draw header near the top and body row lower down (in top-left UIKit PDF context coords)
            ("09:00-10:00" as NSString).draw(at: CGPoint(x: 120, y: 60), withAttributes: attrs)
            ("MON" as NSString).draw(at: CGPoint(x: 40, y: 120), withAttributes: attrs)
            ("CS101" as NSString).draw(at: CGPoint(x: 120, y: 120), withAttributes: attrs)
            ("TUE" as NSString).draw(at: CGPoint(x: 40, y: 200), withAttributes: attrs)

            // Draw simple grid lines
            ctx.cgContext.setStrokeColor(UIColor.black.cgColor)
            ctx.cgContext.setLineWidth(1.0)
            ctx.cgContext.move(to: CGPoint(x: 30, y: 50))
            ctx.cgContext.addLine(to: CGPoint(x: 500, y: 50))
            ctx.cgContext.move(to: CGPoint(x: 30, y: 100))
            ctx.cgContext.addLine(to: CGPoint(x: 500, y: 100))
            ctx.cgContext.move(to: CGPoint(x: 30, y: 50))
            ctx.cgContext.addLine(to: CGPoint(x: 30, y: 260))
            ctx.cgContext.move(to: CGPoint(x: 100, y: 50))
            ctx.cgContext.addLine(to: CGPoint(x: 100, y: 260))
            ctx.cgContext.strokePath()
        }

        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("bunkmath-test-tt-\(UUID().uuidString).pdf")
        try pdfData.write(to: tempURL)
        defer { try? FileManager.default.removeItem(at: tempURL) }

        let outcome = PDFKitGeometryExtractor.extract(url: tempURL)
        guard case .success(let doc) = outcome else {
            return XCTFail("Expected PDF extraction success, got \(outcome)")
        }

        XCTAssertEqual(doc.pageCount, 1)
        let page = try XCTUnwrap(doc.pages.first)
        XCTAssertEqual(page.geometry.width, 612, accuracy: 1.0)
        XCTAssertEqual(page.geometry.height, 792, accuracy: 1.0)
        XCTAssertGreaterThanOrEqual(page.geometry.segments.count, 4, "Should extract vector grid lines")

        let headerWord = try XCTUnwrap(page.geometry.words.first { $0.text.contains("09:00") })
        let monWord = try XCTUnwrap(page.geometry.words.first { $0.text == "MON" })
        let tueWord = try XCTUnwrap(page.geometry.words.first { $0.text == "TUE" })

        // Verify top-left origin: header y0 < MON y0 < TUE y0
        XCTAssertLessThan(headerWord.y0, monWord.y0)
        XCTAssertLessThan(monWord.y0, tueWord.y0)
        XCTAssertLessThan(headerWord.y0, headerWord.y1)
        XCTAssertLessThan(headerWord.x0, headerWord.x1)
        XCTAssertGreaterThan(headerWord.y0, 0)
        XCTAssertLessThan(tueWord.y1, 792)

        // Ensure DeterministicTimetableParser consumes extracted geometry cleanly without throwing.
        _ = DeterministicTimetableParser.shared.parseCharts(
            pages: [page.geometry],
            selectedSection: nil,
            selectedBatch: nil,
            defaultLabUnits: 1
        )
    }

    func testPDFKitGeometryExtractor_enforcesDrawingBudgetsAcrossPages() throws {
        let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 200, height: 200))
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("bunkmath-test-tt-\(UUID().uuidString).pdf")
        defer { try? FileManager.default.removeItem(at: tempURL) }

        func writeGrid(pages: Int) throws {
            let pdfData = renderer.pdfData { ctx in
                for _ in 0..<pages {
                    ctx.beginPage()
                    for row in 1...12 {
                        let y = CGFloat(row * 10)
                        ctx.cgContext.move(to: CGPoint(x: 10, y: y))
                        ctx.cgContext.addLine(to: CGPoint(x: 190, y: y))
                    }
                    ctx.cgContext.strokePath()
                }
            }
            try pdfData.write(to: tempURL)
        }

        // Each page fits alone, but together their ruling segments exceed the document budget.
        try writeGrid(pages: 1)
        guard case .success = PDFKitGeometryExtractor.extract(url: tempURL, maxSegments: 20) else {
            return XCTFail("Expected one grid to fit within the segment budget")
        }

        try writeGrid(pages: 2)
        guard case .failure(let segmentError, _) = PDFKitGeometryExtractor.extract(url: tempURL, maxSegments: 20) else {
            return XCTFail("Expected two grids to exceed the document segment budget")
        }
        XCTAssertEqual(segmentError, .tooComplex)

        guard case .failure(let operationError, _) = PDFKitGeometryExtractor.extract(
            url: tempURL, maxDrawingOperations: 0
        ) else {
            return XCTFail("Expected the drawing operation budget to stop extraction")
        }
        XCTAssertEqual(operationError, .tooComplex)
    }

    // MARK: - 2. ScanDiagnosticExporter Redaction Guarantee

    func testScanDiagnosticExporter_containsValidRedactedJsonWithZeroPII() throws {
        let secretSubject = "QuantumCryptographyAlgorithms"
        let secretTeacher = "Dr.SecretFacultyName"
        let secretRoom = "SecretBunkerRoom404"

        let draft = ImportedSlotDraft(
            draftId: "slot_1",
            subjectDraftId: "subj_1",
            subjectName: secretSubject,
            componentType: .lecture,
            rawComponentType: "L",
            units: 1,
            hasExplicitUnitsOverride: false,
            dayOfWeek: 1,
            startTimeMinutes: 540,
            endTimeMinutes: 600,
            roomNumber: secretRoom,
            section: "SEC-A",
            batch: "A1",
            instructor: secretTeacher,
            confidence: .amber,
            flags: Set([ScanFlag.aiVisionParsed]),
            provenance: nil,
            isDuplicateOfExisting: false,
            isDuplicateInDraft: false,
            overlapWarning: nil,
            warningMessage: "Warning mentioning \(secretSubject)",
            isIncluded: true
        )

        let col = ColumnModel(
            index: 1,
            kind: .slot,
            startTime: "09:00",
            endTime: "10:00",
            startTimeMinutes: KotlinInt(int: 540),
            endTimeMinutes: KotlinInt(int: 600),
            x0: 100,
            x1: 200,
            headerText: "SECRET_HEADER_TIME_TEXT",
            warnings: []
        )

        let jsonString = ScanDiagnosticExporter.shared.exportJson(
            columns: [col],
            slots: [draft],
            subjectCount: 1,
            structuredWarnings: [],
            headerWarnings: [],
            isOfflinePdf: true,
            hasHeaderGapWarning: false
        )

        // Verify valid JSON structure
        let data = try XCTUnwrap(jsonString.data(using: .utf8))
        let object = try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        XCTAssertEqual(object["redacted"] as? Bool, true)
        XCTAssertEqual(object["sourceMode"] as? String, "offline_pdf")

        // Verify zero unredacted subject/teacher/room/header strings
        XCTAssertFalse(jsonString.contains(secretSubject))
        XCTAssertFalse(jsonString.contains(secretTeacher))
        XCTAssertFalse(jsonString.contains(secretRoom))
        XCTAssertFalse(jsonString.contains("SECRET_HEADER_TIME_TEXT"))
        XCTAssertFalse(jsonString.contains("SEC-A"))
    }

    // MARK: - 3. IOSScannerClient Request Guardrails & AiTimetableValidator

    func testIOSScannerClient_byokHeaderOnlyAndPdfRejected() throws {
        // Minimal valid 1x1 PNG bytes
        let pngBase64 = makeMinimalPngBase64()
        let validImage = IOSFullImageInput(mimeType: "image/png", base64Data: pngBase64)

        let client = IOSScannerClient(
            byokKeyStore: InMemoryByokKeyStore(initialKey: "AIzaSecretTestKey123"),
            installIdProvider: { "inst_test_01" }
        )

        let geminiReq = try client.buildGeminiDirectRequest(
            images: [validImage],
            hint: "CS Sem 4",
            apiKey: "AIzaSecretTestKey123",
            model: IOSScannerClient.defaultPrimaryModel
        )

        // Key MUST be in x-goog-api-key header, NEVER in URL query string.
        XCTAssertEqual(geminiReq.value(forHTTPHeaderField: "x-goog-api-key"), "AIzaSecretTestKey123")
        XCTAssertFalse(geminiReq.url?.absoluteString.contains("AIzaSecretTestKey123") ?? true)
        XCTAssertNil(geminiReq.url?.query)

        // Worker v2 request checks
        let workerReq = try client.buildWorkerV2Request(images: [validImage])
        XCTAssertEqual(workerReq.url?.absoluteString, IOSScannerClient.defaultWorkerURL)
        XCTAssertEqual(workerReq.value(forHTTPHeaderField: "X-BunkMath-Client"), "bunkmath-ios")
        XCTAssertEqual(workerReq.value(forHTTPHeaderField: "X-BunkMath-Install-Id"), "inst_test_01")

        // Reject > 2 images
        XCTAssertThrowsError(
            try client.buildWorkerV2Request(images: [validImage, validImage, validImage])
        )

        // Reject raw PDF bytes even if declared as image/png
        let fakePdfBase64 = Data("%PDF-1.7 fake".utf8).base64EncodedString()
        XCTAssertThrowsError(
            try client.buildWorkerV2Request(images: [IOSFullImageInput(mimeType: "image/png", base64Data: fakePdfBase64)])
        )
        XCTAssertThrowsError(
            try client.buildWorkerV2Request(images: [IOSFullImageInput(mimeType: "application/pdf", base64Data: fakePdfBase64)])
        )
    }

    func testIOSScannerClient_validatesWorkerV2ResponseThroughAiTimetableValidator() throws {
        let json = """
        {
          "ok": true,
          "data": {
            "title": "Sem 4",
            "columns": [
              {"startMinutes": 540, "endMinutes": 600, "isLunch": false},
              {"startMinutes": 600, "endMinutes": 660, "isLunch": false}
            ],
            "subjects": [
              {"code": "CS201", "name": "Data Structures", "shortName": "DS"}
            ],
            "faculty": [
              {"key": "AK", "fullName": "Dr. A. Kumar"}
            ],
            "slots": [
              {
                "dayOfWeek": 1,
                "startMinutes": 540,
                "endMinutes": 600,
                "subjectName": "Data Structures",
                "subjectCode": "CS201",
                "componentType": "LAB",
                "room": "Room: Lab 3",
                "instructor": "AK",
                "batch": "B1",
                "rawText": "CS201 Lab",
                "confidenceHint": "HIGH"
              },
              {
                "dayOfWeek": 1,
                "startMinutes": 600,
                "endMinutes": 660,
                "subjectName": "Data Structures",
                "subjectCode": "CS201",
                "componentType": "LAB",
                "room": "Lab 3",
                "instructor": "AK",
                "batch": "B1",
                "rawText": "CS201 Lab",
                "confidenceHint": "HIGH"
              },
              {
                "dayOfWeek": 1,
                "startMinutes": 720,
                "endMinutes": 780,
                "subjectName": "Lunch Break",
                "componentType": "LECTURE",
                "rawText": "LUNCH"
              }
            ]
          },
          "meta": {
            "requestId": "req_123",
            "provider": "gemini-worker",
            "model": "gemini-3.8-flash",
            "degraded": false,
            "latencyMs": 450,
            "cached": true,
            "schemaVersion": 2
          }
        }
        """

        let outcome = IOSScannerClient.parseWorkerV2Response(
            statusCode: 200,
            data: Data(json.utf8),
            defaultLabUnits: 1
        )

        guard case .success(let scanResult, let meta) = outcome else {
            return XCTFail("Expected success outcome, got \(outcome)")
        }

        XCTAssertEqual(meta.provider, "gemini-worker")
        XCTAssertTrue(meta.cached)
        // Lunch should be dropped; consecutive identical lab hours should merge to 1 slot.
        XCTAssertEqual(scanResult.slots.count, 1)
        let mergedSlot = try XCTUnwrap(scanResult.slots.first)
        XCTAssertEqual(mergedSlot.startTime, "09:00")
        XCTAssertEqual(mergedSlot.endTime, "11:00")
        XCTAssertEqual(mergedSlot.room, "Lab 3")
        XCTAssertEqual(mergedSlot.instructor, "Dr. A. Kumar")
        // Non-negotiable safety invariant: AI Vision NEVER emits GREEN.
        XCTAssertNotEqual(mergedSlot.confidence, Confidence.green)
        XCTAssertEqual(mergedSlot.confidence, Confidence.amber)
        XCTAssertTrue(mergedSlot.flags.contains(ScanFlag.aiVisionParsed))
    }

    // MARK: - 4. Notification Planner & Interactive Action Handling

    func testNotificationPlanner_respectsSemesterHolidaysAnd64Cap() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(identifier: "UTC"))

        // Monday 2026-12-21 08:00 UTC
        let now = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 12, day: 21, hour: 8, minute: 0)))
        let todayEpoch = BunkMathDate.epochDay(from: now, calendar: calendar)

        let semester = IOSSemester(
            id: "sem_1",
            name: "Winter 2026",
            startDateEpochDay: todayEpoch,
            endDateEpochDay: todayEpoch + 4, // Only 5 days left in semester
            isActive: true
        )
        let subject = IOSSubject(id: "sub_1", semesterId: semester.id, name: "OS", colorArgb: 0xFF38BDF8)

        // Holiday on day +1 (Tuesday)
        let holiday = IOSHoliday(
            id: "hol_1",
            semesterId: semester.id,
            startDateEpochDay: todayEpoch + 1,
            endDateEpochDay: todayEpoch + 1,
            label: "Festival"
        )

        // 20 daily slots across Mon–Fri so without capping we'd exceed 64
        var slots: [IOSTimetableSlot] = []
        for day in 1...5 {
            for hourOffset in 0..<20 {
                let startMin = 9 * 60 + hourOffset * 30
                slots.append(
                    IOSTimetableSlot(
                        id: "slot_d\(day)_h\(hourOffset)",
                        subjectId: subject.id,
                        componentType: .lecture,
                        units: 1,
                        dayOfWeek: day,
                        startTimeMinutes: startMin,
                        endTimeMinutes: startMin + 25,
                        effectiveFromEpochDay: todayEpoch
                    )
                )
            }
        }

        let planned = NotificationSchedulePlanner.plan(
            semester: semester,
            subjects: [subject],
            slots: slots,
            holidays: [holiday],
            now: now,
            calendar: calendar,
            horizonDays: 7
        )

        // Hard iOS 64-notification cap
        XCTAssertEqual(planned.count, 64)
        // None on holiday (todayEpoch + 1)
        XCTAssertFalse(planned.contains { $0.epochDay == todayEpoch + 1 })
        // None outside semester bounds
        XCTAssertTrue(planned.allSatisfy { semester.containsEpochDay($0.epochDay) })
        // All strictly in the future
        XCTAssertTrue(planned.allSatisfy { $0.fireDate > now })
    }

    func testNotificationActionHandler_marksExactSlotAndPostsRetryOnFailure() throws {
        let db = try BunkMathDatabase.inMemory()
        let repo = BunkMathRepository(database: db)

        let semester = IOSSemester(
            id: "sem_1",
            name: "Spring",
            startDateEpochDay: 20_000,
            endDateEpochDay: 20_120,
            isActive: true
        )
        let subject = IOSSubject(id: "sub_1", semesterId: semester.id, name: "Networks", colorArgb: 0xFF6366F1)
        let slot = IOSTimetableSlot(
            id: "slot_net_mon",
            subjectId: subject.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 540,
            endTimeMinutes: 600,
            effectiveFromEpochDay: 20_000
        )
        try repo.upsertSemester(semester)
        try repo.upsertSubject(subject)
        try repo.upsertSlot(slot)

        final class RetryBox: @unchecked Sendable {
            var posted: [(String, String)] = []
        }
        let retryBox = RetryBox()
        let manager = IOSNotificationManager(
            repository: repo,
            retryPoster: { title, body, _ in
                retryBox.posted.append((title, body))
            }
        )

        let payload: [AnyHashable: Any] = [
            IOSNotificationManager.userInfoSlotId: slot.id,
            IOSNotificationManager.userInfoSubjectId: subject.id,
            IOSNotificationManager.userInfoSubjectName: subject.name,
            IOSNotificationManager.userInfoComponentType: IOSComponentType.lecture.rawValue,
            IOSNotificationManager.userInfoUnits: 1,
            IOSNotificationManager.userInfoEpochDay: NSNumber(value: Int64(20_005)),
        ]

        // MARK_PRESENT
        let presentOutcome = manager.handleAction(
            actionIdentifier: IOSNotificationManager.actionMarkPresent,
            userInfo: payload
        )
        XCTAssertEqual(presentOutcome, .saved(.present, slotId: slot.id, epochDay: 20_005))
        let savedRecord = try XCTUnwrap(try repo.getRecord(slotId: slot.id, dateEpochDay: 20_005))
        XCTAssertEqual(savedRecord.status, .present)

        // MARK_CANCELLED overwrites cleanly
        let cancelOutcome = manager.handleAction(
            actionIdentifier: IOSNotificationManager.actionMarkCancelled,
            userInfo: payload
        )
        XCTAssertEqual(cancelOutcome, .saved(.cancelled, slotId: slot.id, epochDay: 20_005))
        XCTAssertEqual(try repo.getRecord(slotId: slot.id, dateEpochDay: 20_005)?.status, .cancelled)
        XCTAssertTrue(retryBox.posted.isEmpty)

        // Corrupted payload triggers retry notification
        let failOutcome = manager.handleAction(
            actionIdentifier: IOSNotificationManager.actionMarkAbsent,
            userInfo: [IOSNotificationManager.userInfoSubjectName: "Networks"]
        )
        if case .failed = failOutcome {
            XCTAssertEqual(retryBox.posted.count, 1)
            XCTAssertEqual(retryBox.posted[0].1, "Couldn't save — open BunkMath to mark")
        } else {
            XCTFail("Expected failure outcome on missing payload fields")
        }
    }

    // MARK: - Helpers

    private func makeMinimalPngBase64() -> String {
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: 2, height: 2))
        let img = renderer.image { ctx in
            UIColor.white.setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: 2, height: 2))
        }
        return img.pngData()?.base64EncodedString() ?? ""
    }
}
