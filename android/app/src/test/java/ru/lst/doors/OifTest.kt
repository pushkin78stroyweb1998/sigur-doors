package ru.lst.doors

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ru.lst.doors.oif.ApState
import ru.lst.doors.oif.DoorSensor
import ru.lst.doors.oif.FakeTransport
import ru.lst.doors.oif.OifException
import ru.lst.doors.oif.OifProtocol
import ru.lst.doors.oif.OifSession
import ru.lst.doors.oif.PassDirection
import ru.lst.doors.oif.SocketTransport
import java.net.ServerSocket
import kotlin.concurrent.thread

class OifProtocolTest {
    @Test fun loginQuotesAndRedacts() {
        val cmd = OifProtocol.login("Иван Петров", "p\"ss")
        assertEquals("LOGIN 1.8 \"Иван Петров\" \"p\\\"ss\"", cmd)
        assertEquals("LOGIN 1.8 ***", OifProtocol.redacted(cmd))
        assertEquals(listOf("LOGIN", "1.8", "Иван Петров", "p\"ss"), OifProtocol.tokenize(cmd))
    }

    @Test fun allowPass() {
        assertEquals("ALLOWPASS 23 ANONYMOUS IN", OifProtocol.allowPass(23, PassDirection.ENTRY))
        assertEquals("ALLOWPASS 3 ANONYMOUS OUT", OifProtocol.allowPass(3, PassDirection.EXIT))
    }

    @Test fun parseRealReplies() {
        assertEquals(listOf(1, 2, 7), OifProtocol.parseApList("APLIST 1 2 7"))
        assertNull(OifProtocol.parseApList("ERROR"))
        val ap = OifProtocol.parseApInfo("APINFO ID 23 NAME \"Захарьевская вход\" ZONEA 0 ZONEB 0 STATE ONLINE_NORMAL OPENED")!!
        assertEquals(23, ap.id)
        assertEquals("Захарьевская вход", ap.name)
        assertEquals(ApState.Normal, ap.state)
        assertEquals(DoorSensor.OPENED, ap.sensor)
        val off = OifProtocol.parseApInfo("APINFO ID 1 NAME \"Точка доступа 1\" ZONEA 0 ZONEB 0 STATE OFFLINE UNKNOWN")!!
        assertFalse(off.state.isOnline)
        assertEquals("3071", OifProtocol.parseApInfo("APINFO ID 33 NAME \"3071 \" ZONEA 1 ZONEB 1 STATE ONLINE_NORMAL OPENED")!!.name)
        assertEquals(listOf(3, 17, 29), OifProtocol.parseIds("3, 17;17 x 29"))
    }

    /** Настоящий TCP-сокет против локальной имитации сервера. */
    @Test fun socketTransportAgainstLocalServer() {
        val server = ServerSocket(0)
        val t = thread {
            server.accept().use { c ->
                val r = c.getInputStream().bufferedReader(Charsets.UTF_8)
                val w = c.getOutputStream()
                fun reply(s: String) { w.write((s + "\r\n").toByteArray(Charsets.UTF_8)); w.flush() }
                while (true) {
                    val line = r.readLine() ?: break
                    when {
                        line.startsWith("LOGIN") -> reply(if (line == "LOGIN 1.8 \"ci-user\" \"ci pass\"") "OK" else "ERROR AUTH FAILED")
                        line == "GETAPLIST" -> reply("APLIST 23")
                        line == "GETAPINFO 23" -> reply("APINFO ID 23 NAME \"Захарьевская вход\" ZONEA 0 ZONEB 0 STATE ONLINE_NORMAL OPENED")
                        line == "ALLOWPASS 23 ANONYMOUS IN" -> reply("OK")
                        else -> reply("ERROR UNKNOWN")
                    }
                }
            }
        }
        val s = OifSession(SocketTransport(), 3000)
        s.open("127.0.0.1", server.localPort, "ci-user", "ci pass")
        val pts = s.accessPoints()
        assertEquals("Захарьевская вход", pts.single().name)
        s.allowPass(23, PassDirection.ENTRY)
        s.close()
        t.join(3000)
        server.close()
        assertEquals("LOGIN 1.8 ***", s.trace.first().text)
    }

