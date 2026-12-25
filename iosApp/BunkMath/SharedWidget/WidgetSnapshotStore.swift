import Foundation
import WidgetKit

/// Storage abstraction allowing `BunkMathStore` and unit tests to inject isolated snapshot backends.
nonisolated protocol WidgetSnapshotStoring: Sendable {
    func save(_ snapshot: WidgetSnapshot)
    func load() -> WidgetSnapshot?
    func clear()
}

/// No-op snapshot store used by default in isolated in-memory stores / unrelated unit tests.
nonisolated struct NoopWidgetSnapshotStore: WidgetSnapshotStoring {
    init() {}
    func save(_ snapshot: WidgetSnapshot) {}
    func load() -> WidgetSnapshot? { nil }
    func clear() {}
}

/// Atomically persists and reads `WidgetSnapshot` JSON using the App Group container when
/// provisioned (`group.io.github.ksvxydv.bunkmath`), with an automatic fallback to the standard
/// Application Support container / `UserDefaults.standard` so unsigned Simulator builds work cleanly.
nonisolated final class WidgetSnapshotStore: WidgetSnapshotStoring, @unchecked Sendable {
    static let appGroupId = "group.io.github.ksvxydv.bunkmath"
    static let snapshotFileName = "widget_snapshot.json"
    static let userDefaultsKey = "bunkmath.widget.snapshot.v1"
    static let appearanceModeKey = "bunkmath.appearanceMode"

    static let shared = WidgetSnapshotStore()

    private let fileURLOverride: URL?
    private let userDefaults: UserDefaults
    private let appGroupDefaults: UserDefaults?
    private let fileManager: FileManager
    private let reloadHandler: @Sendable () -> Void
    private let lock = NSLock()

    private let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return encoder
    }()

    private let decoder = JSONDecoder()

    init(
        fileURL: URL? = nil,
        userDefaults: UserDefaults = .standard,
        appGroupDefaults: UserDefaults? = UserDefaults(suiteName: WidgetSnapshotStore.appGroupId),
        fileManager: FileManager = .default,
        reloadHandler: @escaping @Sendable () -> Void = {
            WidgetCenter.shared.reloadAllTimelines()
        }
    ) {
        self.fileURLOverride = fileURL
        self.userDefaults = userDefaults
        self.appGroupDefaults = appGroupDefaults
        self.fileManager = fileManager
        self.reloadHandler = reloadHandler
    }

    /// Persists the user-selected appearance mode (`"system"`, `"light"`, `"dark"`) to the
    /// App Group `UserDefaults` (with fallback) and optionally triggers `reloadAllTimelines()`.
    func saveAppearanceMode(_ rawValue: String, reload: Bool = true) {
        lock.lock()
        let normalized = rawValue.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let appGroupDefaults {
            appGroupDefaults.set(normalized, forKey: Self.appearanceModeKey)
        }
        userDefaults.set(normalized, forKey: Self.appearanceModeKey)
        lock.unlock()

        if reload {
            reloadHandler()
        }
    }

    /// Reads the persisted appearance mode from the App Group suite (falling back to standard defaults).
    func loadAppearanceMode() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return appGroupDefaults?.string(forKey: Self.appearanceModeKey)
            ?? userDefaults.string(forKey: Self.appearanceModeKey)
    }

    /// Convenience static loader matching the WidgetKit `TimelineProvider` contract.
    static func load() -> WidgetSnapshot? {
        shared.load()
    }

    /// Atomically writes `snapshot` as JSON and triggers a WidgetKit timeline reload.
    func save(_ snapshot: WidgetSnapshot) {
        lock.lock()
        defer { lock.unlock() }

        guard let data = try? encoder.encode(snapshot) else { return }

        var wroteFile = false
        if let targetURL = resolvedFileURL() {
            do {
                let directory = targetURL.deletingLastPathComponent()
                if !fileManager.fileExists(atPath: directory.path) {
                    try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)
                }
                try data.write(to: targetURL, options: [.atomic])
                wroteFile = true
            } catch {
                wroteFile = false
            }
        }

        if !wroteFile {
            userDefaults.set(data, forKey: Self.userDefaultsKey)
        }

        reloadHandler()
    }

    /// Loads the latest persisted `WidgetSnapshot`, falling back to `UserDefaults` if needed.
    func load() -> WidgetSnapshot? {
        lock.lock()
        defer { lock.unlock() }

        if let targetURL = resolvedFileURL(),
           let data = try? Data(contentsOf: targetURL),
           let decoded = try? decoder.decode(WidgetSnapshot.self, from: data) {
            return decoded
        }

        if let data = userDefaults.data(forKey: Self.userDefaultsKey),
           let decoded = try? decoder.decode(WidgetSnapshot.self, from: data) {
            return decoded
        }

        return nil
    }

    /// Removes any persisted snapshot and requests a WidgetKit reload.
    func clear() {
        lock.lock()
        defer { lock.unlock() }

        if let targetURL = resolvedFileURL() {
            try? fileManager.removeItem(at: targetURL)
        }
        userDefaults.removeObject(forKey: Self.userDefaultsKey)
        reloadHandler()
    }

    /// Resolves the App Group JSON path when available, falling back to Application Support.
    func resolvedFileURL() -> URL? {
        if let fileURLOverride {
            return fileURLOverride
        }
        if let groupURL = fileManager.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroupId) {
            return groupURL.appendingPathComponent(Self.snapshotFileName, isDirectory: false)
        }
        guard let appSupport = fileManager.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
            return nil
        }
        return appSupport
            .appendingPathComponent("BunkMath", isDirectory: true)
            .appendingPathComponent(Self.snapshotFileName, isDirectory: false)
    }
}
