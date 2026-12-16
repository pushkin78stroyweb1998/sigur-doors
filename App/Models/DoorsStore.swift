import Foundation
import Observation

struct ServerSettings: Codable, Equatable {
    var host: String = ""
    var port: Int = 3312
    var user: String = ""
    var rememberPassword: Bool = true
    /// Точки, которыми разрешено управлять из приложения (защита на время пилота).
    var controlAllowedIDs: [Int] = []

    var isComplete: Bool { !host.trimmingCharacters(in: .whitespaces).isEmpty && !user.isEmpty && (1...65535).contains(port) }

    /// "3, 17" -> [3, 17]
    static func parseIDs(_ text: String) -> [Int] {
        var seen = Set<Int>()
        return text.split(whereSeparator: { $0 == "," || $0 == " " || $0 == ";" })
            .compactMap { Int($0) }
            .filter { seen.insert($0).inserted }
    }
}

struct ActionLogEntry: Identifiable, Codable, Equatable {
    let id: UUID
    let date: Date
    let pointID: Int
    let pointName: String
    let action: String
    let ok: Bool
    let detail: String
}

protocol SettingsStorage: AnyObject {
    func loadSettings() -> ServerSettings?
    func saveSettings(_ s: ServerSettings)
    func loadLog() -> [ActionLogEntry]
    func saveLog(_ log: [ActionLogEntry])
}

protocol SecretStorage: AnyObject {
    func loadPassword(account: String) -> String?
    func savePassword(_ password: String, account: String)
    func deletePassword(account: String)
}

final class MemorySettingsStorage: SettingsStorage {
    var settings: ServerSettings?
    var log: [ActionLogEntry] = []
    init(settings: ServerSettings? = nil) { self.settings = settings }
    func loadSettings() -> ServerSettings? { settings }
    func saveSettings(_ s: ServerSettings) { settings = s }
    func loadLog() -> [ActionLogEntry] { log }
    func saveLog(_ log: [ActionLogEntry]) { self.log = log }
}

final class MemorySecretStorage: SecretStorage {
    var values: [String: String] = [:]
    func loadPassword(account: String) -> String? { values[account] }
    func savePassword(_ password: String, account: String) { values[account] = password }
    func deletePassword(account: String) { values[account] = nil }
}

@MainActor
@Observable
final class DoorsStore {
    enum Phase: Equatable { case loggedOut, working, ready }

    private(set) var settings: ServerSettings
    private(set) var phase: Phase = .loggedOut
    private(set) var points: [AccessPoint] = []
    private(set) var lastError: String?
    private(set) var lastRefresh: Date?
    private(set) var log: [ActionLogEntry]
    private(set) var busyPointID: Int?
    private(set) var lastTrace: [OIFTraceLine] = []
    var banner: String?

    private var password: String = ""
    private let makeTransport: () -> LineTransport
    private let storage: SettingsStorage
    private let secrets: SecretStorage
    private let now: () -> Date

    init(makeTransport: @escaping () -> LineTransport,
         storage: SettingsStorage,
         secrets: SecretStorage,
         now: @escaping () -> Date = Date.init) {
        self.makeTransport = makeTransport
        self.storage = storage
        self.secrets = secrets
        self.now = now
        self.settings = storage.loadSettings() ?? ServerSettings()
        self.log = storage.loadLog()
        if settings.rememberPassword, !settings.user.isEmpty {
            password = secrets.loadPassword(account: Self.account(settings)) ?? ""
        }
    }

    var savedPasswordAvailable: Bool { !password.isEmpty }

    static func account(_ s: ServerSettings) -> String { "\(s.user)@\(s.host):\(s.port)" }

    func canControl(_ id: Int) -> Bool { settings.controlAllowedIDs.contains(id) }

