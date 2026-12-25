import Foundation
import SQLite3

/// Errors raised by `BunkMathDatabase`.
nonisolated enum BunkMathDatabaseError: Error, LocalizedError, Equatable {
    case openFailed(code: Int32, message: String)
    case prepareFailed(code: Int32, message: String, sql: String)
    case stepFailed(code: Int32, message: String, sql: String)
    case bindFailed(code: Int32, message: String, index: Int32)
    case transactionFailed(code: Int32, message: String)
    case invalidColumnType(column: Int32)

    var errorDescription: String? {
        switch self {
        case .openFailed(let code, let message):
            "SQLite open failed (\(code)): \(message)"
        case .prepareFailed(let code, let message, let sql):
            "SQLite prepare failed (\(code)): \(message) [SQL: \(sql)]"
        case .stepFailed(let code, let message, let sql):
            "SQLite step failed (\(code)): \(message) [SQL: \(sql)]"
        case .bindFailed(let code, let message, let index):
            "SQLite bind failed (\(code)) at index \(index): \(message)"
        case .transactionFailed(let code, let message):
            "SQLite transaction failed (\(code)): \(message)"
        case .invalidColumnType(let column):
            "Unexpected NULL/invalid SQLite column at index \(column)"
        }
    }
}

/// Bound parameter type for parameterized SQLite statements.
nonisolated enum SQLiteValue: Sendable {
    case text(String)
    case integer(Int64)
    case double(Double)
    case null

    static func optionalText(_ value: String?) -> SQLiteValue {
        value.map(SQLiteValue.text) ?? .null
    }

    static func optionalInt(_ value: Int?) -> SQLiteValue {
        value.map { SQLiteValue.integer(Int64($0)) } ?? .null
    }

    static func optionalInt64(_ value: Int64?) -> SQLiteValue {
        value.map(SQLiteValue.integer) ?? .null
    }

    static func bool(_ value: Bool) -> SQLiteValue {
        .integer(value ? 1 : 0)
    }
}

/// Lightweight wrapper over a prepared `sqlite3_stmt` for type-safe row reading inside queries.
nonisolated struct SQLiteRow {
    fileprivate let statement: OpaquePointer

    func text(at index: Int32) throws -> String {
        guard let cString = sqlite3_column_text(statement, index) else {
            throw BunkMathDatabaseError.invalidColumnType(column: index)
        }
        return String(cString: cString)
    }

    func optionalText(at index: Int32) -> String? {
        guard sqlite3_column_type(statement, index) != SQLITE_NULL,
              let cString = sqlite3_column_text(statement, index) else {
            return nil
        }
        return String(cString: cString)
    }

    func int64(at index: Int32) -> Int64 {
        sqlite3_column_int64(statement, index)
    }

    func optionalInt64(at index: Int32) -> Int64? {
        guard sqlite3_column_type(statement, index) != SQLITE_NULL else {
            return nil
        }
        return sqlite3_column_int64(statement, index)
    }

    func int(at index: Int32) -> Int {
        Int(sqlite3_column_int64(statement, index))
    }

    func optionalInt(at index: Int32) -> Int? {
        guard sqlite3_column_type(statement, index) != SQLITE_NULL else {
            return nil
        }
        return Int(sqlite3_column_int64(statement, index))
    }

    func bool(at index: Int32) -> Bool {
        sqlite3_column_int64(statement, index) != 0
    }
}

