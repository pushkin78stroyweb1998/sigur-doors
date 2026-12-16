package ru.lst.doors.oif

// Текстовый протокол интеграции Sigur OIF (TCP, по умолчанию 3312).
// Проверено на сервере 1.6.8: LOGIN 1.8 "логин" "пароль" -> OK; GETAPLIST; GETAPINFO <id>;
// ALLOWPASS <id> ANONYMOUS IN|OUT -> OK (дверь открылась, подтверждено на объекте).

enum class PassDirection(val wire: String, val title: String) {
    ENTRY("IN", "Вход"), EXIT("OUT", "Выход")
}

sealed class ApState(val title: String) {
    data object Normal : ApState("Обычный режим")
    data object Unlocked : ApState("Разблокирована")
    data object Locked : ApState("Заблокирована")
    data object Offline : ApState("Нет связи")
    data class Other(val raw: String) : ApState(raw)

    val isOnline: Boolean get() = this != Offline

    companion object {
        fun parse(raw: String): ApState = when (raw) {
            "ONLINE_NORMAL" -> Normal
            "ONLINE_UNLOCKED" -> Unlocked
            "ONLINE_LOCKED" -> Locked
            "OFFLINE" -> Offline
            else -> Other(raw)
        }
    }
}

enum class DoorSensor(val title: String) {
    CLOSED("закрыта"), OPENED("открыта"), UNKNOWN("датчик неизвестен");

    companion object {
        fun parse(raw: String) = when (raw) {
            "CLOSED" -> CLOSED
            "OPENED" -> OPENED
            else -> UNKNOWN
        }
    }
}

data class AccessPoint(
    val id: Int,
    val name: String,
    val zoneA: Int,
    val zoneB: Int,
    val state: ApState,
    val sensor: DoorSensor,
    val rawState: String,
)

sealed class OifException(message: String) : Exception(message) {
    class Connection(why: String) : OifException("Не удалось подключиться: $why")
    class Timeout : OifException("Сервер не ответил вовремя")
    class LoginRejected(val reply: String) : OifException("Вход отклонён сервером: $reply")
    class UnexpectedReply(val command: String, val reply: String) : OifException("Команда $command: сервер ответил «$reply»")
    class NotAllowed(val id: Int) : OifException("Управление точкой $id не разрешено в настройках приложения")
}

object OifProtocol {
    const val VERSION = "1.8"

    fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    fun login(user: String, password: String) = "LOGIN $VERSION ${quote(user)} ${quote(password)}"
    const val GET_AP_LIST = "GETAPLIST"
    fun getApInfo(id: Int) = "GETAPINFO $id"
    fun allowPass(id: Int, dir: PassDirection) = "ALLOWPASS $id ANONYMOUS ${dir.wire}"

    /** Пароль никогда не попадает в журнал. */
    fun redacted(command: String) = if (command.startsWith("LOGIN ")) "LOGIN $VERSION ***" else command

    fun isOk(reply: String) = reply == "OK" || reply.startsWith("OK ")

    fun parseApList(reply: String): List<Int>? {
        val parts = reply.split(' ').filter { it.isNotEmpty() }
        if (parts.firstOrNull() != "APLIST") return null
        return parts.drop(1).mapNotNull { it.toIntOrNull() }
    }

    /** APINFO ID 2 NAME "Турникет" ZONEA 0 ZONEB 0 STATE ONLINE_NORMAL CLOSED */
    fun parseApInfo(reply: String): AccessPoint? {
        val t = tokenize(reply)
        if (t.firstOrNull() != "APINFO") return null
        var id: Int? = null
        var name = ""
        var zoneA = 0
        var zoneB = 0
        var stateRaw = ""
        var sensorRaw = ""
        var i = 1
        while (i < t.size) {
            val next = t.getOrElse(i + 1) { "" }
            when (t[i]) {
                "ID" -> { id = next.toIntOrNull(); i += 2 }
                "NAME" -> { name = next; i += 2 }
                "ZONEA" -> { zoneA = next.toIntOrNull() ?: 0; i += 2 }
                "ZONEB" -> { zoneB = next.toIntOrNull() ?: 0; i += 2 }
                "STATE" -> { stateRaw = next; sensorRaw = t.getOrElse(i + 2) { "" }; i += 3 }
                else -> i += 1
            }
        }
        val apId = id ?: return null
        val trimmed = name.trim()
        return AccessPoint(
            id = apId,
            name = trimmed.ifEmpty { "Точка $apId" },
            zoneA = zoneA, zoneB = zoneB,
            state = ApState.parse(stateRaw),
            sensor = DoorSensor.parse(sensorRaw),
            rawState = listOf(stateRaw, sensorRaw).filter { it.isNotEmpty() }.joinToString(" "),
        )
    }

    fun tokenize(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var escaped = false
        var has = false
        for (ch in s) {
            if (escaped) { cur.append(ch); escaped = false; continue }
            if (ch == '\\' && inQuotes) { escaped = true; continue }
            if (ch == '"') { inQuotes = !inQuotes; has = true; continue }
            if (ch == ' ' && !inQuotes) {
                if (has) { out += cur.toString(); cur.clear(); has = false }
                continue
            }
            cur.append(ch); has = true
        }
        if (has) out += cur.toString()
        return out
    }

    /** "3, 17;17 x" -> [3, 17] */
    fun parseIds(text: String): List<Int> =
        text.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.distinct()
}
