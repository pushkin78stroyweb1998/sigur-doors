package ru.lst.doors.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.lst.doors.CameraBinding
import ru.lst.doors.DoorsStore
import ru.lst.doors.Phase
import ru.lst.doors.oif.AccessPoint
import ru.lst.doors.oif.ApState
import ru.lst.doors.oif.DoorSensor
import ru.lst.doors.oif.PassDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Blue = Color(0xFF0A7AFF)

@Composable
fun DoorsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF4DA3FF), secondary = Color(0xFF4DA3FF))
    else lightColorScheme(primary = Blue, secondary = Blue)
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = scheme.background, content = content)
    }
}

@Composable
fun DoorsApp(store: DoorsStore, dark: Boolean = isSystemInDarkTheme(), autoRefresh: Boolean = true) {
    DoorsTheme(dark) {
        LaunchedEffect(Unit) {
            if (autoRefresh && store.savedPasswordAvailable && store.phase == Phase.LOGGED_OUT) store.refresh()
        }
        if (store.points.isEmpty() && store.phase != Phase.READY) LoginScreen(store) else MainScreen(store)
    }
}

// region Вход

@Composable
fun LoginScreen(store: DoorsStore) {
    val scope = rememberCoroutineScope()
    var host by rememberSaveable { mutableStateOf(store.settings.host) }
    var port by rememberSaveable { mutableStateOf(store.settings.port.toString()) }
    var user by rememberSaveable { mutableStateOf(store.settings.user) }
    var password by rememberSaveable { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(store.settings.rememberPassword) }
    val working = store.phase == Phase.WORKING

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Card(
            Modifier.fillMaxWidth(0.8f).widthIn(max = 980.dp).padding(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Row(Modifier.padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.weight(0.9f)) {
                    Icon(Icons.Filled.MeetingRoom, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("Двери", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Подключение напрямую к серверу СКУД Sigur по протоколу OIF. Работает в сети, откуда виден сервер.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Логин и пароль — как в программе «Клиент» Sigur. Оператору должно быть разрешено «Доступ по протоколу OIF».",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(host, { host = it }, Modifier.weight(1f), label = { Text("Сервер (IP)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(port, { port = it.filter(Char::isDigit) }, Modifier.width(120.dp), label = { Text("Порт") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Логин") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Пароль") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(remember, { remember = it })
                        Spacer(Modifier.width(12.dp))
                        Text("Запомнить пароль на этом устройстве")
                    }
                    store.lastError?.let { ErrorLine(it) }
                    Button(
                        onClick = { scope.launch { store.login(host, port.toIntOrNull() ?: 0, user, password, remember) } },
                        enabled = !working, modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (working) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Войти", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// endregion

// region Главный экран: список слева, точка справа

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(store: DoorsStore, initialSelected: Int? = store.settings.lastSelectedId, initialDialog: String? = null) {
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(initialSelected?.takeIf { id -> store.points.any { it.id == id } }) }
    LaunchedEffect(selected) { store.select(selected) }
    var query by rememberSaveable { mutableStateOf("") }
    var dialog by rememberSaveable { mutableStateOf(initialDialog) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopAppBar(
            title = {
                Column {
                    Text("Точки доступа", fontWeight = FontWeight.SemiBold)
                    Text(
                        "${store.settings.user} · ${store.settings.host}:${store.settings.port}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                if (store.phase == Phase.WORKING) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                else IconButton({ scope.launch { store.refresh() } }) { Icon(Icons.Filled.Refresh, "Обновить") }
                IconButton({ dialog = "log" }) { Icon(Icons.AutoMirrored.Filled.List, "Журнал") }
                IconButton({ dialog = "settings" }) { Icon(Icons.Filled.Settings, "Настройки") }
            },
        )
        HorizontalDivider()
        val p = store.points.firstOrNull { it.id == selected }
        Row(Modifier.fillMaxSize()) {
            if (p == null) {
                PointsPane(store, query, { query = it }, selected, { selected = it }, Modifier.weight(0.42f).fillMaxHeight())
                VerticalDivider()
                Box(Modifier.weight(0.58f).fillMaxHeight()) {
                    EmptyDetail()
                    BannerHost(store, Modifier.align(Alignment.BottomCenter))
                }
            } else {
                // Слева — управление точкой, справа — постоянно открытый поток её камеры.
                Box(Modifier.weight(0.38f).fillMaxHeight()) {
                    PointDetail(store, p, onBack = { selected = null })
                    BannerHost(store, Modifier.align(Alignment.BottomCenter))
                }
                VerticalDivider()
                CameraPane(store, p, Modifier.weight(0.62f).fillMaxHeight(), openEditor = initialDialog == "camera")
            }
        }
    }
    when (dialog) {
        "settings" -> SettingsDialog(store) { dialog = null }
        "log" -> LogDialog(store) { dialog = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PointsPane(
    store: DoorsStore, query: String, onQuery: (String) -> Unit,
    selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val all = store.sortedPoints()
    val filtered = if (query.isBlank()) all else all.filter { it.name.contains(query, ignoreCase = true) || it.id.toString() == query.trim() }
    val controlled = filtered.filter { store.canControl(it.id) }
    val others = filtered.filterNot { store.canControl(it.id) }

    Column(modifier) {
        OutlinedTextField(
            query, onQuery, Modifier.fillMaxWidth().padding(16.dp, 12.dp),
            placeholder = { Text("Название или ID") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, shape = RoundedCornerShape(28.dp),
        )
        if (selected == null) store.lastError?.let { Box(Modifier.padding(horizontal = 16.dp)) { ErrorLine(it) } }
        PullToRefreshBox(isRefreshing = store.phase == Phase.WORKING, onRefresh = { scope.launch { store.refresh() } }, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (controlled.isNotEmpty()) {
                    item { SectionHeader("С управлением") }
                    items(controlled, key = { "c${it.id}" }) { PointRow(it, true, it.id == selected) { onSelect(it.id) } }
                }
                item { SectionHeader(if (controlled.isEmpty()) "Точки доступа" else "Только просмотр") }
                items(others, key = { "o${it.id}" }) { PointRow(it, false, it.id == selected) { onSelect(it.id) } }
                item {
                    val online = store.points.count { it.state.isOnline }
                    val time = store.lastRefresh?.let { " · обновлено " + SimpleDateFormat("HH:mm:ss", Locale("ru")).format(Date(it)) } ?: ""
                    Text(
                        "Всего ${store.points.size}, онлайн $online$time",
                        Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(), Modifier.padding(20.dp, 14.dp, 20.dp, 6.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun stateColor(s: ApState) = when (s) {
    ApState.Normal -> Color(0xFF2EAD52)
    ApState.Unlocked -> Color(0xFFF08C00)
    ApState.Locked -> Color(0xFFE5383B)
    ApState.Offline -> Color(0xFF8E8E93)
    is ApState.Other -> Color(0xFF8A5CF5)
}

@Composable
fun StateChip(s: ApState) {
    val c = stateColor(s)
    Text(
        s.title, Modifier.background(c.copy(alpha = 0.15f), RoundedCornerShape(50)).padding(10.dp, 4.dp),
        color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun PointRow(p: AccessPoint, controllable: Boolean, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).background(bg, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(12.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (p.sensor == DoorSensor.OPENED) Icons.Filled.LockOpen else Icons.Filled.MeetingRoom, null,
            Modifier.size(30.dp), tint = if (p.state.isOnline) MaterialTheme.colorScheme.primary else Color(0xFF8E8E93),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateChip(p.state)
                Spacer(Modifier.width(8.dp))
                Text("ID ${p.id} · дверь ${p.sensor.title}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (controllable) Icon(Icons.Filled.TouchApp, "С управлением", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun EmptyDetail() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.MeetingRoom, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text("Выберите точку доступа слева", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PointDetail(store: DoorsStore, p: AccessPoint, onBack: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var dir by rememberSaveable(p.id) { mutableStateOf(PassDirection.ENTRY) }
    var confirmOpen by remember(p.id) { mutableStateOf(false) }
    var confirmEnable by remember(p.id) { mutableStateOf(false) }
    val busy = store.busyPointId == p.id

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (onBack != null) {
            TextButton(onBack, contentPadding = PaddingValues(start = 0.dp, end = 12.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Spacer(Modifier.width(8.dp))
                Text("Все точки доступа")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            StateChip(p.state)
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    InfoCell("Датчик двери", p.sensor.title)
                    InfoCell("ID", p.id.toString())
                    InfoCell("Зоны", "${p.zoneA} → ${p.zoneB}")
                }
                InfoCell("Ответ сервера", p.rawState.ifEmpty { "—" })
            }
        }
        if (store.canControl(p.id)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Управление", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        PassDirection.entries.forEachIndexed { i, d ->
                            SegmentedButton(dir == d, { dir = d }, SegmentedButtonDefaults.itemShape(i, PassDirection.entries.size)) { Text(d.title) }
                        }
                    }
                    Button(
                        onClick = { confirmOpen = true }, enabled = !busy && store.busyPointId == null && p.state.isOnline,
                        modifier = Modifier.fillMaxWidth().height(80.dp), shape = RoundedCornerShape(18.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else {
                            Icon(Icons.Filled.LockOpen, null)
                            Spacer(Modifier.width(10.dp))
                            Text("Открыть на один проход", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        if (p.state.isOnline) "Сервер Sigur разрешит один проход через эту точку (команда ALLOWPASS). Действие записывается в журнал приложения и в журнал Sigur."
                        else "Точка не на связи с сервером, команда не пройдёт.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton({ store.setControl(p.id, false) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text("Выключить управление этой точкой")
                    }
                }
            }
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text("Управление этой точкой выключено: сейчас только просмотр.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton({ confirmEnable = true }) {
                        Icon(Icons.Filled.TouchApp, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Включить управление этой точкой")
                    }
                }
            }
        }
        store.lastError?.let { ErrorLine(it) }
    }

    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("Открыть «${p.name}»?") },
            text = { Text("Один проход, направление: ${dir.title.lowercase()}.") },
            confirmButton = { Button({ confirmOpen = false; scope.launch { store.allowPass(p, dir) } }) { Text("Открыть") } },
            dismissButton = { TextButton({ confirmOpen = false }) { Text("Отмена") } },
        )
    }
    if (confirmEnable) {
        AlertDialog(
            onDismissRequest = { confirmEnable = false },
            title = { Text("Разрешить открывать «${p.name}» с этого устройства?") },
            text = { Text("Появится кнопка «Открыть на один проход». Права оператора в Sigur при этом тоже действуют.") },
            confirmButton = { Button({ confirmEnable = false; store.setControl(p.id, true) }) { Text("Включить управление") } },
            dismissButton = { TextButton({ confirmEnable = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun InfoCell(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ErrorLine(text: String) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(10.dp))
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BannerHost(store: DoorsStore, modifier: Modifier) {
    val text = store.banner ?: return
    LaunchedEffect(text) { delay(3500); store.banner = null }
    Row(
        modifier.padding(24.dp).background(Color(0xFF2EAD52), RoundedCornerShape(50)).padding(20.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CheckCircle, null, tint = Color.White)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

// endregion

// region Камера точки

@Composable
fun CameraPane(store: DoorsStore, p: AccessPoint, modifier: Modifier, openEditor: Boolean = false) {
    var editing by remember(p.id) { mutableStateOf(openEditor) }
    val binding = store.camera(p.id)
    Box(modifier.background(Color.Black)) {
        if (binding == null) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Videocam, null, Modifier.size(72.dp), tint = Color.White.copy(alpha = 0.5f))
                Spacer(Modifier.height(16.dp))
                Text("К точке «${p.name}» камера не привязана", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("Укажите IP камеры: здесь будет постоянно открыт её второй поток.", color = Color.White.copy(alpha = 0.7f))
                Spacer(Modifier.height(20.dp))
                Button({ editing = true }) {
                    Icon(Icons.Filled.Videocam, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Привязать камеру")
                }
            }
        } else {
            val url = store.cameraUrl(p.id) ?: ""
            var status by remember(url) { mutableStateOf<VideoStatus>(VideoStatus.Connecting) }
            key(url) { LocalVideoRenderer.current(url, Modifier.fillMaxSize()) { status = it } }
            VideoStatusBadge(status, binding.label, Modifier.align(Alignment.TopStart).padding(16.dp))
            IconButton(
                { editing = true },
                Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)),
            ) { Icon(Icons.Filled.Edit, "Настроить камеру", tint = Color.White) }
        }
    }
    if (editing) CameraDialog(store, p) { editing = false }
}

@Composable
fun CameraDialog(store: DoorsStore, p: AccessPoint, onDismiss: () -> Unit) {
    val cur = store.camera(p.id)
    var host by remember { mutableStateOf(cur?.host ?: "") }
    var port by remember { mutableStateOf((cur?.port ?: 554).toString()) }
    var channel by remember { mutableStateOf(cur?.channel ?: "102") }
    var user by remember { mutableStateOf(cur?.user ?: "admin") }
    var password by remember { mutableStateOf("") }
    val hasPassword = store.hasCameraPassword(p.id)
    SidePanelDialog("Камера: ${p.name}", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(host, { host = it.trim() }, Modifier.weight(1f), label = { Text("IP камеры") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(port, { port = it.filter(Char::isDigit) }, Modifier.width(110.dp), label = { Text("RTSP-порт") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(channel, { channel = it.trim() }, Modifier.width(170.dp), label = { Text("Канал или путь") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(user, { user = it }, Modifier.weight(1f), label = { Text("Логин камеры") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.weight(1f), singleLine = true,
                    label = { Text(if (hasPassword) "Пароль (оставьте пустым — без изменений)" else "Пароль камеры") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            Text(
                "Канал 102 — второй (облегчённый) поток Hikvision; для ретранслятора укажите путь потока (например, zah-cam1). " +
                    "Пароль хранится зашифрованным на этом устройстве. " +
                    "Несколько неверных паролей подряд камера блокирует вход на 30 минут.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    {
                        store.setCamera(p.id, CameraBinding(host, port.toIntOrNull() ?: 554, channel.ifEmpty { "102" }, user.trim()), password)
                        onDismiss()
                    },
                    enabled = host.isNotBlank() && (hasPassword || password.isNotEmpty() || user.isBlank()),
                ) { Text("Сохранить") }
                if (cur != null) {
                    OutlinedButton({ store.removeCamera(p.id); onDismiss() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Отвязать камеру") }
                }
            }
        }
    }
}

// endregion

// region Настройки и журнал

@Composable
private fun SidePanelDialog(title: String, onDismiss: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.fillMaxWidth(0.62f).widthIn(max = 820.dp).heightIn(max = 680.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    actions()
                    TextButton(onDismiss) { Text("Готово") }
                }
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}

@Composable
fun SettingsDialog(store: DoorsStore, onDismiss: () -> Unit) {
    var ids by remember { mutableStateOf(store.settings.controlAllowedIds.joinToString(", ")) }
    SidePanelDialog("Настройки", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            InfoCell("Сервер", "${store.settings.host}:${store.settings.port}")
            InfoCell("Оператор", store.settings.user)
            OutlinedTextField(
                ids, { ids = it; store.updateControlAllowed(it) }, Modifier.fillMaxWidth(),
                label = { Text("Точки с управлением (ID через запятую)") }, singleLine = true,
                supportingText = { Text("Открывать можно только эти точки, остальные — только просмотр.") },
            )
            if (store.lastTrace.isNotEmpty()) {
                Text("Последний обмен с сервером", style = MaterialTheme.typography.titleSmall)
                store.lastTrace.take(12).forEach {
                    Text((if (it.sent) "→ " else "← ") + it.text, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (it.sent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedButton({ store.logout(); onDismiss() }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.AutoMirrored.Filled.Logout, null)
                Spacer(Modifier.width(8.dp))
                Text("Выйти и забыть пароль")
            }
            Text("Версия 0.2.1", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun LogDialog(store: DoorsStore, onDismiss: () -> Unit) {
    val fmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("ru")) }
    SidePanelDialog("Журнал", onDismiss, actions = {
        if (store.log.isNotEmpty()) TextButton({ store.clearLog() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Очистить") }
    }) {
        if (store.log.isEmpty()) {
            Text("Здесь появятся команды, отправленные с этого устройства.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(store.log) { e ->
                    Row(verticalAlignment = Alignment.Top) {
                        LogIcon(if (e.ok) Icons.Filled.CheckCircle else Icons.Filled.Error, if (e.ok) Color(0xFF2EAD52) else MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.pointName, fontWeight = FontWeight.Medium)
                            Text(e.action, style = MaterialTheme.typography.bodySmall)
                            if (!e.ok) Text(e.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogIcon(icon: ImageVector, tint: Color) = Icon(icon, null, tint = tint)

// endregion