/// Connection-scoped execution handle passed to `BunkMathDatabase.inTransaction` and `perform`.
/// All calls on `SQLiteConnection` execute on the owning `BunkMathDatabase` serial queue.
nonisolated final class SQLiteConnection {
    private let handle: OpaquePointer
    private static let sqliteTransient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

    fileprivate init(handle: OpaquePointer) {
        self.handle = handle
    }

    /// Executes a non-query statement and returns the number of affected rows.
    @discardableResult
    func execute(_ sql: String, bindings: [SQLiteValue] = []) throws -> Int {
        let statement = try prepare(sql)
        defer { sqlite3_finalize(statement) }
        try bind(bindings, to: statement)

        let rc = sqlite3_step(statement)
        guard rc == SQLITE_DONE || rc == SQLITE_ROW else {
            throw BunkMathDatabaseError.stepFailed(code: rc, message: lastErrorMessage(), sql: sql)
        }
        return Int(sqlite3_changes(handle))
    }

    /// Executes a multi-statement SQL script (e.g. schema creation).
    func executeScript(_ sql: String) throws {
        var errorMessage: UnsafeMutablePointer<CChar>?
        let rc = sqlite3_exec(handle, sql, nil, nil, &errorMessage)
        guard rc == SQLITE_OK else {
            let message = errorMessage.map { String(cString: $0) } ?? lastErrorMessage()
            if let errorMessage {
                sqlite3_free(errorMessage)
            }
            throw BunkMathDatabaseError.stepFailed(code: rc, message: message, sql: sql)
        }
    }

    /// Executes a query statement and maps every row via `mapper`.
    func query<T>(
        _ sql: String,
        bindings: [SQLiteValue] = [],
        mapper: (SQLiteRow) throws -> T
    ) throws -> [T] {
        let statement = try prepare(sql)
        defer { sqlite3_finalize(statement) }
        try bind(bindings, to: statement)

        var results: [T] = []
        let row = SQLiteRow(statement: statement)
        while true {
            let rc = sqlite3_step(statement)
            if rc == SQLITE_ROW {
                results.append(try mapper(row))
            } else if rc == SQLITE_DONE {
                break
            } else {
                throw BunkMathDatabaseError.stepFailed(code: rc, message: lastErrorMessage(), sql: sql)
            }
        }
        return results
    }

    /// Executes a query returning at most one row.
    func queryOne<T>(
        _ sql: String,
        bindings: [SQLiteValue] = [],
        mapper: (SQLiteRow) throws -> T
    ) throws -> T? {
        try query(sql, bindings: bindings, mapper: mapper).first
    }

    /// Executes a scalar `Int64` query (e.g. `COUNT(*)`, `PRAGMA user_version`).
    func queryInt64(_ sql: String, bindings: [SQLiteValue] = []) throws -> Int64 {
        try queryOne(sql, bindings: bindings) { $0.int64(at: 0) } ?? 0
    }

    /// Executes a scalar `String` query (e.g. `PRAGMA journal_mode`).
    func queryString(_ sql: String, bindings: [SQLiteValue] = []) throws -> String? {
        try queryOne(sql, bindings: bindings) { $0.optionalText(at: 0) } ?? nil
    }

    private func prepare(_ sql: String) throws -> OpaquePointer {
        var statement: OpaquePointer?
        let rc = sqlite3_prepare_v2(handle, sql, -1, &statement, nil)
        guard rc == SQLITE_OK, let statement else {
            throw BunkMathDatabaseError.prepareFailed(code: rc, message: lastErrorMessage(), sql: sql)
        }
        return statement
    }

    private func bind(_ values: [SQLiteValue], to statement: OpaquePointer) throws {
        for (offset, value) in values.enumerated() {
            let index = Int32(offset + 1)
            let rc: Int32
            switch value {
            case .text(let string):
                rc = sqlite3_bind_text(statement, index, string, -1, Self.sqliteTransient)
            case .integer(let integer):
                rc = sqlite3_bind_int64(statement, index, integer)
            case .double(let double):
                rc = sqlite3_bind_double(statement, index, double)
            case .null:
                rc = sqlite3_bind_null(statement, index)
            }
            guard rc == SQLITE_OK else {
                throw BunkMathDatabaseError.bindFailed(code: rc, message: lastErrorMessage(), index: index)
            }
        }
    }

    private func lastErrorMessage() -> String {
        sqlite3_errmsg(handle).map { String(cString: $0) } ?? "Unknown SQLite error"
    }
}

