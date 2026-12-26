import Foundation

/// Protocol for snapshotting and restoring user preferences during backup/restore.
nonisolated protocol BackupPreferencesStoring: AnyObject {
    func snapshot() -> BackupPreferences
    func restore(_ preferences: BackupPreferences) throws
}

/// `UserDefaults`-backed preferences store matching Android `SettingsPreferences` semantics.
///
/// Uses `ThemeManager.storageKey` for appearance mode so settings and theme stay unified.
nonisolated final class IOSPreferencesStore: BackupPreferencesStoring {
    enum Keys {
        static let targetPercent = "bunkmath.targetPercent"
        static let excusedPolicy = "bunkmath.excusedPolicy"
        static let defaultLabUnits = "bunkmath.defaultLabUnits"
        static let remindersEnabled = "bunkmath.remindersEnabled"
        static let exactAlarmEnabled = "bunkmath.exactAlarmEnabled"
        static let favoriteSubjectIds = "bunkmath.favoriteSubjectIds"
        /// Matches `ThemeManager.storageKey` so settings and theme stay unified.
        static let appearanceMode = "bunkmath.appearanceMode"
    }

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    var targetPercent: Int {
        get {
            guard defaults.object(forKey: Keys.targetPercent) != nil else { return 75 }
            let raw = defaults.integer(forKey: Keys.targetPercent)
            return min(max(raw, 1), 100)
        }
        set {
            defaults.set(min(max(newValue, 1), 100), forKey: Keys.targetPercent)
        }
    }

    var excusedPolicy: IOSExcusedPolicy {
        get {
            guard let raw = defaults.string(forKey: Keys.excusedPolicy),
                  let parsed = IOSExcusedPolicy(rawValue: raw) else {
                return .exclude
            }
            return parsed
        }
        set {
            defaults.set(newValue.rawValue, forKey: Keys.excusedPolicy)
        }
    }

    var defaultLabWeight: Int {
        get { Self.sanitizeDefaultLabUnits(defaults.object(forKey: Keys.defaultLabUnits) as? Int) }
        set { defaults.set(Self.sanitizeDefaultLabUnits(newValue), forKey: Keys.defaultLabUnits) }
    }

    var remindersEnabled: Bool {
        get {
            guard defaults.object(forKey: Keys.remindersEnabled) != nil else { return true }
            return defaults.bool(forKey: Keys.remindersEnabled)
        }
        set { defaults.set(newValue, forKey: Keys.remindersEnabled) }
    }

    var exactAlarmEnabled: Bool {
        get {
            guard defaults.object(forKey: Keys.exactAlarmEnabled) != nil else { return true }
            return defaults.bool(forKey: Keys.exactAlarmEnabled)
        }
        set { defaults.set(newValue, forKey: Keys.exactAlarmEnabled) }
    }

    var themeMode: IOSThemeMode {
        get {
            guard let raw = defaults.string(forKey: Keys.appearanceMode) else {
                return .system
            }
            if let appearance = AppearanceMode(rawValue: raw) {
                return IOSThemeMode(appearanceMode: appearance)
            }
            return IOSThemeMode(rawValue: raw.uppercased()) ?? .system
        }
        set {
            defaults.set(newValue.appearanceMode.rawValue, forKey: Keys.appearanceMode)
        }
    }

    var favoriteSubjectIds: Set<String> {
        get { Set(defaults.stringArray(forKey: Keys.favoriteSubjectIds) ?? []) }
        set { defaults.set(newValue.sorted(), forKey: Keys.favoriteSubjectIds) }
    }

    func toggleFavoriteSubject(_ subjectId: String) {
        var current = favoriteSubjectIds
        if current.contains(subjectId) {
            current.remove(subjectId)
        } else {
            current.insert(subjectId)
        }
        favoriteSubjectIds = current
    }

    func currentPreferences() -> IOSPreferences {
        IOSPreferences(
            targetPercent: targetPercent,
            excusedPolicy: excusedPolicy,
            defaultLabUnits: defaultLabWeight,
            remindersEnabled: remindersEnabled,
            exactAlarmEnabled: exactAlarmEnabled,
            themeMode: themeMode,
            favoriteSubjectIds: favoriteSubjectIds
        )
    }

    // MARK: - BackupPreferencesStoring

    func snapshot() -> BackupPreferences {
        currentPreferences().toBackupPreferences
    }

    func restore(_ preferences: BackupPreferences) throws {
        remindersEnabled = preferences.remindersEnabled
        exactAlarmEnabled = preferences.exactAlarmEnabled
        themeMode = IOSThemeMode(rawValue: preferences.themeMode.uppercased()) ?? .system
        favoriteSubjectIds = Set(preferences.favoriteSubjectIds)
        defaultLabWeight = Self.sanitizeDefaultLabUnits(preferences.defaultLabUnits)
    }

    static func sanitizeDefaultLabUnits(_ raw: Int?) -> Int {
        raw == 2 ? 2 : 1
    }
}
