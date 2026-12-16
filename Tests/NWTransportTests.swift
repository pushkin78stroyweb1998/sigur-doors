#if os(iOS)
import XCTest
@testable import Doors

/// Сетевой слой на настоящем TCP: в CI рядом запущен tools/oif_mock.py на 127.0.0.1:3312.
/// Если имитация не запущена (локальный прогон), тест пропускается.
final class NWTransportTests: XCTestCase {
    @MainActor func testRealTCPAgainstMock() async throws {
        let probe = OIFSession(transport: NWLineTransport(), timeout: 3)
        do {
            try await probe.open(host: "127.0.0.1", port: 3312, user: "ci-user", password: "ci pass")
        } catch OIFError.connectionFailed {
            throw XCTSkip("OIF mock не запущен")
        }
        let points = try await probe.accessPoints()
        XCTAssertEqual(points.count, 3)
        XCTAssertEqual(points.first { $0.id == 3 }?.name, "Тестовая дверь")
        try await probe.allowPass(3, direction: .entry)
        do {
            try await probe.allowPass(23, direction: .entry)
            XCTFail("офлайн-точка должна вернуть ошибку")
        } catch OIFError.unexpectedReply(_, let reply) {
            XCTAssertEqual(reply, "ERROR AP OFFLINE")
        }
        probe.close()

        let bad = OIFSession(transport: NWLineTransport(), timeout: 3)
        do {
            try await bad.open(host: "127.0.0.1", port: 3312, user: "ci-user", password: "wrong")
            XCTFail("неверный пароль должен быть отклонён")
        } catch OIFError.loginRejected(let reply) {
            XCTAssertEqual(reply, "ERROR AUTH FAILED")
        }
    }

    @MainActor func testUnreachablePortFailsFast() async {
        let s = OIFSession(transport: NWLineTransport(), timeout: 3)
        let started = Date()
        do {
            try await s.open(host: "127.0.0.1", port: 1, user: "x", password: "y")
            XCTFail("порт 1 закрыт")
        } catch {
            XCTAssertLessThan(Date().timeIntervalSince(started), 8)
        }
    }
}
#endif
