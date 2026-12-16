import XCTest
@testable import Doors

final class OIFProtocolTests: XCTestCase {
    func testLoginQuotesAndRedacts() {
        let cmd = OIFProtocol.login(user: "Иван Петров", password: "p\"ss")
        XCTAssertEqual(cmd, "LOGIN 1.8 \"Иван Петров\" \"p\\\"ss\"")
        XCTAssertEqual(OIFProtocol.redacted(cmd), "LOGIN 1.8 ***")
        XCTAssertEqual(OIFProtocol.tokenize(cmd), ["LOGIN", "1.8", "Иван Петров", "p\"ss"])
    }

    func testAllowPassCommand() {
        XCTAssertEqual(OIFProtocol.allowPass(3, .entry), "ALLOWPASS 3 ANONYMOUS IN")
        XCTAssertEqual(OIFProtocol.allowPass(17, .exit), "ALLOWPASS 17 ANONYMOUS OUT")
    }

    func testParseAPList() {
        XCTAssertEqual(OIFProtocol.parseAPList("APLIST 1 2 7 8 10"), [1, 2, 7, 8, 10])
        XCTAssertEqual(OIFProtocol.parseAPList("APLIST"), [])
        XCTAssertNil(OIFProtocol.parseAPList("ERROR 1"))
    }

    func testParseAPInfoRealFormat() throws {
        // Формат ответа, полученный с сервера Sigur 1.6.8.
        let ap = try XCTUnwrap(OIFProtocol.parseAPInfo("APINFO ID 20 NAME \"3023 Юристы\" ZONEA 1 ZONEB 1 STATE ONLINE_UNLOCKED OPENED"))
        XCTAssertEqual(ap.id, 20)
        XCTAssertEqual(ap.name, "3023 Юристы")
        XCTAssertEqual(ap.zoneA, 1)
        XCTAssertEqual(ap.state, .unlocked)
        XCTAssertEqual(ap.sensor, .opened)

        let off = try XCTUnwrap(OIFProtocol.parseAPInfo("APINFO ID 1 NAME \"Точка доступа 1\" ZONEA 0 ZONEB 0 STATE OFFLINE UNKNOWN"))
        XCTAssertEqual(off.state, .offline)
        XCTAssertFalse(off.state.isOnline)
        XCTAssertEqual(off.sensor, .unknown)

        let trailing = try XCTUnwrap(OIFProtocol.parseAPInfo("APINFO ID 33 NAME \"3071 \" ZONEA 1 ZONEB 1 STATE ONLINE_NORMAL OPENED"))
        XCTAssertEqual(trailing.name, "3071")
        XCTAssertNil(OIFProtocol.parseAPInfo("ERROR NO SUCH AP"))
    }

    func testIDsParsing() {
        XCTAssertEqual(ServerSettings.parseIDs("3, 17;17 x 29"), [3, 17, 29])
        XCTAssertEqual(ServerSettings.parseIDs(""), [])
    }
}

final class DoorsStoreTests: XCTestCase {
    @MainActor private func makeStore(_ fake: FakeTransport, allowed: [Int] = [3]) -> (DoorsStore, MemorySecretStorage) {
        let storage = MemorySettingsStorage(settings: ServerSettings(host: "h", port: 3312, user: "demo", rememberPassword: true, controlAllowedIDs: allowed))
        let secrets = MemorySecretStorage()
        let store = DoorsStore(makeTransport: { fake }, storage: storage, secrets: secrets, now: { Date(timeIntervalSince1970: 0) })
        return (store, secrets)
    }

    @MainActor func testLoginLoadsPointsAndRemembersPassword() async {
        let fake = FakeTransport()
        let (store, secrets) = makeStore(fake)
        await store.login(host: "h", port: 3312, user: "demo", password: "demo", remember: true)
        XCTAssertEqual(store.phase, .ready)
        XCTAssertEqual(store.points.count, FakeTransport.demoPoints.count)
        XCTAssertEqual(secrets.values["demo@h:3312"], "demo")
        XCTAssertTrue(fake.closed)
        XCTAssertFalse(store.lastTrace.contains { $0.text.contains("demo\"") }, "пароль не должен попадать в трассировку")
        XCTAssertEqual(store.lastTrace.first?.text, "LOGIN 1.8 ***")
    }

    @MainActor func testWrongPasswordStaysLoggedOut() async {
        let fake = FakeTransport()
        let (store, secrets) = makeStore(fake)
        await store.login(host: "h", port: 3312, user: "demo", password: "bad", remember: true)
        XCTAssertEqual(store.phase, .loggedOut)
        XCTAssertTrue(store.points.isEmpty)
        XCTAssertNil(secrets.values["demo@h:3312"])
        XCTAssertNotNil(store.lastError)
    }

    @MainActor func testAllowPassOnlyForAllowedPoint() async throws {
        let fake = FakeTransport()
        let (store, _) = makeStore(fake, allowed: [3])
        await store.login(host: "h", port: 3312, user: "demo", password: "demo", remember: false)
        let allowed = try XCTUnwrap(store.points.first { $0.id == 3 })
        let other = try XCTUnwrap(store.points.first { $0.id == 2 })

        let ok = await store.allowPass(allowed, direction: .entry)
        XCTAssertTrue(ok)
        XCTAssertTrue(fake.received.contains("ALLOWPASS 3 ANONYMOUS IN"))
        XCTAssertEqual(store.log.first?.ok, true)

        let denied = await store.allowPass(other, direction: .entry)
        XCTAssertFalse(denied)
        XCTAssertFalse(fake.received.contains { $0.hasPrefix("ALLOWPASS 2") }, "команда не должна уходить на сервер")
    }

    @MainActor func testEnableControlFromDetail() async throws {
        let fake = FakeTransport()
        let (store, _) = makeStore(fake, allowed: [])
        await store.login(host: "h", port: 3312, user: "demo", password: "demo", remember: false)
        let p = try XCTUnwrap(store.points.first { $0.id == 3 })
        XCTAssertFalse(store.canControl(3))
        let denied = await store.allowPass(p, direction: .entry)
        XCTAssertFalse(denied)
        store.setControl(3, enabled: true)
        XCTAssertTrue(store.canControl(3))
        let ok = await store.allowPass(p, direction: .entry)
        XCTAssertTrue(ok)
        store.setControl(3, enabled: false)
        XCTAssertFalse(store.canControl(3))
    }

    @MainActor func testAllowPassServerErrorIsLogged() async throws {
        let fake = FakeTransport()
        let (store, _) = makeStore(fake, allowed: [23])
        await store.login(host: "h", port: 3312, user: "demo", password: "demo", remember: false)
        let offline = try XCTUnwrap(store.points.first { $0.id == 23 })
        let ok = await store.allowPass(offline, direction: .exit)
        XCTAssertFalse(ok)
        XCTAssertEqual(store.log.first?.ok, false)
        XCTAssertTrue(store.log.first?.detail.contains("ERROR AP OFFLINE") ?? false)
    }

    @MainActor func testConnectionFailureMessage() async {
        let fake = FakeTransport()
        fake.failConnect = true
        let (store, _) = makeStore(fake)
        await store.login(host: "h", port: 3312, user: "demo", password: "demo", remember: false)
        XCTAssertEqual(store.phase, .loggedOut)
        XCTAssertTrue(store.lastError?.contains("Не удалось подключиться") ?? false)
    }
}
