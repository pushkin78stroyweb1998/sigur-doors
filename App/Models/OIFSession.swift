import Foundation

/// Построчный транспорт: на iOS — Network.framework (NWLineTransport), в тестах и демо — FakeTransport.
protocol LineTransport: AnyObject {
    func connect(host: String, port: UInt16, timeout: TimeInterval) async throws
    func send(_ line: String) async throws
    func readLine(timeout: TimeInterval) async throws -> String
    func close()
}

struct OIFTraceLine: Equatable {
    enum Kind: Equatable { case sent, received }
    let kind: Kind
    let text: String
}

/// Одна сессия OIF: подключиться, войти, выполнить команды, закрыть.
final class OIFSession {
    private let transport: LineTransport
    private let timeout: TimeInterval
    private(set) var trace: [OIFTraceLine] = []

    init(transport: LineTransport, timeout: TimeInterval = 10) {
        self.transport = transport
        self.timeout = timeout
    }

    func open(host: String, port: UInt16, user: String, password: String) async throws {
        try await transport.connect(host: host, port: port, timeout: timeout)
        let reply = try await request(OIFProtocol.login(user: user, password: password))
        guard OIFProtocol.isOK(reply) else {
            close()
            throw OIFError.loginRejected(reply)
        }
    }

    func request(_ command: String) async throws -> String {
        trace.append(.init(kind: .sent, text: OIFProtocol.redacted(command)))
        try await transport.send(command)
        let reply = try await transport.readLine(timeout: timeout)
        trace.append(.init(kind: .received, text: reply))
        return reply
    }

    func accessPoints() async throws -> [AccessPoint] {
        let listReply = try await request(OIFProtocol.getAPList)
        guard let ids = OIFProtocol.parseAPList(listReply) else {
            throw OIFError.unexpectedReply(command: OIFProtocol.getAPList, reply: listReply)
        }
        var result: [AccessPoint] = []
        for id in ids {
            let info = try await request(OIFProtocol.getAPInfo(id))
            if let ap = OIFProtocol.parseAPInfo(info) { result.append(ap) }
        }
        return result
    }

    func accessPoint(_ id: Int) async throws -> AccessPoint {
        let cmd = OIFProtocol.getAPInfo(id)
        let info = try await request(cmd)
        guard let ap = OIFProtocol.parseAPInfo(info) else {
            throw OIFError.unexpectedReply(command: cmd, reply: info)
        }
        return ap
    }

    func allowPass(_ id: Int, direction: PassDirection) async throws {
        let cmd = OIFProtocol.allowPass(id, direction)
        let reply = try await request(cmd)
        guard OIFProtocol.isOK(reply) else {
            throw OIFError.unexpectedReply(command: cmd, reply: reply)
        }
    }

    func close() { transport.close() }
}
