package dev.lantern

import android.graphics.Color
import android.graphics.Typeface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import dev.lantern.core.MediaEntry
import kotlin.concurrent.thread

private fun buildPlayer(context: android.content.Context, entry: MediaEntry): ExoPlayer {
    val app = context.app
    val source = if (entry.isTorrent) {
        DataSource.Factory {
            RoutingDataSource(TorrentDataSource(app.torrents, entry), app.media.dataSource.createDataSource())
        }
    } else app.media.dataSource
    val player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(source))
        .build()
    // A downloaded stream must replay with the same tracks that were saved.
    val saved = if (entry.isTorrent) null else app.media.manager.downloadIndex.getDownload(entry.url)
    val item = saved?.request?.toMediaItem()?.buildUpon()
        ?.setSubtitleConfigurations(entry.subtitleConfigurations())?.build()
    player.setMediaItem(item ?: entry.toMediaItem())
    player.seekTo(app.library.resumeAt(entry.url))
    return player
}

private fun PlayerView.applyCaptions(s: Settings) {
    subtitleView?.apply {
        setApplyEmbeddedStyles(false)
        setFractionalTextSize(0.0533f * s.subScale)
        setBottomPaddingFraction(s.subBottom)
        setStyle(
            CaptionStyleCompat(
                s.subColor, s.subBackground, Color.TRANSPARENT, s.subEdge, Color.BLACK,
                if (s.subBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT,
            )
        )
    }
}

@Composable
fun PlayerScreen(entry: MediaEntry) {
    val context = LocalContext.current
    val settings = context.app.store.settings.value
    var error by remember(entry) { mutableStateOf<String?>(null) }
    var buffering by remember(entry) { mutableStateOf(true) }
    val player = remember(entry) { buildPlayer(context, entry) }

    DisposableEffect(player) {
        val window = (context as ComponentActivity).window
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onPlayerError(e: PlaybackException) { error = e.cause?.message ?: e.message }
        })
        player.prepare()
        player.playWhenReady = true
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars.show(WindowInsetsCompat.Type.systemBars())
            context.app.library.record(entry, player.currentPosition, player.duration)
            player.release()
            if (entry.isTorrent) thread { context.app.torrents.release(entry.url) }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        context.app.library.record(entry, player.currentPosition, player.duration)
        player.pause()
    }

    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    this.player = player
                    setShowSubtitleButton(true)
                    applyCaptions(settings)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val status = error ?: if (buffering && entry.isTorrent) "Connecting to peers…" else null
        if (status != null) {
            Text(status, Modifier.align(Alignment.TopCenter).padding(48.dp), androidx.compose.ui.graphics.Color.White)
        }
    }
}