/// Thread-safe native SQLite3 database mirroring Android Room schema v1 exactly.
///
/// Uses a dedicated serial `DispatchQueue` to serialize all SQLite operations and enforce
/// atomic `BEGIN IMMEDIATE` / `COMMIT` / `ROLLBACK` transactions with `PRAGMA foreign_keys = ON`.
nonisolated final class BunkMathDatabase: @unchecked Sendable {
    static let schemaVersion: Int64 = 1
    static let defaultFilename = "bunkmath.sqlite"

    /// Location of the backing SQLite store.
    let location: String
    let isInMemory: Bool

    private let queue: DispatchQueue
    private let queueKey = DispatchSpecificKey<Void>()
    private var handle: OpaquePointer?
    private var connection: SQLiteConnection?
    private var transactionDepth = 0

    /// Returns the default Application Support URL (`.../Application Support/BunkMath/bunkmath.sqlite`).
    static func defaultDatabaseURL(fileManager: FileManager = .default) throws -> URL {
        let appSupport = try fileManager.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        )
        let directory = appSupport.appendingPathComponent("BunkMath", isDirectory: true)
        try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory.appendingPathComponent(defaultFilename, isDirectory: false)
    }

    /// Creates an in-memory SQLite database (fast & isolated for `XCTest`s).
    static func inMemory() throws -> BunkMathDatabase {
        try BunkMathDatabase(path: ":memory:", isInMemory: true)
    }

    /// Opens or creates the SQLite database at `url` (defaulting to Application Support).
    convenience init(url: URL? = nil) throws {
        let resolvedURL = try url ?? Self.defaultDatabaseURL()
        let parent = resolvedURL.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: parent, withIntermediateDirectories: true)
        try self.init(path: resolvedURL.path, isInMemory: false)
    }

    private init(path: String, isInMemory: Bool) throws {
        self.location = path
        self.isInMemory = isInMemory
        let queue = DispatchQueue(
            label: "io.github.ksvxydv.bunkmath.sqlite.\(UUID().uuidString)",
            qos: .userInitiated
        )
        queue.setSpecific(key: queueKey, value: ())
        self.queue = queue

        var dbHandle: OpaquePointer?
        let flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX
        let rc = sqlite3_open_v2(path, &dbHandle, flags, nil)
        guard rc == SQLITE_OK, let dbHandle else {
            let message = dbHandle.flatMap { sqlite3_errmsg($0).map { String(cString: $0) } }
                ?? "Failed to open SQLite database"
            if let dbHandle {
                sqlite3_close(dbHandle)
            }
            throw BunkMathDatabaseError.openFailed(code: rc, message: message)
        }

        self.handle = dbHandle
        let conn = SQLiteConnection(handle: dbHandle)
        self.connection = conn

        do {
            try queue.sync {
                sqlite3_busy_timeout(dbHandle, 5_000)
                try conn.execute("PRAGMA foreign_keys = ON;")
                if !isInMemory {
                    _ = try conn.queryString("PRAGMA journal_mode = WAL;")
                }
                try Self.migrateIfNeeded(conn)
            }
        } catch {
            sqlite3_close(dbHandle)
            self.handle = nil
            self.connection = nil
            throw error
        }
    }

    deinit {
        if let handle {
            sqlite3_close_v2(handle)
        }
    }

    /// Runs `body` synchronously on the database's serial queue. Re-entrant if already on the queue.
    func perform<T>(_ body: (SQLiteConnection) throws -> T) throws -> T {
        if DispatchQueue.getSpecific(key: queueKey) != nil {
            guard let connection else {
                throw BunkMathDatabaseError.openFailed(code: SQLITE_MISUSE, message: "Database is closed")
            }
            return try body(connection)
        }
        return try queue.sync {
            guard let connection else {
                throw BunkMathDatabaseError.openFailed(code: SQLITE_MISUSE, message: "Database is closed")
            }
            return try body(connection)
        }
    }

    /// Runs `body` atomically inside `BEGIN IMMEDIATE` / `COMMIT`, rolling back on any thrown error.
    /// Nested calls participate in the enclosing transaction using `SAVEPOINT`.
    @discardableResult
    func inTransaction<T>(_ body: (SQLiteConnection) throws -> T) throws -> T {
        try perform { conn in
            let isRoot = transactionDepth == 0
            let savepointName = "sp_\(transactionDepth)"

            do {
                if isRoot {
                    try conn.execute("BEGIN IMMEDIATE TRANSACTION;")
                } else {
                    try conn.execute("SAVEPOINT \(savepointName);")
                }
            } catch {
                throw BunkMathDatabaseError.transactionFailed(
                    code: SQLITE_ERROR,
                    message: error.localizedDescription
                )
            }

            transactionDepth += 1
            do {
                let value = try body(conn)
                transactionDepth -= 1
                if isRoot {
                    try conn.execute("COMMIT TRANSACTION;")
                } else {
                    try conn.execute("RELEASE SAVEPOINT \(savepointName);")
                }
                return value
            } catch {
                transactionDepth -= 1
                if isRoot {
                    _ = try? conn.execute("ROLLBACK TRANSACTION;")
                } else {
                    _ = try? conn.execute("ROLLBACK TO SAVEPOINT \(savepointName);")
                    _ = try? conn.execute("RELEASE SAVEPOINT \(savepointName);")
                }
                throw error
            }
        }
    }

    /// Mirrors `app/schemas/io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase/1.json` verbatim.
    private static func migrateIfNeeded(_ conn: SQLiteConnection) throws {
        let currentVersion = try conn.queryInt64("PRAGMA user_version;")
        if currentVersion >= schemaVersion {
            return
        }

        try conn.executeScript(Self.schemaV1SQL)
        try conn.execute("PRAGMA user_version = \(schemaVersion);")
    }

    static let schemaV1SQL = """
    CREATE TABLE IF NOT EXISTS `semesters` (
        `id` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `startDateEpochDay` INTEGER NOT NULL,
        `endDateEpochDay` INTEGER NOT NULL,
        `defaultTargetPercent` INTEGER NOT NULL,
        `excusedPolicy` TEXT NOT NULL,
        `isActive` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
    );

    CREATE TABLE IF NOT EXISTS `subjects` (
        `id` TEXT NOT NULL,
        `semesterId` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `code` TEXT,
        `colorArgb` INTEGER NOT NULL,
        `targetPercentOverride` INTEGER,
        `instructorName` TEXT,
        `meetingUrl` TEXT,
        `isArchived` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`id`),
        FOREIGN KEY(`semesterId`) REFERENCES `semesters`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    );
    CREATE INDEX IF NOT EXISTS `index_subjects_semesterId` ON `subjects` (`semesterId`);

    CREATE TABLE IF NOT EXISTS `subject_baselines` (
        `subjectId` TEXT NOT NULL,
        `componentType` TEXT NOT NULL,
        `attendedUnits` INTEGER NOT NULL,
        `totalUnits` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`subjectId`, `componentType`),
        FOREIGN KEY(`subjectId`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    );
    CREATE INDEX IF NOT EXISTS `index_subject_baselines_subjectId` ON `subject_baselines` (`subjectId`);

    CREATE TABLE IF NOT EXISTS `timetable_slots` (
        `id` TEXT NOT NULL,
        `subjectId` TEXT NOT NULL,
        `componentType` TEXT NOT NULL,
        `units` INTEGER NOT NULL,
        `dayOfWeek` INTEGER NOT NULL,
        `startTimeMinutes` INTEGER NOT NULL,
        `endTimeMinutes` INTEGER NOT NULL,
        `roomNumber` TEXT,
        `effectiveFromEpochDay` INTEGER NOT NULL,
        `effectiveToEpochDay` INTEGER,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`id`),
        FOREIGN KEY(`subjectId`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    );
    CREATE INDEX IF NOT EXISTS `index_timetable_slots_subjectId` ON `timetable_slots` (`subjectId`);
    CREATE INDEX IF NOT EXISTS `index_timetable_slots_dayOfWeek` ON `timetable_slots` (`dayOfWeek`);

    CREATE TABLE IF NOT EXISTS `attendance_records` (
        `id` TEXT NOT NULL,
        `subjectId` TEXT NOT NULL,
        `componentType` TEXT NOT NULL,
        `slotId` TEXT,
        `dateEpochDay` INTEGER NOT NULL,
        `status` TEXT NOT NULL,
        `unitsSnapshot` INTEGER NOT NULL,
        `note` TEXT,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`id`),
        FOREIGN KEY(`subjectId`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
        FOREIGN KEY(`slotId`) REFERENCES `timetable_slots`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
    );
    CREATE INDEX IF NOT EXISTS `index_attendance_records_subjectId` ON `attendance_records` (`subjectId`);
    CREATE INDEX IF NOT EXISTS `index_attendance_records_dateEpochDay` ON `attendance_records` (`dateEpochDay`);
    CREATE UNIQUE INDEX IF NOT EXISTS `index_attendance_records_slotId_dateEpochDay` ON `attendance_records` (`slotId`, `dateEpochDay`);

    CREATE TABLE IF NOT EXISTS `holidays` (
        `id` TEXT NOT NULL,
        `semesterId` TEXT NOT NULL,
        `startDateEpochDay` INTEGER NOT NULL,
        `endDateEpochDay` INTEGER NOT NULL,
        `label` TEXT NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        PRIMARY KEY(`id`),
        FOREIGN KEY(`semesterId`) REFERENCES `semesters`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    );
    CREATE INDEX IF NOT EXISTS `index_holidays_semesterId` ON `holidays` (`semesterId`);
    """
}
