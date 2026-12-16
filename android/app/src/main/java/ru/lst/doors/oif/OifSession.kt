package ru.lst.doors.oif

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Построчный транспорт: на устройстве — TCP-сокет, в тестах и демо — FakeTransport. Вызывать из IO-потока. */
interface LineTransport {
    fun connect(host: String, port: Int, timeoutMs: Int)
    fun send(line: String)
    fun readLine(timeoutMs: Int): String
    fun close()
}

class SocketTransport : LineTransport {
    private var socket: Socket? = null
    private var reader: BufferedReader? = null
    private var out: OutputStream? = null

    override fun connect(host: String, port: Int, timeoutMs: Int) {
        try {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.tcpNoDelay = true
            socket = s
            reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            out = s.getOutputStream()
        } catch (e: SocketTimeoutException) {
            throw OifException.Connection("истекло время ожидания")
        } catch (e: Exception) {
            throw OifException.Connection(e.message ?: e.javaClass.simpleName)
        }
    }

    override fun send(line: String) {
        val o = out ?: throw OifException.Connection("нет соединения")
        try {
            o.write((line + "\r\n").toByteArray(Charsets.UTF_8))
            o.flush()
        } catch (e: Exception) {
            throw OifException.Connection(e.message ?: "ошибка отправки")
        }
    }

    override fun readLine(timeoutMs: Int): String {
        val r = reader ?: throw OifException.Connection("нет соединения")
        socket?.soTimeout = timeoutMs
        return try {
            r.readLine()?.trimEnd('\r') ?: throw OifException.Connection("сервер закрыл соединение")
        } catch (e: SocketTimeoutException) {
            throw OifException.Timeout()
        }
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null; reader = null; out = null
    }
}

data class TraceLine(val sent: Boolean, val text: String)

/** Одна сессия OIF: подключиться, войти, выполнить команды, закрыть. Блокирующая — вызывать в Dispatchers.IO. */
class OifSession(private val transport: LineTransport, private val timeoutMs: Int = 10_000) {
    val trace = mutableListOf<TraceLine>()

    fun open(host: String, port: Int, user: String, password: String) {
        transport.connect(host, port, timeoutMs)
        val reply = request(OifProtocol.login(user, password))
        if (!OifProtocol.isOk(reply)) {
            close()
            throw OifException.LoginRejected(reply)
        }
    }

    fun request(command: String): String {
        trace += TraceLine(true, OifProtocol.redacted(command))
        transport.send(command)
        val reply = transport.readLine(timeoutMs)
        trace += TraceLine(false, reply)
        return reply
    }

    fun accessPoints(): List<AccessPoint> {
        val list = request(OifProtocol.GET_AP_LIST)
        val ids = OifProtocol.parseApList(list) ?: throw OifException.UnexpectedReply(OifProtocol.GET_AP_LIST, list)
        return ids.mapNotNull { OifProtocol.parseApInfo(request(OifProtocol.getApInfo(it))) }
    }

    fun accessPoint(id: Int): AccessPoint {
        val cmd = OifProtocol.getApInfo(id)
        val r = request(cmd)
        return OifProtocol.parseApInfo(r) ?: throw OifException.UnexpectedReply(cmd, r)
    }

    fun allowPass(id: Int, dir: PassDirection) {
        val cmd = OifProtocol.allowPass(id, dir)
        val r = request(cmd)
        if (!OifProtocol.isOk(r)) throw OifException.UnexpectedReply(cmd, r)
    }

    fun close() = transport.close()
}

/** Имитация сервера Sigur для демо-режима и тестов. Реальных адресов и названий нет. */
class FakeTransport(
    private val user: String = "demo",
    private val password: String = "demo",
    var failConnect: Boolean = false,
) : LineTransport {
    data class Point(val id: Int, val name: String, val state: String, val sensor: String)

    val points = mutableListOf(
        Point(3, "Тестовая дверь", "ONLINE_NORMAL", "CLOSED"),
        Point(2, "Турникет, главный вход", "ONLINE_NORMAL", "CLOSED"),
        Point(10, "201 Отдел персонала", "ONLINE_NORMAL", "CLOSED"),
        Point(19, "401 Маркетинг", "ONLINE_UNLOCKED", "OPENED"),
        Point(17, "Стеклянная дверь у охраны", "ONLINE_NORMAL", "CLOSED"),
        Point(23, "Склад, вход", "OFFLINE", "UNKNOWN"),
        Point(31, "402 Тендерный отдел", "ONLINE_NORMAL", "CLOSED"),
        Point(38, "Турникет, склад", "ONLINE_NORMAL", "CLOSED"),
    )
    val received = mutableListOf<String>()
    var closed = false
        private set
    private var connected = false
    private var logged = false
    private val pending = ArrayDeque<String>()

    override fun connect(host: String, port: Int, timeoutMs: Int) {
        if (failConnect) throw OifException.Connection("сервер недоступен")
        connected = true; closed = false; logged = false
    }

    override fun send(line: String) {
        if (!connected) throw OifException.Connection("нет соединения")
        received += line
        pending.addLast(reply(line))
    }

    override fun readLine(timeoutMs: Int): String {
        if (!connected) throw OifException.Connection("нет соединения")
        return pending.removeFirstOrNull() ?: throw OifException.Timeout()
    }

    override fun close() { connected = false; closed = true }

    private fun reply(line: String): String {
        val t = OifProtocol.tokenize(line)
        val cmd = t.firstOrNull() ?: return "ERROR EMPTY"
        if (cmd == "LOGIN") {
            logged = t.size >= 4 && t[2] == user && t[3] == password
            return if (logged) "OK" else "ERROR AUTH FAILED"
        }
        if (!logged) return "ERROR NOT AUTHORIZED"
        val p = t.getOrNull(1)?.toIntOrNull()?.let { id -> points.firstOrNull { it.id == id } }
        return when (cmd) {
            "GETAPLIST" -> "APLIST " + points.joinToString(" ") { it.id.toString() }
            "GETAPINFO" -> p?.let { "APINFO ID ${it.id} NAME ${OifProtocol.quote(it.name)} ZONEA 0 ZONEB 0 STATE ${it.state} ${it.sensor}" } ?: "ERROR NO SUCH AP"
            "ALLOWPASS" -> when {
                p == null -> "ERROR NO SUCH AP"
                p.state == "OFFLINE" -> "ERROR AP OFFLINE"
                else -> "OK"
            }
            else -> "ERROR UNKNOWN COMMAND"
        }
    }
}
