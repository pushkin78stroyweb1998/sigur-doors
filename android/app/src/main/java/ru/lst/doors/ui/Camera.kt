package ru.lst.doors.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** Состояние видеопотока для подписи поверх картинки. */
sealed class VideoStatus {
    data object Connecting : VideoStatus()
    data object Playing : VideoStatus()
    data class Error(val message: String, val retryInSec: Int) : VideoStatus()
}

/** Отрисовщик видео подменяется в скриншот-тестах (в Robolectric нет декодера). */
val LocalVideoRenderer = compositionLocalOf<@Composable (url: String, modifier: Modifier, onStatus: (VideoStatus) -> Unit) -> Unit> {
    { url, modifier, onStatus -> RtspVideo(url, modifier, onStatus) }
}

private const val RETRY_SEC = 3

/** Постоянно открытый RTSP-поток: малый буфер, RTP поверх TCP, автоповтор при обрыве, экран не гаснет. */
@OptIn(UnstableApi::class)
@Composable
fun RtspVideo(url: String, modifier: Modifier, onStatus: (VideoStatus) -> Unit) {
    val context = LocalContext.current
    var attempt by remember(url) { mutableIntStateOf(0) }
    var failed by remember(url) { mutableStateOf(false) }

    val player = remember(url) {
        ExoPlayer.Builder(context)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(500, 2000, 250, 250)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build().apply {
                volume = 0f
                playWhenReady = true
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> onStatus(VideoStatus.Playing)
                    Player.STATE_BUFFERING -> onStatus(VideoStatus.Connecting)
                    Player.STATE_ENDED -> { failed = true; onStatus(VideoStatus.Error("поток завершился", RETRY_SEC)) }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
                onStatus(VideoStatus.Error(describe(error), RETRY_SEC))
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, attempt) {
        failed = false
        onStatus(VideoStatus.Connecting)
        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(true)
            .setTimeoutMs(8_000)
            .createMediaSource(MediaItem.fromUri(url))
        player.setMediaSource(source)
        player.prepare()
    }

    LaunchedEffect(failed) {
        if (failed) {
            delay(RETRY_SEC * 1000L)
            attempt++
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                this.player = player
            }
        },
        update = { it.player = player },
        modifier = modifier.background(Color.Black),
    )
}

private fun describe(e: PlaybackException): String {
    val text = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it.message }.joinToString(" · ")
    return when {
        "401" in text -> "камера отклонила логин или пароль"
        "Timeout" in text || "timed out" in text.lowercase() -> "камера не отвечает"
        "ECONNREFUSED" in text || "refused" in text.lowercase() -> "порт RTSP закрыт"
        "EHOSTUNREACH" in text || "ENETUNREACH" in text -> "камера недоступна из этой сети"
        else -> e.errorCodeName.lowercase().replace('_', ' ')
    }
}

@Composable
fun VideoStatusBadge(status: VideoStatus, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(14.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (status) {
            VideoStatus.Playing -> Box(Modifier.size(10.dp).background(Color(0xFFE5383B), RoundedCornerShape(50)))
            VideoStatus.Connecting -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
            is VideoStatus.Error -> Box(Modifier.size(10.dp).background(Color(0xFFF08C00), RoundedCornerShape(50)))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                when (status) {
                    VideoStatus.Playing -> "В эфире"
                    VideoStatus.Connecting -> "Подключение…"
                    is VideoStatus.Error -> "Нет видео: ${status.message}. Повтор через ${status.retryInSec} с"
                },
                color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            )
            Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Заглушка для скриншотов: тёмный кадр с подписью вместо живого видео. */
@Composable
fun DemoVideo(modifier: Modifier) {
    Box(modifier.background(Color(0xFF1B2430)), contentAlignment = Alignment.Center) {
        Text("Видео с камеры (в тестах — заглушка)", color = Color.White.copy(alpha = 0.6f))
    }
}

@Composable
fun FillBox(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) { content() }
