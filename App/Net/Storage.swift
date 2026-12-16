import Foundation
import Security

/// Настройки и журнал — в UserDefaults (без пароля).
final class DefaultsSettingsStorage: SettingsStorage {
    private let defaults = UserDefaults.standard
    private let settingsKey = "doors.settings.v1"
    private let logKey = "doors.log.v1"

    func loadSettings() -> ServerSettings? {
        guard let d = defaults.data(forKey: settingsKey) else { return nil }
        return try? JSONDecoder().decode(ServerSettings.self, from: d)
    }

    func saveSettings(_ s: ServerSettings) {
        if let d = try? JSONEncoder().encode(s) { defaults.set(d, forKey: settingsKey) }
    }

    func loadLog() -> [ActionLogEntry] {
        guard let d = defaults.data(forKey: logKey) else { return [] }
        return (try? JSONDecoder().decode([ActionLogEntry].self, from: d)) ?? []
    }

    func saveLog(_ log: [ActionLogEntry]) {
        if let d = try? JSONEncoder().encode(log) { defaults.set(d, forKey: logKey) }
    }
}

/// Пароль оператора — только в Keychain этого устройства.
final class KeychainSecretStorage: SecretStorage {
    private let service = "ru.lst.doors.sigur"

    private func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    func loadPassword(account: String) -> String? {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let d = item as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    func savePassword(_ password: String, account: String) {
        deletePassword(account: account)
        var q = query(account)
        q[kSecValueData as String] = Data(password.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }

    func deletePassword(account: String) {
        SecItemDelete(query(account) as CFDictionary)
    }
}
