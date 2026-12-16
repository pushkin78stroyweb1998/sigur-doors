import Foundation

// Текстовый протокол интеграции Sigur OIF (TCP, по умолчанию порт 3312).
// Подтверждено на сервере 1.6.8: LOGIN 1.8 "логин" "пароль" -> OK; GETAPLIST; GETAPINFO <id>.
// ALLOWPASS <id> ANONYMOUS IN|OUT — разовый проход (по ответу техподдержки Sigur и примерам интеграций).

enum PassDirection: String, CaseIterable, Identifiable, Codable {
    case entry = "IN"
    case exit = "OUT"
    var id: String { rawValue }
    var title: String { self == .entry ? "Вход" : "Выход" }
}

enum APState: Equatable {
    case normal, unlocked, locked, offline, other(String)

    init(_ raw: String) {
        switch raw {
        case "ONLINE_NORMAL": self = .normal
        case "ONLINE_UNLOCKED": self = .unlocked
        case "ONLINE_LOCKED": self = .locked
        case "OFFLINE": self = .offline
        default: self = .other(raw)
        }
    }

    var title: String {
        switch self {
        case .normal: return "Обычный режим"
        case .unlocked: return "Разблокирована"
        case .locked: return "Заблокирована"
        case .offline: return "Нет связи"
        case .other(let s): return s
        }
    }

    var isOnline: Bool { self != .offline }
}

enum DoorSensor: Equatable {
    case closed, opened, unknown

    init(_ raw: String) {
        switch raw {
        case "CLOSED": self = .closed
        case "OPENED": self = .opened
        default: self = .unknown
        }
    }

    var title: String {
        switch self {
        case .closed: return "закрыта"
        case .opened: return "открыта"
        case .unknown: return "датчик неизвестен"
        }
    }
}

struct AccessPoint: Identifiable, Equatable {
    let id: Int
    var name: String
    var zoneA: Int
    var zoneB: Int
    var state: APState
    var sensor: DoorSensor
    var rawState: String
}

enum OIFError: Error, Equatable, LocalizedError {
    case notConnected
    case timeout
    case connectionFailed(String)
    case loginRejected(String)
    case unexpectedReply(command: String, reply: String)
    case notAllowed(Int)

    var errorDescription: String? {
        switch self {
        case .notConnected: return "Нет соединения с сервером"
        case .timeout: return "Сервер не ответил вовремя"
        case .connectionFailed(let s): return "Не удалось подключиться: \(s)"
        case .loginRejected(let r): return "Вход отклонён сервером: \(r)"
        case .unexpectedReply(let c, let r): return "Команда \(c): сервер ответил «\(r)»"
        case .notAllowed(let id): return "Управление точкой \(id) не разрешено в настройках приложения"
        }
    }
}

enum OIFProtocol {
    static let version = "1.8"

    /// Значение в кавычках: так логин и пароль с пробелами передаются одним аргументом.
    static func quote(_ s: String) -> String {
        "\"" + s.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"") + "\""
    }

    static func login(user: String, password: String) -> String {
        "LOGIN \(version) \(quote(user)) \(quote(password))"
    }

    static let getAPList = "GETAPLIST"
    static func getAPInfo(_ id: Int) -> String { "GETAPINFO \(id)" }
    static func allowPass(_ id: Int, _ direction: PassDirection) -> String {
        "ALLOWPASS \(id) ANONYMOUS \(direction.rawValue)"
    }

    /// Для журнала: пароль никогда не попадает в лог.
    static func redacted(_ command: String) -> String {
        command.hasPrefix("LOGIN ") ? "LOGIN \(version) ***" : command
    }

    static func isOK(_ reply: String) -> Bool {
        reply == "OK" || reply.hasPrefix("OK ")
    }

    /// "APLIST 1 2 7 8" -> [1, 2, 7, 8]
    static func parseAPList(_ reply: String) -> [Int]? {
        let parts = reply.split(separator: " ")
        guard parts.first == "APLIST" else { return nil }
        return parts.dropFirst().compactMap { Int($0) }
    }

    /// APINFO ID 2 NAME "Турникет" ZONEA 0 ZONEB 0 STATE ONLINE_NORMAL CLOSED
    static func parseAPInfo(_ reply: String) -> AccessPoint? {
        let tokens = tokenize(reply)
        guard tokens.first == "APINFO" else { return nil }
        var id: Int?
        var name = ""
        var zoneA = 0, zoneB = 0
        var stateRaw = "", sensorRaw = ""
        var i = 1
        while i < tokens.count {
            let key = tokens[i]
            let next = i + 1 < tokens.count ? tokens[i + 1] : ""
            switch key {
            case "ID": id = Int(next); i += 2
            case "NAME": name = next; i += 2
            case "ZONEA": zoneA = Int(next) ?? 0; i += 2
            case "ZONEB": zoneB = Int(next) ?? 0; i += 2
            case "STATE":
                stateRaw = next
                sensorRaw = i + 2 < tokens.count ? tokens[i + 2] : ""
                i += 3
            default: i += 1
            }
        }
        guard let apID = id else { return nil }
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        return AccessPoint(id: apID, name: trimmed.isEmpty ? "Точка \(apID)" : trimmed,
                           zoneA: zoneA, zoneB: zoneB,
                           state: APState(stateRaw), sensor: DoorSensor(sensorRaw),
                           rawState: [stateRaw, sensorRaw].filter { !$0.isEmpty }.joined(separator: " "))
    }

    /// Делит строку по пробелам, учитывая значения в кавычках и экранирование.
    static func tokenize(_ s: String) -> [String] {
        var out: [String] = []
        var cur = ""
        var inQuotes = false
        var escaped = false
        var hasToken = false
        for ch in s {
            if escaped { cur.append(ch); escaped = false; continue }
            if ch == "\\" && inQuotes { escaped = true; continue }
            if ch == "\"" { inQuotes.toggle(); hasToken = true; continue }
            if ch == " " && !inQuotes {
                if hasToken { out.append(cur); cur = ""; hasToken = false }
                continue
            }
            cur.append(ch); hasToken = true
        }
        if hasToken { out.append(cur) }
        return out
    }
}
