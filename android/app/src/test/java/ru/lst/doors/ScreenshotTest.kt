package ru.lst.doors

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.lst.doors.oif.FakeTransport
import ru.lst.doors.oif.PassDirection
import ru.lst.doors.ui.DemoVideo
import ru.lst.doors.ui.DoorsTheme
import ru.lst.doors.ui.LocalVideoRenderer
import ru.lst.doors.ui.VideoStatus
import ru.lst.doors.ui.LoginScreen
import ru.lst.doors.ui.MainScreen

/** Скриншоты под Galaxy Tab S8 в альбомной ориентации (≈1280×800 dp). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun loggedIn(allowed: List<Int> = listOf(3)): DoorsStore = runBlocking {
        val s = DoorsStore({ FakeTransport() }, MemorySettings(ServerSettings("sigur.local", 3312, "demo", true, allowed)),
            MemorySecrets(), Dispatchers.Unconfined) { 1_797_400_000_000L }
        s.login("sigur.local", 3312, "demo", "demo", false)
        s
    }

    /** Тема + заглушка видео вместо RTSP-плеера. */
    @Composable
    private fun T(dark: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalVideoRenderer provides { _, m, onStatus -> onStatus(VideoStatus.Playing); DemoVideo(m) }) {
            DoorsTheme(dark, content)
        }
    }

    private fun withCamera(s: DoorsStore): DoorsStore {
        s.setCamera(3, CameraBinding("192.0.2.46"), "demo-pass")
        return s
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/shots/$name.png")

    @Test fun login() {
        val s = DoorsStore({ FakeTransport() }, MemorySettings(ServerSettings("192.0.2.10", 3312, "operator")), MemorySecrets(), Dispatchers.Unconfined)
        compose.setContent { DoorsTheme(false) { LoginScreen(s) } }
        shot("light_login")
    }

    @Test fun listEmptyDetail() {
        val s = loggedIn()
        compose.setContent { T(false) { MainScreen(s) } }
        shot("light_list")
    }

    @Test fun detailControl() {
        val s = withCamera(loggedIn())
        compose.setContent { T(false) { MainScreen(s, initialSelected = 3) } }
        shot("light_detail")
    }

    @Test fun detailControlDark() {
        val s = withCamera(loggedIn())
        compose.setContent { T(true) { MainScreen(s, initialSelected = 3) } }
        shot("dark_detail")
    }

    @Test fun detailReadOnly() {
        val s = loggedIn()
        compose.setContent { T(false) { MainScreen(s, initialSelected = 17) } }
        shot("light_detail_readonly")
    }

    @Test fun afterOpen() {
        val s = withCamera(loggedIn())
        runBlocking { s.allowPass(s.points.first { it.id == 3 }, PassDirection.ENTRY) }
        compose.setContent { T(false) { MainScreen(s, initialSelected = 3) } }
        shot("light_after_open")
    }

    @Test fun cameraDialog() {
        val s = loggedIn()
        compose.setContent { T(false) { MainScreen(s, initialSelected = 17, initialDialog = "camera") } }
        compose.waitForIdle()
        captureScreenRoboImage("build/shots/light_camera_dialog.png")
    }

    @Test fun settingsDialog() {
        val s = loggedIn()
        compose.setContent { T(false) { MainScreen(s, initialSelected = 3, initialDialog = "settings") } }
        compose.waitForIdle()
        captureScreenRoboImage("build/shots/light_settings.png")
    }

    @Test fun logDialog() {
        val s = loggedIn()
        runBlocking {
            s.allowPass(s.points.first { it.id == 3 }, PassDirection.ENTRY)
            s.setControl(23, true)
            s.allowPass(s.points.first { it.id == 23 }, PassDirection.EXIT)
        }
        s.banner = null
        compose.setContent { T(true) { MainScreen(s, initialSelected = 3, initialDialog = "log") } }
        compose.waitForIdle()
        captureScreenRoboImage("build/shots/dark_log.png")
    }
}
