import Foundation
import XCTest
@testable import BunkMath

private final class FailingPreferencesStore: BackupPreferencesStoring {
    struct SimulatedError: Error, LocalizedError {
        let errorDescription: String? = "Simulated preferences write failure"
    }

    var stored: BackupPreferences
    var shouldFailRestore: Bool

    init(stored: BackupPreferences = BackupPreferences(), shouldFailRestore: Bool = false) {
        self.stored = stored
        self.shouldFailRestore = shouldFailRestore
    }

    func snapshot() -> BackupPreferences { stored }

    func restore(_ preferences: BackupPreferences) throws {
        if shouldFailRestore {
            throw SimulatedError()
        }
        stored = preferences
    }
}

final class BunkMathBackupCodecTests: XCTestCase {
    private var db: BunkMathDatabase!
    private var repo: BunkMathRepository!
    private var defaultsSuiteName: String!
    private var defaults: UserDefaults!
    private var prefsStore: IOSPreferencesStore!
    private var tempDir: URL!
    private var safetyURL: URL!
    private var safetyStore: AppSupportSafetySnapshotStore!
    private var manager: IOSBackupManager!

    override func setUpWithError() throws {
        try super.setUpWithError()
        db = try BunkMathDatabase.inMemory()
        repo = BunkMathRepository(database: db)
        defaultsSuiteName = "io.github.ksvxydv.bunkmath.backup.tests.\(UUID().uuidString)"
        defaults = try XCTUnwrap(UserDefaults(suiteName: defaultsSuiteName))
        prefsStore = IOSPreferencesStore(defaults: defaults)
        tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("BunkMathBackupTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        safetyURL = tempDir.appendingPathComponent("last_restore_safety.json")
        safetyStore = try AppSupportSafetySnapshotStore(fileURL: safetyURL)
        manager = IOSBackupManager(
            database: db,
            preferencesStore: prefsStore,
            safetySnapshotStore: safetyStore
        )
    }

    override func tearDownWithError() throws {
        manager = nil
        safetyStore = nil
        if let tempDir {
            try? FileManager.default.removeItem(at: tempDir)
        }
        if let defaultsSuiteName {
            defaults?.removePersistentDomain(forName: defaultsSuiteName)
        }
        defaults = nil
        prefsStore = nil
        repo = nil
        db = nil
        try super.tearDownWithError()
    }

    // MARK: - Android v1 Fixture

    /// Exact Android `BunkMathBackupCodec.kt` `schemaVersion = 1` wire format with both populated
    /// and omitted/null optional fields.
    private let androidFixtureJSON = """
    {
      "schemaVersion": 1,
      "exportedAtMillis": 1766400000000,
      "semesters": [
        {
          "id": "sem-android-1",
          "name": "Autumn 2026",
          "startDateEpochDay": 20697,
          "endDateEpochDay": 20810,
          "defaultTargetPercent": 75,
          "excusedPolicy": "COUNT_AS_PRESENT",
          "isActive": true,
          "updatedAt": 1766399000000
        }
      ],
      "subjects": [
        {
          "id": "sub-os",
          "semesterId": "sem-android-1",
          "name": "Operating Systems",
          "code": "CS301",
          "colorArgb": 4281236786,
          "targetPercentOverride": 80,
          "instructorName": "Dr. Rao",
          "meetingUrl": null,
          "isArchived": false,
          "updatedAt": 1766399100000
        },
        {
          "id": "sub-cn",
          "semesterId": "sem-android-1",
          "name": "Computer Networks",
          "colorArgb": 4280391411,
          "isArchived": false,
          "updatedAt": 1766399100001
        }
      ],
      "baselines": [
        {
          "subjectId": "sub-os",
          "componentType": "LECTURE",
          "attendedUnits": 12,
          "totalUnits": 15,
          "updatedAt": 1766399200000
        }
      ],
      "timetableSlots": [
        {
          "id": "slot-os-1",
          "subjectId": "sub-os",
          "componentType": "LAB",
          "units": 2,
          "dayOfWeek": 1,
          "startTimeMinutes": 540,
          "endTimeMinutes": 660,
          "roomNumber": "LAB-3",
          "effectiveFromEpochDay": 20697,
          "effectiveToEpochDay": null,
          "updatedAt": 1766399300000
        }
      ],
      "attendanceRecords": [
        {
          "id": "rec-1",
          "subjectId": "sub-os",
          "componentType": "LAB",
          "slotId": "slot-os-1",
          "dateEpochDay": 20704,
          "status": "PRESENT",
          "unitsSnapshot": 2,
          "note": "Lab 1",
          "updatedAt": 1766399400000
        },
        {
          "id": "rec-2",
          "subjectId": "sub-cn",
          "componentType": "LECTURE",
          "dateEpochDay": 20705,
          "status": "EXCUSED",
          "unitsSnapshot": 1,
          "updatedAt": 1766399500000
        }
      ],
      "holidays": [
        {
          "id": "hol-1",
          "semesterId": "sem-android-1",
          "startDateEpochDay": 20720,
          "endDateEpochDay": 20722,
          "label": "Autumn Break",
          "updatedAt": 1766399600000
        }
      ],
      "preferences": {
        "remindersEnabled": false,
        "exactAlarmEnabled": true,
        "themeMode": "LIGHT",
        "favoriteSubjectIds": ["sub-os", "sub-cn"],
        "defaultLabUnits": 2
      }
    }
    """

    private func seedCurrentState() throws {
        let sem = IOSSemester(
            id: "sem-ios-current",
            name: "Current iOS Term",
            startDateEpochDay: 20600,
            endDateEpochDay: 20750,
            defaultTargetPercent: 85,
            excusedPolicy: .exclude,
            isActive: true,
            updatedAt: 100
        )
        try repo.upsertSemester(sem)
        let sub = IOSSubject(
            id: "sub-ios",
            semesterId: sem.id,
            name: "Compilers",
            code: "CS401",
            colorArgb: 0xFF1976D2,
            updatedAt: 101
        )
        try repo.upsertSubject(sub)
        prefsStore.remindersEnabled = true
        prefsStore.exactAlarmEnabled = false
        prefsStore.themeMode = .dark
        prefsStore.favoriteSubjectIds = ["sub-ios"]
        prefsStore.defaultLabWeight = 1
    }

    // MARK: - Tests

    func testDecodeAndroidFixtureAndPopulatesSQLiteAccurately() throws {
        let summary = try manager.importJson(androidFixtureJSON)
        XCTAssertNil(summary.preferencesRestoreWarning)
        XCTAssertEqual(summary.schemaVersion, 1)
        XCTAssertEqual(summary.semesterCount, 1)
        XCTAssertEqual(summary.subjectCount, 2)
        XCTAssertEqual(summary.baselineCount, 1)
        XCTAssertEqual(summary.timetableSlotCount, 1)
        XCTAssertEqual(summary.attendanceRecordCount, 2)
        XCTAssertEqual(summary.holidayCount, 1)

        let semester = try XCTUnwrap(repo.getActiveSemester())
        XCTAssertEqual(semester.id, "sem-android-1")
        XCTAssertEqual(semester.excusedPolicy, .countAsPresent)

        let cn = try XCTUnwrap(repo.getSubjectById("sub-cn"))
        XCTAssertNil(cn.code)
        XCTAssertNil(cn.targetPercentOverride)
        XCTAssertNil(cn.instructorName)
        XCTAssertNil(cn.meetingUrl)

        let extraRecord = try XCTUnwrap(repo.getRecords(subjectId: "sub-cn").first)
        XCTAssertNil(extraRecord.slotId)
        XCTAssertNil(extraRecord.note)
        XCTAssertEqual(extraRecord.status, .excused)

        XCTAssertEqual(prefsStore.remindersEnabled, false)
        XCTAssertEqual(prefsStore.exactAlarmEnabled, true)
        XCTAssertEqual(prefsStore.themeMode, .light)
        XCTAssertEqual(prefsStore.favoriteSubjectIds, Set(["sub-os", "sub-cn"]))
        XCTAssertEqual(prefsStore.defaultLabWeight, 2)
    }

    func testRestoreRejectsOutOfRangeUnitsBeforeChangingState() throws {
        try seedCurrentState()
        let originalPreferences = prefsStore.snapshot()
        let overLimit = String(Int64(Int32.max) + 1)
        let invalidBackups = [
            androidFixtureJSON.replacingOccurrences(of: #""totalUnits": 15"#, with: #""totalUnits": \#(overLimit)"#),
            androidFixtureJSON
                .replacingOccurrences(of: #""attendedUnits": 12"#, with: #""attendedUnits": \#(overLimit)"#)
                .replacingOccurrences(of: #""totalUnits": 15"#, with: #""totalUnits": \#(overLimit)"#),
            androidFixtureJSON.replacingOccurrences(of: #""units": 2"#, with: #""units": \#(overLimit)"#),
            androidFixtureJSON.replacingOccurrences(of: #""unitsSnapshot": 2"#, with: #""unitsSnapshot": \#(overLimit)"#),
        ]
        for backup in invalidBackups {
            XCTAssertThrowsError(try manager.inspectJson(backup))
            XCTAssertThrowsError(try manager.importJson(backup))
            XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-ios-current")
            XCTAssertEqual(prefsStore.snapshot(), originalPreferences)
            XCTAssertFalse(manager.hasSafetyBackup())
        }
    }

    func testDecodeAcceptsInt32MaximumUnits() throws {
        let limit = Int32.max
        let backup = androidFixtureJSON
            .replacingOccurrences(of: #""attendedUnits": 12"#, with: #""attendedUnits": \#(limit)"#)
            .replacingOccurrences(of: #""totalUnits": 15"#, with: #""totalUnits": \#(limit)"#)
            .replacingOccurrences(of: #""units": 2"#, with: #""units": \#(limit)"#)
            .replacingOccurrences(of: #""unitsSnapshot": 2"#, with: #""unitsSnapshot": \#(limit)"#)
        let validated = try BunkMathBackupCodec.decodeAndValidate(backup)
        XCTAssertEqual(validated.baselines.first?.attendedUnits, Int(limit))
        XCTAssertEqual(validated.baselines.first?.totalUnits, Int(limit))
        XCTAssertEqual(validated.timetableSlots.first?.units, Int(limit))
        XCTAssertEqual(validated.attendanceRecords.first?.unitsSnapshot, Int(limit))
    }

    @MainActor
    func testStoreCanRestoreOverLegacyOutOfRangeRows() throws {
        try manager.importJson(androidFixtureJSON)
        let overLimit = SQLiteValue.integer(Int64(Int32.max) + 1)
        try db.inTransaction { conn in
            try conn.execute("UPDATE subject_baselines SET totalUnits = ?", bindings: [overLimit])
            try conn.execute("UPDATE timetable_slots SET units = ?", bindings: [overLimit])
            try conn.execute("UPDATE attendance_records SET unitsSnapshot = ?", bindings: [overLimit])
        }

        let store = BunkMathStore(repository: repo, preferencesStore: prefsStore, backupManager: manager)
        XCTAssertTrue(store.requiresBackupRecovery)
        XCTAssertThrowsError(try repo.getAllBaselines())
        XCTAssertThrowsError(try repo.getAllSlots())
        XCTAssertThrowsError(try repo.getAllRecords())

        try store.importBackupJson(androidFixtureJSON)

        XCTAssertFalse(store.requiresBackupRecovery)
        XCTAssertEqual(store.baselines.first?.totalUnits, 15)
        XCTAssertEqual(store.activeSlots.first?.units, 2)
        XCTAssertEqual(store.records.count, 2)
        XCTAssertTrue(manager.hasSafetyBackup())
    }

    func testDecodeWithLeadingUTF8BOMSucceeds() throws {
        let withBOM = "\u{FEFF}" + androidFixtureJSON
        let validated = try BunkMathBackupCodec.decodeAndValidate(withBOM)
        XCTAssertEqual(validated.summary.semesterCount, 1)
        XCTAssertEqual(validated.summary.subjectCount, 2)
        XCTAssertEqual(validated.summary.attendanceRecordCount, 2)
    }

    func testRoundTripEncodeDecodeRestoreReExportMatchesIdentically() throws {
        _ = try manager.importJson(androidFixtureJSON)
        let export1 = try manager.exportJson()

        // Restore into a fresh DB + preferences store.
        let secondDB = try BunkMathDatabase.inMemory()
        let secondSuite = "io.github.ksvxydv.bunkmath.backup.rt.\(UUID().uuidString)"
        let secondDefaults = try XCTUnwrap(UserDefaults(suiteName: secondSuite))
        defer { secondDefaults.removePersistentDomain(forName: secondSuite) }
        let secondPrefs = IOSPreferencesStore(defaults: secondDefaults)
        let secondSafety = try AppSupportSafetySnapshotStore(
            fileURL: tempDir.appendingPathComponent("rt_safety.json")
        )
        let fixedTimestamp = export1.summary.exportedAtMillis
        let secondManager = IOSBackupManager(
            database: secondDB,
            preferencesStore: secondPrefs,
            safetySnapshotStore: secondSafety,
            clock: ConstantClock(fixedTimestamp)
        )

        let restoredSummary = try secondManager.importJson(export1.json)
        XCTAssertEqual(restoredSummary.subjectCount, export1.summary.subjectCount)
        XCTAssertEqual(restoredSummary.attendanceRecordCount, export1.summary.attendanceRecordCount)

        let export2 = try secondManager.exportJson()
        XCTAssertEqual(export2.json, export1.json)

        // Verify atomic file export & import round-trip.
        let fileURL = tempDir.appendingPathComponent("backup.json")
        let fileExport = try secondManager.exportToFile(at: fileURL)
        XCTAssertEqual(fileExport.json, export1.json)
        XCTAssertEqual(try manager.inspectJson(String(contentsOf: fileURL, encoding: .utf8)), export1.summary)
    }

    func testMalformedOrUnsupportedVersionFailsWithoutMutatingState() throws {
        try seedCurrentState()
        let beforePrefs = prefsStore.currentPreferences()

        let invalidPayloads: [String] = [
            "",
            "not json {{{",
            "[]",
            "{\"exportedAtMillis\": 1}",
            "{\"schemaVersion\": \"1\", \"exportedAtMillis\": 1}",
            "{\"schemaVersion\": true, \"exportedAtMillis\": 1}",
            androidFixtureJSON.replacingOccurrences(of: "\"schemaVersion\": 1", with: "\"schemaVersion\": 2"),
            androidFixtureJSON.replacingOccurrences(of: "\"isActive\": true", with: "\"isActive\": false"),
            androidFixtureJSON.replacingOccurrences(of: "\"status\": \"PRESENT\"", with: "\"status\": \"UNKNOWN\""),
            androidFixtureJSON.replacingOccurrences(of: "\"defaultLabUnits\": 2", with: "\"defaultLabUnits\": 5"),
            androidFixtureJSON.replacingOccurrences(of: "\"semesterId\": \"sem-android-1\"", with: "\"semesterId\": \"missing\""),
        ]

        for bad in invalidPayloads {
            XCTAssertThrowsError(try manager.importJson(bad), "Expected failure for payload: \(bad.prefix(80))")
        }

        // Database, preferences, and safety snapshot must be completely untouched.
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-ios-current")
        XCTAssertEqual(try repo.getSubjects(semesterId: "sem-ios-current").map(\.id), ["sub-ios"])
        XCTAssertEqual(prefsStore.currentPreferences(), beforePrefs)
        XCTAssertFalse(manager.hasSafetyBackup())
    }

    func testDBRestoreFailureLeavesPreferencesUntouched() throws {
        try seedCurrentState()
        let beforePrefs = prefsStore.currentPreferences()

        struct ForcedDBFailure: Error {}
        manager.beforeRestoreCommitHook = { throw ForcedDBFailure() }

        XCTAssertThrowsError(try manager.importJson(androidFixtureJSON))

        // DB rolled back completely AND preferences were never touched.
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-ios-current")
        XCTAssertEqual(try repo.getSubjects(semesterId: "sem-ios-current").map(\.id), ["sub-ios"])
        XCTAssertEqual(prefsStore.currentPreferences(), beforePrefs)
    }

    func testPreferenceFailureAfterCommitReportsPartialSuccessWarning() throws {
        try seedCurrentState()
        let failingPrefs = FailingPreferencesStore(
            stored: prefsStore.snapshot(),
            shouldFailRestore: true
        )
        let partialManager = IOSBackupManager(
            database: db,
            preferencesStore: failingPrefs,
            safetySnapshotStore: safetyStore
        )

        let summary = try partialManager.importJson(androidFixtureJSON)
        XCTAssertNotNil(summary.preferencesRestoreWarning)
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-android-1")
    }

    func testRestoreCreatesSafetySnapshotAndUndoLastRestoreRestoresPriorDBAndPrefs() throws {
        try seedCurrentState()
        let originalSemester = try XCTUnwrap(repo.getActiveSemester())
        let originalSubjects = try repo.getSubjects(semesterId: originalSemester.id)
        let originalPrefs = prefsStore.currentPreferences()

        XCTAssertFalse(manager.hasSafetyBackup())
        _ = try manager.importJson(androidFixtureJSON)

        // Safety snapshot exists at `last_restore_safety.json` and active state changed.
        XCTAssertTrue(manager.hasSafetyBackup())
        XCTAssertTrue(FileManager.default.fileExists(atPath: safetyURL.path))
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-android-1")
        XCTAssertEqual(prefsStore.themeMode, .light)

        // Undo restores original DB + prefs and clears the safety snapshot.
        let undoSummary = try manager.undoLastRestore()
        XCTAssertNil(undoSummary.preferencesRestoreWarning)
        XCTAssertFalse(manager.hasSafetyBackup())
        XCTAssertEqual(try repo.getActiveSemester()?.id, originalSemester.id)
        XCTAssertEqual(try repo.getSubjects(semesterId: originalSemester.id).map(\.id), originalSubjects.map(\.id))
        XCTAssertEqual(prefsStore.remindersEnabled, originalPrefs.remindersEnabled)
        XCTAssertEqual(prefsStore.exactAlarmEnabled, originalPrefs.exactAlarmEnabled)
        XCTAssertEqual(prefsStore.themeMode, originalPrefs.themeMode)
        XCTAssertEqual(prefsStore.favoriteSubjectIds, originalPrefs.favoriteSubjectIds)
        XCTAssertEqual(prefsStore.defaultLabWeight, originalPrefs.defaultLabUnits)

        // Calling undo again with no snapshot throws cleanly.
        XCTAssertThrowsError(try manager.undoLastRestore())
    }
}

private struct ConstantClock: EpochClock {
    let value: Int64
    init(_ value: Int64) { self.value = value }
    func nowMillis() -> Int64 { value }
}
