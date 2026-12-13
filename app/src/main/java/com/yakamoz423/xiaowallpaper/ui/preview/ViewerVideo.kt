package com.yakamoz423.xiaowallpaper.ui.preview

import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.yakamoz423.xiaowallpaper.AppContainer
import com.yakamoz423.xiaowallpaper.R
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.media.Mp4Remuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** Online media for a video page, fetched with [headers]; [audio] is null for silent videos. */
data class ViewerStream(val video: String, val audio: String?, val headers: Map<String, String>)

/** Online playback of a Bilibili item (`bili:BV…`) at the download quality setting. */
fun AppContainer.biliStream(sourceKey: String): suspend () -> ViewerStream = {
    val playback = bilibili.resolvePlayback(BilibiliClient.bvidOf(sourceKey), settings.current().videoQuality.qn)
    ViewerStream(playback.video.url, playback.audio?.url, BilibiliClient.STREAM_HEADERS)
}

/**
 * Plays [file], or [stream] when there is no file. For a file without sound, while audible the
 * stream's audio track is merged in; if it cannot be had the file plays on silently.
 */
@Composable
internal fun VideoPlayer(
    file: String?,
    stream: (suspend () -> ViewerStream)?,
    crop: Boolean,
    muted: Boolean,
    onRenderingChange: (Boolean) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    val latestFile by rememberUpdatedState(file)
    val latestStream by rememberUpdatedState(stream)
    val latestOnRenderingChange by rememberUpdatedState(onRenderingChange)
    val latestOnError by rememberUpdatedState(onError)
    var streamFailed by remember { mutableStateOf(false) }
    val failStream = { message: String ->
        streamFailed = true
        latestOnError(if (latestFile != null) "无法获取声音：$message" else "在线播放失败：$message")
    }

    // Only files downloaded before downloads carried sound need it streamed; null while checking.
    val fileSilent by produceState<Boolean?>(null, file, stream != null) {
        value = file?.takeIf { stream != null }?.let { withContext(Dispatchers.IO) { !Mp4Remuxer.hasAudio(context, it) } } ?: false
    }
    val wantsStream = stream != null && !streamFailed && (file == null || (!muted && fileSilent == true))
    // Kept once fetched, so muting again does not restart playback.
    val resolved by produceState<ViewerStream?>(null, wantsStream) {
        if (!wantsStream || value != null) return@produceState
        value = try {
            latestStream?.invoke()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failStream(e.message ?: e.javaClass.simpleName)
            null
        }
    }
    val online = resolved.takeUnless { streamFailed }
    val media = when {
        fileSilent == null -> null
        // While the sound is being fetched the cover stays, rather than starting silently and
        // restarting once it arrives; a player already going keeps on.
        online == null -> file?.takeUnless { wantsStream }?.let { PlayerMedia(MediaRef.uri(it)) }
        file != null -> PlayerMedia(MediaRef.uri(file), online.audio?.toUri(), online.headers)
        else -> PlayerMedia(online.video.toUri(), online.audio?.toUri(), online.headers)
    }

    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() = latestOnRenderingChange(true)

            override fun onPlayerError(error: PlaybackException) {
                if (resolved != null && !streamFailed) failStream(error.errorCodeName) else latestOnError("无法播放：${error.errorCodeName}")
            }
        })
        onDispose {
            player.release()
            latestOnRenderingChange(false)
        }
    }
    LaunchedEffect(player, media) {
        if (media == null) return@LaunchedEffect
        player.setMediaSource(media.source(context), player.currentPosition)
        player.prepare()
    }
    // Pauses while the app is in the background.
    LifecycleStartEffect(player) {
        player.playWhenReady = true
        onStopOrDispose { player.playWhenReady = false }
    }
    LaunchedEffect(player, muted) {
        player.volume = if (muted) 0f else 1f
        // Take audio focus, pausing other apps' playback, only while actually audible.
        player.setAudioAttributes(MOVIE_AUDIO, !muted)
    }
    AndroidView(
        factory = { ctx -> LayoutInflater.from(ctx).inflate(R.layout.viewer_player, null) as PlayerView },
        update = {
            it.player = player
            it.resizeMode = if (crop) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** A video with an optional separate sound track; [headers] go with online requests. */
private data class PlayerMedia(val video: Uri, val audio: Uri? = null, val headers: Map<String, String> = emptyMap()) {
    @OptIn(UnstableApi::class)
    fun source(context: Context): MediaSource {
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers)
        val factory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context, http))
        val parts = listOfNotNull(video, audio).map { factory.createMediaSource(MediaItem.fromUri(it)) }
        return parts.singleOrNull() ?: MergingMediaSource(*parts.toTypedArray())
    }
}

private val MOVIE_AUDIO = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
    .build()
