import Foundation
import Network

/// TCP-транспорт OIF на Network.framework. Строки разделяются \n, \r отбрасывается.
final class NWLineTransport: LineTransport {
    private var connection: NWConnection?
    private let queue = DispatchQueue(label: "ru.lst.doors.oif")
    private var buffer = Data()

    /// Флаг «продолжение уже возобновлено»; трогается только на queue.
    private final class Once { var done = false; var reason = "" }

    func connect(host: String, port: UInt16, timeout: TimeInterval) async throws {
        guard let nwPort = NWEndpoint.Port(rawValue: port) else { throw OIFError.connectionFailed("неверный порт") }
        let tcp = NWProtocolTCP.Options()
        tcp.connectionTimeout = Int(timeout)
        let c = NWConnection(host: NWEndpoint.Host(host), port: nwPort, using: NWParameters(tls: nil, tcp: tcp))
        connection = c
        buffer = Data()
        let once = Once()
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            c.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if !once.done { once.done = true; cont.resume() }
                case .waiting(let e):
                    // Сюда попадаем, пока iOS спрашивает доступ к локальной сети или хост недоступен: ждём до таймаута.
                    once.reason = e.localizedDescription
                case .failed(let e):
                    if !once.done { once.done = true; cont.resume(throwing: OIFError.connectionFailed(e.localizedDescription)) }
                case .cancelled:
                    if !once.done {
                        once.done = true
                        let why = once.reason.isEmpty ? "истекло время ожидания" : once.reason
                        cont.resume(throwing: OIFError.connectionFailed(why))
                    }
                default:
                    break
                }
            }
            c.start(queue: queue)
            queue.asyncAfter(deadline: .now() + timeout) {
                if !once.done { c.cancel() }
            }
        }
    }

    func send(_ line: String) async throws {
        guard let c = connection else { throw OIFError.notConnected }
        let data = Data((line + "\r\n").utf8)
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            c.send(content: data, completion: .contentProcessed { error in
                if let error { cont.resume(throwing: OIFError.connectionFailed(error.localizedDescription)) } else { cont.resume() }
            })
        }
    }

    func readLine(timeout: TimeInterval) async throws -> String {
        while true {
            if let line = takeLine() { return line }
            let chunk = try await receive(timeout: timeout)
            buffer.append(chunk)
        }
    }

    func close() {
        connection?.cancel()
        connection = nil
    }

    private func takeLine() -> String? {
        guard let nl = buffer.firstIndex(of: 0x0A) else { return nil }
        var lineData = buffer[buffer.startIndex..<nl]
        if lineData.last == 0x0D { lineData = lineData.dropLast() }
        buffer.removeSubrange(buffer.startIndex...nl)
        if let s = String(data: lineData, encoding: .utf8) { return s }
        return String(data: lineData, encoding: .windowsCP1251) ?? ""
    }

    private func receive(timeout: TimeInterval) async throws -> Data {
        guard let c = connection else { throw OIFError.notConnected }
        let once = Once()
        return try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Data, Error>) in
            c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, isComplete, error in
                if once.done { return }
                once.done = true
                if let data, !data.isEmpty { cont.resume(returning: data) }
                else if let error { cont.resume(throwing: OIFError.connectionFailed(error.localizedDescription)) }
                else if isComplete { cont.resume(throwing: OIFError.connectionFailed("сервер закрыл соединение")) }
                else { cont.resume(throwing: OIFError.notConnected) }
            }
            queue.asyncAfter(deadline: .now() + timeout) {
                if !once.done {
                    once.done = true
                    cont.resume(throwing: OIFError.timeout)
                    c.cancel()
                }
            }
        }
    }
}
