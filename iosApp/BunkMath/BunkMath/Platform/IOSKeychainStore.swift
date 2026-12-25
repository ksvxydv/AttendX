import Foundation
import Security

/// Minimal abstraction for optional BYOK Gemini API key storage so tests can inject an in-memory store.
nonisolated protocol ByokKeyStoring: AnyObject, Sendable {
    func getKey() -> String?
    func saveKey(_ rawKey: String) throws
    func clearKey()
    var hasKey: Bool { get }
}

nonisolated extension ByokKeyStoring {
    var hasKey: Bool {
        guard let value = getKey() else { return false }
        return !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

/// Errors thrown when persisting or reading from the iOS Keychain.
nonisolated enum IOSKeychainError: Error, LocalizedError, Equatable {
    case emptyKey
    case osStatus(OSStatus)

    var errorDescription: String? {
        switch self {
        case .emptyKey:
            "API key cannot be blank."
        case .osStatus(let status):
            "Keychain operation failed (OSStatus \(status))."
        }
    }
}

/// Native iOS Keychain store (`SecItemAdd` / `SecItemCopyMatching` / `SecItemDelete`) for the user's
/// optional BYOK Gemini API key.
///
/// Uses `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` so keys are encrypted on-device and
/// **never** included in iCloud / Finder backups or `UserDefaults`.
nonisolated final class IOSKeychainStore: ByokKeyStoring, @unchecked Sendable {
    static let shared = IOSKeychainStore()

    private let service: String
    private let account: String

    init(
        service: String = "io.github.ksvxydv.bunkmath.byok",
        account: String = "gemini_api_key"
    ) {
        self.service = service
        self.account = account
    }

    func getKey() -> String? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: account,
            kSecReturnData: true,
            kSecMatchLimit: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess,
              let data = result as? Data,
              let key = String(data: data, encoding: .utf8) else {
            return nil
        }
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    func saveKey(_ rawKey: String) throws {
        let trimmed = rawKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw IOSKeychainError.emptyKey
        }
        guard let data = trimmed.data(using: .utf8) else {
            throw IOSKeychainError.emptyKey
        }

        // Remove any existing item before adding with strict ThisDeviceOnly accessibility.
        let deleteQuery: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: account,
        ]
        SecItemDelete(deleteQuery as CFDictionary)

        let addQuery: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: account,
            kSecValueData: data,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemAdd(addQuery as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw IOSKeychainError.osStatus(status)
        }
    }

    func clearKey() {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: account,
        ]
        SecItemDelete(query as CFDictionary)
    }
}

/// In-memory BYOK key store for deterministic unit tests (zero Keychain side effects).
nonisolated final class InMemoryByokKeyStore: ByokKeyStoring, @unchecked Sendable {
    private let lock = NSLock()
    private var stored: String?

    init(initialKey: String? = nil) {
        self.stored = initialKey
    }

    func getKey() -> String? {
        lock.lock()
        defer { lock.unlock() }
        guard let value = stored?.trimmingCharacters(in: .whitespacesAndNewlines),
              !value.isEmpty else { return nil }
        return value
    }

    func saveKey(_ rawKey: String) throws {
        let trimmed = rawKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw IOSKeychainError.emptyKey }
        lock.lock()
        stored = trimmed
        lock.unlock()
    }

    func clearKey() {
        lock.lock()
        stored = nil
        lock.unlock()
    }
}
