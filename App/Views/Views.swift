import SwiftUI

struct RootView: View {
    @Bindable var store: DoorsStore
    let demoScreen: String?
    @State private var path: [Int] = []
    @State private var showSettings = false
    @State private var showLog = false
    @State private var didDemo = false

    var body: some View {
        Group {
            if store.points.isEmpty && store.phase != .ready {
                LoginView(store: store)
            } else {
                NavigationStack(path: $path) {
                    PointsListView(store: store, showSettings: $showSettings, showLog: $showLog)
                        .navigationDestination(for: Int.self) { id in
                            PointDetailView(store: store, pointID: id)
                        }
                }
            }
        }
        .sheet(isPresented: $showSettings) { SettingsView(store: store) }
        .sheet(isPresented: $showLog) { LogView(store: store) }
        .overlay(alignment: .bottom) { BannerView(store: store) }
        .task {
            if store.savedPasswordAvailable && store.phase == .loggedOut && demoScreen != "login" {
                await store.refresh()
            }
            await runDemo()
        }
    }

    private func runDemo() async {
        guard let screen = demoScreen, !didDemo else { return }
        didDemo = true
        switch screen {
        case "detail": path = [3]
        case "detailro": path = [2]
        case "settings": showSettings = true
        case "log": showLog = true
        case "login": store.logout()
        default: break
        }
    }
}

struct BannerView: View {
    @Bindable var store: DoorsStore

    var body: some View {
        if let text = store.banner {
            Label(text, systemImage: "checkmark.circle.fill")
                .font(.subheadline.weight(.semibold))
                .padding(.horizontal, 16).padding(.vertical, 12)
                .background(.green.opacity(0.92), in: Capsule())
                .foregroundStyle(.white)
                .padding(.bottom, 24)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .task(id: text) {
                    try? await Task.sleep(nanoseconds: 3_000_000_000)
                    withAnimation { store.banner = nil }
                }
        }
    }
}

// MARK: - Вход

struct LoginView: View {
    @Bindable var store: DoorsStore
    @State private var host = ""
    @State private var port = "3312"
    @State private var user = ""
    @State private var password = ""
    @State private var remember = true

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("IP или имя сервера", text: $host)
                        .keyboardType(.numbersAndPunctuation)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Порт OIF", text: $port).keyboardType(.numberPad)
                } header: { Text("Сервер Sigur") } footer: {
                    Text("Приложение подключается напрямую к серверу Sigur по протоколу OIF. Работает только в сети, откуда виден сервер.")
                }
                Section {
                    TextField("Логин", text: $user)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .textContentType(.username)
                    SecureField("Пароль", text: $password).textContentType(.password)
                    Toggle("Запомнить пароль на этом iPhone", isOn: $remember)
                } header: { Text("Оператор Sigur") } footer: {
                    Text("Те же логин и пароль, что в программе «Клиент» Sigur. Оператору должно быть разрешено «Доступ по протоколу OIF».")
                }
                if let err = store.lastError {
                    Section { Label(err, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red) }
                }
                Section {
                    Button {
                        Task { await store.login(host: host, port: Int(port) ?? 0, user: user, password: password, remember: remember) }
                    } label: {
                        HStack {
                            Spacer()
                            if store.phase == .working { ProgressView() } else { Text("Войти").bold() }
                            Spacer()
                        }
                    }
                    .disabled(store.phase == .working)
                }
            }
            .navigationTitle("Двери")
            .onAppear {
                host = store.settings.host
                port = String(store.settings.port)
                user = store.settings.user
                remember = store.settings.rememberPassword
            }
        }
    }
}

// MARK: - Список точек

struct PointsListView: View {
    @Bindable var store: DoorsStore
    @Binding var showSettings: Bool
    @Binding var showLog: Bool
    @State private var query = ""

    private var filtered: [AccessPoint] {
        let all = store.sortedPoints()
        guard !query.isEmpty else { return all }
        return all.filter { $0.name.localizedCaseInsensitiveContains(query) || String($0.id) == query }
    }

