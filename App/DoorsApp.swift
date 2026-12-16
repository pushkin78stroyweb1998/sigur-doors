import SwiftUI

@main
struct DoorsApp: App {
    @State private var store: DoorsStore
    private let demoScreen: String?

    init() {
        let demo = UserDefaults.standard.string(forKey: "demoScreen")
        demoScreen = demo
        if demo != nil {
            let storage = MemorySettingsStorage(settings: ServerSettings(host: "sigur.local", port: 3312, user: "demo",
                                                                          rememberPassword: true, controlAllowedIDs: [3]))
            let secrets = MemorySecretStorage()
            secrets.savePassword("demo", account: DoorsStore.account(storage.settings!))
            storage.log = DemoData.log
            _store = State(initialValue: DoorsStore(makeTransport: { FakeTransport() }, storage: storage, secrets: secrets))
        } else {
            _store = State(initialValue: DoorsStore(makeTransport: { NWLineTransport() },
                                                    storage: DefaultsSettingsStorage(),
                                                    secrets: KeychainSecretStorage()))
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView(store: store, demoScreen: demoScreen)
        }
    }
}

enum DemoData {
    static var log: [ActionLogEntry] {
        let base = Date(timeIntervalSince1970: 1_797_400_000)
        return [
            .init(id: UUID(), date: base, pointID: 3, pointName: "Тестовая дверь", action: "Разовый проход: Вход", ok: true, detail: "OK"),
            .init(id: UUID(), date: base.addingTimeInterval(-600), pointID: 3, pointName: "Тестовая дверь", action: "Разовый проход: Выход", ok: false, detail: "Команда ALLOWPASS 3 ANONYMOUS OUT: сервер ответил «ERROR AP OFFLINE»"),
        ]
    }
}
