package ru.lst.doors

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.lst.doors.oif.AccessPoint
import ru.lst.doors.oif.LineTransport
import ru.lst.doors.oif.OifException
import ru.lst.doors.oif.OifProtocol
import ru.lst.doors.oif.OifSession
import ru.lst.doors.oif.PassDirection
import ru.lst.doors.oif.TraceLine

/**
 * Камера, привязанная к точке доступа (RTSP).
 * [channel] — номер канала Hikvision (102 = второй поток → /Streaming/Channels/102)
 * или произвольный путь потока (например, zah-cam1 у ретранслятора регистратора).
 */
data class CameraBinding(
    val host: String,
    val port: Int = 554,
    val channel: String = "102",
    val user: String = "admin",
) {
    private val isChannelNumber get() = channel.isNotEmpty() && channel.all(Char::isDigit)
    val path get() = if (isChannelNumber) "/Streaming/Channels/$channel" else "/" + channel.trim().trimStart('/')
    val label get() = if (isChannelNumber) "$host · канал $channel" else "$host$path"

    /** rtsp://user:pass@host:port/Streaming/Channels/102 — логин и пароль кодируются для URL. */
    fun rtspUrl(password: String): String {
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        val auth = if (user.isEmpty()) "" else enc(user) + (if (password.isEmpty()) "" else ":" + enc(password)) + "@"
        return "rtsp://$auth$host:$port$path"
    }

    /** Для показа на экране и в журнале — без пароля. */
    val safeUrl get() = "rtsp://${if (user.isEmpty()) "" else "$user@"}$host:$port$path"
}

data class ServerSettings(
    val host: String = "",
    val port: Int = 3312,
    val user: String = "",
    val rememberPassword: Boolean = true,
    val controlAllowedIds: List<Int> = emptyList(),
    val cameras: Map<Int, CameraBinding> = emptyMap(),
    val lastSelectedId: Int? = null,
) {
    val isComplete get() = host.isNotBlank() && user.isNotBlank() && port in 1..65535
    val account get() = "$user@$host:$port"
}

data class LogEntry(
    val time: Long,
    val pointId: Int,
    val pointName: String,
    val action: String,
    val ok: Boolean,
    val detail: String,
)

interface SettingsStorage {
    fun load(): ServerSettings?
    fun save(s: ServerSettings)
    fun loadLog(): List<LogEntry>
    fun saveLog(log: List<LogEntry>)
}

interface SecretStorage {
    fun load(account: String): String?
    fun save(account: String, password: String)
    fun delete(account: String)
}

class MemorySettings(var settings: ServerSettings? = null, var log: List<LogEntry> = emptyList()) : SettingsStorage {
    override fun load() = settings
    override fun save(s: ServerSettings) { settings = s }
    override fun loadLog() = log
    override fun saveLog(log: List<LogEntry>) { this.log = log }
}

class MemorySecrets : SecretStorage {
    val values = mutableMapOf<String, String>()
    override fun load(account: String) = values[account]
    override fun save(account: String, password: String) { values[account] = password }
    override fun delete(account: String) { values.remove(account) }
}

enum class Phase { LOGGED_OUT, WORKING, READY }