    var body: some View {
        List {
            if let err = store.lastError {
                Section { Label(err, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red) }
            }
            let controlled = filtered.filter { store.canControl($0.id) }
            let others = filtered.filter { !store.canControl($0.id) }
            if !controlled.isEmpty {
                Section("С управлением") {
                    ForEach(controlled) { p in NavigationLink(value: p.id) { PointRow(point: p, controllable: true) } }
                }
            }
            Section {
                ForEach(others) { p in NavigationLink(value: p.id) { PointRow(point: p, controllable: false) } }
            } header: {
                Text(controlled.isEmpty ? "Точки доступа" : "Только просмотр")
            } footer: {
                if let d = store.lastRefresh {
                    Text("Всего: \(store.points.count), онлайн: \(store.points.filter { $0.state.isOnline }.count). Обновлено \(d.formatted(date: .omitted, time: .standard)).")
                }
            }
        }
        .searchable(text: $query, prompt: "Название или ID")
        .refreshable { await store.refresh() }
        .navigationTitle("Точки доступа")
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button { showLog = true } label: { Image(systemName: "list.bullet.rectangle") }
                    .accessibilityLabel("Журнал")
            }
            ToolbarItem(placement: .topBarTrailing) {
                if store.phase == .working { ProgressView() } else {
                    Button { showSettings = true } label: { Image(systemName: "gearshape") }
                        .accessibilityLabel("Настройки")
                }
            }
        }
    }
}

struct StateBadge: View {
    let state: APState

    var color: Color {
        switch state {
        case .normal: return .green
        case .unlocked: return .orange
        case .locked: return .red
        case .offline: return .gray
        case .other: return .purple
        }
    }

    var body: some View {
        Text(state.title)
            .font(.caption.weight(.semibold))
            .padding(.horizontal, 8).padding(.vertical, 3)
            .background(color.opacity(0.15), in: Capsule())
            .foregroundStyle(color)
    }
}

struct PointRow: View {
    let point: AccessPoint
    let controllable: Bool

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: point.sensor == .opened ? "door.left.hand.open" : "door.left.hand.closed")
                .font(.title2)
                .foregroundStyle(point.state.isOnline ? Color.accentColor : .gray)
                .frame(width: 32)
            VStack(alignment: .leading, spacing: 4) {
                Text(point.name).font(.body.weight(.medium))
                HStack(spacing: 6) {
                    StateBadge(state: point.state)
                    Text("ID \(point.id) · дверь \(point.sensor.title)").font(.caption).foregroundStyle(.secondary)
                }
            }
            Spacer()
            if controllable { Image(systemName: "hand.tap.fill").foregroundStyle(Color.accentColor) }
        }
        .padding(.vertical, 2)
    }
}

// MARK: - Точка доступа

struct PointDetailView: View {
    @Bindable var store: DoorsStore
    let pointID: Int
    @State private var direction: PassDirection = .entry
    @State private var confirm = false
    @State private var confirmEnable = false

