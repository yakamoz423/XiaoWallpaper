package com.yakamoz423.xiaowallpaper.wallpaper.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Handler
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.media.MediaRef

/** One piece of content on screen. All methods must be called on the GL thread. */
sealed interface Layer {
    /** True once there is something to draw. */
    val ready: Boolean
    /** Width / height of the content as displayed. */
    val aspect: Float
    fun draw(quad: QuadRenderer, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float)
    fun setPlaying(playing: Boolean) {}
    fun release()
}

class ImageLayer(bitmap: Bitmap) : Layer {
    private val texture = QuadRenderer.createTexture2d(bitmap)
    private val width = bitmap.width
    private val height = bitmap.height

    override val ready = true
    override val aspect = width.toFloat() / height

    override fun draw(quad: QuadRenderer, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float) {
        quad.drawTexture2d(texture, width, height, viewW, viewH, mode, alpha)
    }

    override fun release() = QuadRenderer.deleteTexture(texture)
}

/** What a [VideoLayer] does when playback reaches the end. */
enum class VideoEnd {
    REPEAT,
    HOLD,
    /** Stops at the end; the renderer cross-fades into a fresh layer of the same file beforehand. */
    CROSSFADE,
}

/**
 * A muted video decoded by ExoPlayer into a SurfaceTexture. The player lives on the GL thread's
 * looper so frame callbacks and texture updates share one thread.
 */
@OptIn(UnstableApi::class)
class VideoLayer(
    context: Context,
    handler: Handler,
    val path: String,
    fallbackWidth: Int,
    fallbackHeight: Int,
    val end: VideoEnd,
    private val onFrame: (VideoLayer) -> Unit,
    private val onError: (VideoLayer, PlaybackException) -> Unit,
) : Layer {
    private val texture = QuadRenderer.createTextureOes()
    private val surfaceTexture = SurfaceTexture(texture)
    private val surface = Surface(surfaceTexture)
    private val texMatrix = FloatArray(16)
    private var frameAvailable = false
    private var hasFrame = false
    private var width = fallbackWidth
    private var height = fallbackHeight
    private var released = false

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setLooper(handler.looper)
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            volume = 0f
            repeatMode = if (end == VideoEnd.REPEAT) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setVideoSurface(surface)
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        width = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                        height = videoSize.height
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.w("VideoLayer", "playback error for $path", error)
                    onError(this@VideoLayer, error)
                }
            })
            setMediaItem(MediaItem.fromUri(MediaRef.uri(path)))
            prepare()
        }

    init {
        surfaceTexture.setOnFrameAvailableListener({
            if (!released) {
                frameAvailable = true
                onFrame(this)
            }
        }, handler)
    }

    override val ready: Boolean get() = hasFrame
    override val aspect: Float get() = width.toFloat() / height

    override fun draw(quad: QuadRenderer, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float) {
        latchFrame()
        if (hasFrame) quad.drawOes(texture, texMatrix, width, height, viewW, viewH, mode, alpha)
    }

    /** Pulls the newest decoded frame into the texture, if any. */
    fun latchFrame() {
        if (!frameAvailable || released) return
        frameAvailable = false
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(texMatrix)
        hasFrame = true
    }

    override fun setPlaying(playing: Boolean) {
        player.playWhenReady = playing
    }

    val durationMs: Long? get() = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }

    val remainingMs: Long? get() = durationMs?.let { (it - player.currentPosition).coerceAtLeast(0) }

    fun restart() = player.seekTo(0)

    /** Falls back to a hard loop, for clips too short to fade into themselves. */
    fun repeatDirectly() {
        player.repeatMode = Player.REPEAT_MODE_ONE
    }

    override fun release() {
        if (released) return
        released = true
        player.release()
        surface.release()
        surfaceTexture.release()
        QuadRenderer.deleteTexture(texture)
    }
}