    func setControl(_ id: Int, enabled: Bool) {
        var ids = settings.controlAllowedIDs.filter { $0 != id }
        if enabled { ids.append(id) }
        settings.controlAllowedIDs = ids
        storage.saveSettings(settings)
    }

    func updateControlAllowed(_ text: String) {
        settings.controlAllowedIDs = ServerSettings.parseIDs(text)
        storage.saveSettings(settings)
    }

    /// Вход: проверка логина и пароля самим сервером Sigur (команда LOGIN) и загрузка точек.
    func login(host: String, port: Int, user: String, password newPassword: String, remember: Bool) async {
        var s = settings
        s.host = host.trimmingCharacters(in: .whitespaces)
        s.port = port
        s.user = user.trimmingCharacters(in: .whitespaces)
        s.rememberPassword = remember
        guard s.isComplete, !newPassword.isEmpty else {
            lastError = "Заполните адрес сервера, порт, логин и пароль"
            return
        }
        let oldAccount = Self.account(settings)
        settings = s
        password = newPassword
        let ok = await refresh()
        if ok {
            storage.saveSettings(settings)
            secrets.deletePassword(account: oldAccount)
            if remember { secrets.savePassword(newPassword, account: Self.account(settings)) }
        } else {
            phase = .loggedOut
        }
    }

    func logout() {
        secrets.deletePassword(account: Self.account(settings))
        password = ""
        points = []
        phase = .loggedOut
        lastError = nil
    }

    @discardableResult
    func refresh() async -> Bool {
        guard settings.isComplete, !password.isEmpty else { phase = .loggedOut; return false }
        let wasReady = phase == .ready
        phase = .working
        lastError = nil
        let session = OIFSession(transport: makeTransport())
        defer { lastTrace = session.trace; session.close() }
        do {
            try await session.open(host: settings.host, port: UInt16(settings.port), user: settings.user, password: password)
            points = try await session.accessPoints().sorted(by: Self.order)
            lastRefresh = now()
            phase = .ready
            return true
        } catch {
            lastError = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
            phase = wasReady ? .ready : .loggedOut
            return false
        }
    }

    /// Разовый проход (ALLOWPASS). Только для точек из списка разрешённых.
    @discardableResult
    func allowPass(_ point: AccessPoint, direction: PassDirection) async -> Bool {
        guard canControl(point.id) else {
            lastError = OIFError.notAllowed(point.id).errorDescription
            return false
        }
        busyPointID = point.id
        defer { busyPointID = nil }
        lastError = nil
        let session = OIFSession(transport: makeTransport())
        defer { lastTrace = session.trace; session.close() }
        var ok = false
        var detail = ""
        do {
            try await session.open(host: settings.host, port: UInt16(settings.port), user: settings.user, password: password)
            try await session.allowPass(point.id, direction: direction)
            ok = true
            detail = "OK"
            if let fresh = try? await session.accessPoint(point.id), let i = points.firstIndex(where: { $0.id == point.id }) {
                points[i] = fresh
            }
            banner = "«\(point.name)»: разрешён проход (\(direction.title.lowercased()))"
        } catch {
            detail = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
            lastError = detail
        }
        appendLog(.init(id: UUID(), date: now(), pointID: point.id, pointName: point.name,
                        action: "Разовый проход: \(direction.title)", ok: ok, detail: detail))
        return ok
    }

    func clearLog() {
        log = []
        storage.saveLog(log)
    }

    private func appendLog(_ e: ActionLogEntry) {
        log.insert(e, at: 0)
        if log.count > 200 { log.removeLast(log.count - 200) }
        storage.saveLog(log)
    }

    /// Разрешённые для управления точки — сверху, затем по названию.
    private static func order(_ a: AccessPoint, _ b: AccessPoint) -> Bool {
        a.name.localizedStandardCompare(b.name) == .orderedAscending
    }

    func sortedPoints() -> [AccessPoint] {
        points.filter { canControl($0.id) } + points.filter { !canControl($0.id) }
    }
}