    var body: some View {
        if let p = store.points.first(where: { $0.id == pointID }) {
            Form {
                Section {
                    LabeledContent("Режим") { StateBadge(state: p.state) }
                    LabeledContent("Датчик двери", value: p.sensor.title)
                    LabeledContent("ID", value: String(p.id))
                    LabeledContent("Зоны", value: "\(p.zoneA) → \(p.zoneB)")
                    LabeledContent("Ответ сервера", value: p.rawState).font(.footnote)
                }
                if store.canControl(p.id) {
                    Section {
                        Picker("Направление", selection: $direction) {
                            ForEach(PassDirection.allCases) { Text($0.title).tag($0) }
                        }
                        .pickerStyle(.segmented)
                        Button {
                            confirm = true
                        } label: {
                            HStack {
                                Spacer()
                                if store.busyPointID == p.id { ProgressView().tint(.white) } else {
                                    Label("Открыть на один проход", systemImage: "lock.open.fill").bold()
                                }
                                Spacer()
                            }
                            .padding(.vertical, 8)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(store.busyPointID != nil || !p.state.isOnline)
                        .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    } header: { Text("Управление") } footer: {
                        Text(p.state.isOnline
                             ? "Сервер Sigur разрешит один проход через эту точку (команда ALLOWPASS). Действие записывается в журнал приложения и в журнал Sigur."
                             : "Точка не на связи с сервером, команда не пройдёт.")
                    }
                    Section {
                        Button("Выключить управление этой точкой", role: .destructive) {
                            store.setControl(p.id, enabled: false)
                        }
                    }
                } else {
                    Section {
                        Label("Управление этой точкой выключено: сейчас только просмотр.", systemImage: "lock.fill")
                            .foregroundStyle(.secondary)
                        Button {
                            confirmEnable = true
                        } label: {
                            Label("Включить управление этой точкой", systemImage: "hand.tap.fill")
                        }
                    } footer: {
                        Text("После включения на этом экране появится кнопка «Открыть на один проход». Список таких точек — в настройках.")
                    }
                }
                if let err = store.lastError {
                    Section { Label(err, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red) }
                }
            }
            .navigationTitle(p.name)
            .navigationBarTitleDisplayMode(.inline)
            .refreshable { await store.refresh() }
            .confirmationDialog("Открыть «\(p.name)» на один проход (\(direction.title.lowercased()))?",
                                isPresented: $confirm, titleVisibility: .visible) {
                Button("Открыть") { Task { await store.allowPass(p, direction: direction) } }
                Button("Отмена", role: .cancel) {}
            }
            .confirmationDialog("Разрешить открывать «\(p.name)» с этого iPhone?", isPresented: $confirmEnable, titleVisibility: .visible) {
                Button("Включить управление") { store.setControl(p.id, enabled: true) }
                Button("Отмена", role: .cancel) {}
            }
        } else {
            ContentUnavailableView("Точка не найдена", systemImage: "questionmark.circle")
        }
    }
}

// MARK: - Настройки

struct SettingsView: View {
    @Bindable var store: DoorsStore
    @Environment(\.dismiss) private var dismiss
    @State private var allowedText = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Подключение") {
                    LabeledContent("Сервер", value: "\(store.settings.host):\(store.settings.port)")
                    LabeledContent("Оператор", value: store.settings.user)
                }
                Section {
                    TextField("Например: 3", text: $allowedText)
                        .keyboardType(.numbersAndPunctuation)
                        .onChange(of: allowedText) { _, text in store.updateControlAllowed(text) }
                } header: { Text("Точки с управлением") } footer: {
                    Text("ID точек через запятую. Открывать с телефона можно только их; остальные — только просмотр. Права самого оператора в Sigur при этом тоже действуют.")
                }
                if !store.lastTrace.isEmpty {
                    Section("Последний обмен с сервером") {
                        ForEach(Array(store.lastTrace.prefix(12).enumerated()), id: \.offset) { _, line in
                            Text((line.kind == .sent ? "→ " : "← ") + line.text)
                                .font(.caption.monospaced())
                                .foregroundStyle(line.kind == .sent ? .primary : .secondary)
                        }
                    }
                }
                Section {
                    Button("Выйти и забыть пароль", role: .destructive) {
                        store.logout()
                        dismiss()
                    }
                }
                Section {
                    LabeledContent("Версия", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "—")
                }
            }
            .navigationTitle("Настройки")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Готово") {
                        store.updateControlAllowed(allowedText)
                        dismiss()
                    }
                }
            }
            .onAppear { allowedText = store.settings.controlAllowedIDs.map(String.init).joined(separator: ", ") }
        }
    }
}

// MARK: - Журнал

struct LogView: View {
    @Bindable var store: DoorsStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if store.log.isEmpty {
                    ContentUnavailableView("Журнал пуст", systemImage: "list.bullet.rectangle",
                                           description: Text("Здесь появятся команды, отправленные с этого iPhone."))
                }
                ForEach(store.log) { e in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Image(systemName: e.ok ? "checkmark.circle.fill" : "xmark.octagon.fill")
                                .foregroundStyle(e.ok ? .green : .red)
                            Text(e.pointName).font(.body.weight(.medium))
                            Spacer()
                            Text(e.date.formatted(date: .abbreviated, time: .standard)).font(.caption).foregroundStyle(.secondary)
                        }
                        Text(e.action).font(.subheadline)
                        if !e.ok { Text(e.detail).font(.caption).foregroundStyle(.red) }
                    }
                }
            }
            .navigationTitle("Журнал")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Готово") { dismiss() } }
                if !store.log.isEmpty {
                    ToolbarItem(placement: .destructiveAction) { Button("Очистить", role: .destructive) { store.clearLog() } }
                }
            }
        }
    }
}