class DoorsStore(
    private val makeTransport: () -> LineTransport,
    private val storage: SettingsStorage,
    private val secrets: SecretStorage,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    var settings by mutableStateOf(storage.load() ?: ServerSettings()); private set
    var phase by mutableStateOf(Phase.LOGGED_OUT); private set
    var points by mutableStateOf<List<AccessPoint>>(emptyList()); private set
    var lastError by mutableStateOf<String?>(null)
    var banner by mutableStateOf<String?>(null)
    var lastRefresh by mutableStateOf<Long?>(null); private set
    var log by mutableStateOf(storage.loadLog()); private set
    var busyPointId by mutableStateOf<Int?>(null); private set
    var lastTrace by mutableStateOf<List<TraceLine>>(emptyList()); private set

    private var password: String =
        if (settings.rememberPassword && settings.user.isNotEmpty()) secrets.load(settings.account) ?: "" else ""

    val savedPasswordAvailable get() = password.isNotEmpty()

    fun canControl(id: Int) = id in settings.controlAllowedIds

    fun setControl(id: Int, enabled: Boolean) {
        val ids = settings.controlAllowedIds.filter { it != id } + if (enabled) listOf(id) else emptyList()
        settings = settings.copy(controlAllowedIds = ids)
        storage.save(settings)
    }

    fun camera(id: Int): CameraBinding? = settings.cameras[id]

    fun cameraUrl(id: Int): String? {
        val c = settings.cameras[id] ?: return null
        return c.rtspUrl(secrets.load(cameraAccount(id)) ?: "")
    }

    fun hasCameraPassword(id: Int) = !secrets.load(cameraAccount(id)).isNullOrEmpty()

    /** Пароль камеры хранится отдельно и зашифрованно; пустой пароль при изменении — оставить прежний. */
    fun setCamera(id: Int, binding: CameraBinding, password: String) {
        settings = settings.copy(cameras = settings.cameras + (id to binding))
        storage.save(settings)
        if (password.isNotEmpty()) secrets.save(cameraAccount(id), password)
    }

    fun removeCamera(id: Int) {
        settings = settings.copy(cameras = settings.cameras - id)
        storage.save(settings)
        secrets.delete(cameraAccount(id))
    }

    fun select(id: Int?) {
        if (settings.lastSelectedId == id) return
        settings = settings.copy(lastSelectedId = id)
        storage.save(settings)
    }

    private fun cameraAccount(id: Int) = "camera:$id"

    fun updateControlAllowed(text: String) {
        settings = settings.copy(controlAllowedIds = OifProtocol.parseIds(text))
        storage.save(settings)
    }

    /** Порядок: точки с управлением сверху, затем по названию. */
    fun sortedPoints(): List<AccessPoint> {
        val byName = points.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        return byName.filter { canControl(it.id) } + byName.filterNot { canControl(it.id) }
    }

    suspend fun login(host: String, port: Int, user: String, newPassword: String, remember: Boolean) {
        val s = settings.copy(host = host.trim(), port = port, user = user.trim(), rememberPassword = remember)
        if (!s.isComplete || newPassword.isEmpty()) {
            lastError = "Заполните адрес сервера, порт, логин и пароль"
            return
        }
        val oldAccount = settings.account
        settings = s
        password = newPassword
        if (refresh()) {
            storage.save(settings)
            secrets.delete(oldAccount)
            if (remember) secrets.save(settings.account, newPassword)
        } else {
            phase = Phase.LOGGED_OUT
        }
    }

    fun logout() {
        secrets.delete(settings.account)
        password = ""
        points = emptyList()
        phase = Phase.LOGGED_OUT
        lastError = null
    }

    suspend fun refresh(): Boolean {
        if (!settings.isComplete || password.isEmpty()) { phase = Phase.LOGGED_OUT; return false }
        val wasReady = phase == Phase.READY
        phase = Phase.WORKING
        lastError = null
        val session = OifSession(makeTransport())
        return try {
            val list = withContext(io) {
                session.open(settings.host, settings.port, settings.user, password)
                session.accessPoints()
            }
            points = list
            lastRefresh = now()
            phase = Phase.READY
            true
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            phase = if (wasReady) Phase.READY else Phase.LOGGED_OUT
            false
        } finally {
            withContext(io) { session.close() }
            lastTrace = session.trace.toList()
        }
    }

    /** Разовый проход (ALLOWPASS) — только для точек из списка разрешённых. */
    suspend fun allowPass(point: AccessPoint, dir: PassDirection): Boolean {
        if (!canControl(point.id)) {
            lastError = OifException.NotAllowed(point.id).message
            return false
        }
        busyPointId = point.id
        lastError = null
        val session = OifSession(makeTransport())
        var ok = false
        var detail: String
        try {
            val fresh = withContext(io) {
                session.open(settings.host, settings.port, settings.user, password)
                session.allowPass(point.id, dir)
                runCatching { session.accessPoint(point.id) }.getOrNull()
            }
            ok = true
            detail = "OK"
            if (fresh != null) points = points.map { if (it.id == fresh.id) fresh else it }
            banner = "«${point.name}»: разрешён проход (${dir.title.lowercase()})"
        } catch (e: Exception) {
            detail = e.message ?: e.javaClass.simpleName
            lastError = detail
        } finally {
            withContext(io) { session.close() }
            lastTrace = session.trace.toList()
            busyPointId = null
        }
        log = (listOf(LogEntry(now(), point.id, point.name, "Разовый проход: ${dir.title}", ok, detail)) + log).take(200)
        storage.saveLog(log)
        return ok
    }

    fun clearLog() {
        log = emptyList()
        storage.saveLog(log)
    }
}