    @Test fun closedPortFails() {
        val port = ServerSocket(0).use { it.localPort }
        try {
            OifSession(SocketTransport(), 2000).open("127.0.0.1", port, "x", "y")
            throw AssertionError("должно упасть")
        } catch (e: OifException.Connection) { /* ок */ }
    }
}

@RunWith(RobolectricTestRunner::class)
class DoorsStoreTest {
    private fun store(fake: FakeTransport, allowed: List<Int> = listOf(3)): Pair<DoorsStore, MemorySecrets> {
        val secrets = MemorySecrets()
        val st = DoorsStore({ fake }, MemorySettings(ServerSettings("h", 3312, "demo", true, allowed)), secrets, Dispatchers.Unconfined) { 0L }
        return st to secrets
    }

    @Test fun loginLoadsPointsAndRemembers() = runBlocking {
        val fake = FakeTransport()
        val (s, secrets) = store(fake)
        s.login("h", 3312, "demo", "demo", true)
        assertEquals(Phase.READY, s.phase)
        assertEquals(fake.points.size, s.points.size)
        assertEquals("demo", secrets.values["demo@h:3312"])
        assertTrue(fake.closed)
        assertEquals("LOGIN 1.8 ***", s.lastTrace.first().text)
    }

    @Test fun wrongPassword() = runBlocking {
        val (s, secrets) = store(FakeTransport())
        s.login("h", 3312, "demo", "bad", true)
        assertEquals(Phase.LOGGED_OUT, s.phase)
        assertTrue(secrets.values.isEmpty())
        assertTrue(s.lastError!!.contains("AUTH FAILED"))
    }

    @Test fun allowPassOnlyAllowed() = runBlocking {
        val fake = FakeTransport()
        val (s, _) = store(fake, emptyList())
        s.login("h", 3312, "demo", "demo", false)
        val p = s.points.first { it.id == 3 }
        assertFalse(s.allowPass(p, PassDirection.ENTRY))
        assertFalse(fake.received.any { it.startsWith("ALLOWPASS") })
        s.setControl(3, true)
        assertTrue(s.allowPass(p, PassDirection.ENTRY))
        assertTrue("ALLOWPASS 3 ANONYMOUS IN" in fake.received)
        assertTrue(s.log.first().ok)
        s.setControl(3, false)
        assertFalse(s.canControl(3))
    }

    @Test fun offlineErrorLogged() = runBlocking {
        val (s, _) = store(FakeTransport(), listOf(23))
        s.login("h", 3312, "demo", "demo", false)
        assertFalse(s.allowPass(s.points.first { it.id == 23 }, PassDirection.EXIT))
        assertTrue(s.log.first().detail.contains("ERROR AP OFFLINE"))
    }

    @Test fun cameraBindingUrlAndSecrets() {
        val (s, secrets) = store(FakeTransport())
        val b = CameraBinding("192.0.2.46", user = "admin")
        assertEquals("rtsp://admin:p%40ss%3Aw%2Fd%20x@192.0.2.46:554/Streaming/Channels/102", b.rtspUrl("p@ss:w/d x"))
        assertEquals("rtsp://admin@192.0.2.46:554/Streaming/Channels/102", b.safeUrl)
        s.setCamera(3, b, "secret")
        assertEquals("secret", secrets.values["camera:3"])
        assertTrue(s.cameraUrl(3)!!.contains(":secret@"))
        s.setCamera(3, b.copy(channel = "101"), "")
        assertEquals("secret", secrets.values["camera:3"])
        assertTrue(s.cameraUrl(3)!!.endsWith("/Streaming/Channels/101"))
        val relay = CameraBinding("192.0.2.69", 8554, "zah-cam1", "tablet")
        assertEquals("rtsp://tablet:pw@192.0.2.69:8554/zah-cam1", relay.rtspUrl("pw"))
        assertEquals("192.0.2.69/zah-cam1", relay.label)
        assertEquals("/zah-cam1", CameraBinding("h", channel = "/zah-cam1").path)
        s.removeCamera(3)
        assertNull(s.cameraUrl(3))
        assertNull(secrets.values["camera:3"])
    }

    @Test fun connectionFailure() = runBlocking {
        val (s, _) = store(FakeTransport(failConnect = true))
        s.login("h", 3312, "demo", "demo", false)
        assertEquals(Phase.LOGGED_OUT, s.phase)
        assertTrue(s.lastError!!.startsWith("Не удалось подключиться"))
    }
}
