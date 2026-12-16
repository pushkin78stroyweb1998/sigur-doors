import Foundation

/// Имитация сервера Sigur OIF: для демо-режима, скриншотов и тестов. Реальных адресов и названий нет.
final class FakeTransport: LineTransport {
    struct DemoPoint {
        let id: Int
        let name: String
        var state: String
        var sensor: String
    }

    var acceptedUser = "demo"
    var acceptedPassword = "demo"
    var failConnect = false
    var points: [DemoPoint]
    private(set) var received: [String] = []
    private(set) var closed = false
    private var connected = false
    private var loggedIn = false
    private var pending: [String] = []

    init(points: [DemoPoint] = FakeTransport.demoPoints) {
        self.points = points
    }

    static let demoPoints: [DemoPoint] = [
        .init(id: 3, name: "Тестовая дверь", state: "ONLINE_NORMAL", sensor: "CLOSED"),
        .init(id: 2, name: "Турникет, главный вход", state: "ONLINE_NORMAL", sensor: "CLOSED"),
        .init(id: 10, name: "201 Отдел персонала", state: "ONLINE_NORMAL", sensor: "CLOSED"),
        .init(id: 19, name: "401 Маркетинг", state: "ONLINE_UNLOCKED", sensor: "OPENED"),
        .init(id: 17, name: "Стеклянная дверь у охраны", state: "ONLINE_NORMAL", sensor: "CLOSED"),
        .init(id: 23, name: "Склад, вход", state: "OFFLINE", sensor: "UNKNOWN"),
    ]

    func connect(host: String, port: UInt16, timeout: TimeInterval) async throws {
        if failConnect { throw OIFError.connectionFailed("сервер недоступен") }
        connected = true
        closed = false
        loggedIn = false
    }

    func send(_ line: String) async throws {
        guard connected else { throw OIFError.notConnected }
        received.append(line)
        pending.append(reply(to: line))
    }

    func readLine(timeout: TimeInterval) async throws -> String {
        guard connected else { throw OIFError.notConnected }
        guard !pending.isEmpty else { throw OIFError.timeout }
        return pending.removeFirst()
    }

    func close() {
        connected = false
        closed = true
    }

    private func reply(to line: String) -> String {
        let t = OIFProtocol.tokenize(line)
        guard let cmd = t.first else { return "ERROR EMPTY" }
        if cmd == "LOGIN" {
            if t.count >= 4, t[2] == acceptedUser, t[3] == acceptedPassword { loggedIn = true; return "OK" }
            return "ERROR AUTH FAILED"
        }
        guard loggedIn else { return "ERROR NOT AUTHORIZED" }
        switch cmd {
        case "GETAPLIST":
            return "APLIST " + points.map { String($0.id) }.joined(separator: " ")
        case "GETAPINFO":
            guard t.count > 1, let id = Int(t[1]), let p = points.first(where: { $0.id == id }) else { return "ERROR NO SUCH AP" }
            return "APINFO ID \(p.id) NAME \(OIFProtocol.quote(p.name)) ZONEA 0 ZONEB 0 STATE \(p.state) \(p.sensor)"
        case "ALLOWPASS":
            guard t.count > 1, let id = Int(t[1]), let p = points.first(where: { $0.id == id }) else { return "ERROR NO SUCH AP" }
            return p.state == "OFFLINE" ? "ERROR AP OFFLINE" : "OK"
        default:
            return "ERROR UNKNOWN COMMAND"
        }
    }
}
