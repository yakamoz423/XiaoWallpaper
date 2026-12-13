package com.yakamoz423.xiaowallpaper.wallpaper.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.settings.LoopMode
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.media.MediaRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the current wallpaper (image or video) into a wallpaper surface with GLES 2 on a
 * dedicated thread, cross-fading between items. Public methods are thread-safe.
 *
 * [pingPongVariant] returns the pre-rendered forward + reversed copy of a video, if one exists.
 */
class WallpaperRenderer(
    private val context: Context,
    private val pingPongVariant: (videoPath: String) -> File?,
) {
    private val thread = HandlerThread("XiaoWallpaperGL").apply { start() }
    private val handler = Handler(thread.looper)
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Everything below is confined to the GL thread.
    private var egl: EglCore? = null
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var quad: QuadRenderer? = null
    private var backdrop: BlurBackdrop? = null
    private var maxTexture = 4096
    private var viewW = 0
    private var viewH = 0
    private var visible = false
    private var scaleMode = ScaleMode.CROP
    private var transitionMs = 800
    private var loopMode = LoopMode.LOOP

    private var requested: WallpaperEntity? = null
    private var generation = 0
    private var current: Layer? = null
    private var outgoing: Layer? = null
    private var pending: Layer? = null
    private var pendingAnimate = false
    private var pendingFadeMs = 0
    private var fadeMs = 0
    private var transitionStart = 0L
    private var frameScheduled = false
    private var decodedForSize = 0 to 0

    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }
    private val frameCallback = Choreographer.FrameCallback {
        frameScheduled = false
        drawFrame()
    }

    fun surfaceCreated(surface: Surface) = handler.post {
        try {
            val core = EglCore()
            eglSurface = core.createWindowSurface(surface)
            core.makeCurrent(eglSurface)
            egl = core
            quad = QuadRenderer()
            backdrop = BlurBackdrop()
            maxTexture = QuadRenderer.maxTextureSize()
            requested?.let { load(it, animate = false) }
        } catch (e: Exception) {
            Log.e(TAG, "EGL setup failed", e)
            releaseGl()
        }
    }

    fun surfaceChanged(width: Int, height: Int) = handler.post {
        viewW = width
        viewH = height
        if (egl == null) return@post
        GLES20.glViewport(0, 0, width, height)
        val item = requested
        // Re-decode images when the surface grows past what the bitmap was sized for (rotation).
        if (item?.mediaType == MediaType.IMAGE && current is ImageLayer &&
            (width > decodedForSize.first || height > decodedForSize.second)
        ) {
            load(item, animate = false)
        }
        requestFrame()
    }

    /** Blocks until GL has let go of the surface, as the wallpaper framework requires. */
    fun surfaceDestroyed() {
        val latch = CountDownLatch(1)
        handler.post {
            releaseGl()
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
    }

    fun setVisible(isVisible: Boolean) = handler.post {
        if (isVisible && !visible) {
            // A held video replays each time the wallpaper comes back into view.
            listOfNotNull(current, pending).filterIsInstance<VideoLayer>()
                .filter { it.end == VideoEnd.HOLD }
                .forEach { it.restart() }
        }
        visible = isVisible
        listOfNotNull(current, outgoing, pending).forEach { it.setPlaying(isVisible) }
        if (isVisible) requestFrame()
    }

    fun setOptions(mode: ScaleMode, transition: Int, loop: LoopMode) = handler.post {
        val scaleChanged = mode != scaleMode
        val loopChanged = loop != loopMode
        scaleMode = mode
        transitionMs = transition
        loopMode = loop
        val item = requested
        when {
            loopChanged && item?.mediaType == MediaType.VIDEO -> load(item, animate = true)
            scaleChanged && item?.mediaType == MediaType.IMAGE -> load(item, animate = false)
        }
        if (scaleChanged) requestFrame()
    }

    /** Switches the current video over to its ping-pong copy once that has been generated. */
    fun onLoopVariantsChanged() = handler.post {
        val item = requested ?: return@post
        val path = item.localPath ?: return@post
        if (loopMode != LoopMode.PINGPONG || item.mediaType != MediaType.VIDEO || egl == null) return@post
        val variant = pingPongVariant(path) ?: return@post
        val playing = (pending ?: current) as? VideoLayer
        if (playing?.path != variant.path) load(item, animate = true)
    }

    fun show(item: WallpaperEntity?, animate: Boolean) = handler.post {
        requested = item
        if (egl != null) load(item, animate)
    }

    fun release() {
        surfaceDestroyed()
        decodeScope.cancel()
        thread.quitSafely()
    }

    private fun load(item: WallpaperEntity?, animate: Boolean) {
        val gen = ++generation
        pending?.release()
        pending = null
        val path = item?.localPath
        if (item == null || path == null || !MediaRef.exists(context, path)) {
            current?.release()
            outgoing?.release()
            current = null
            outgoing = null
            requestFrame()
            return
        }
        pendingAnimate = animate
        pendingFadeMs = transitionMs
        when (item.mediaType) {
            MediaType.IMAGE -> {
                val targetW = viewW.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
                val targetH = viewH.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
                val mode = scaleMode
                val maxSize = maxTexture
                decodeScope.launch {
                    val bitmap = runCatching { decode(MediaRef.imageSource(context, path), targetW, targetH, mode, maxSize) }
                        .onFailure { Log.w(TAG, "decode failed: $path", it) }
                        .getOrNull() ?: return@launch
                    handler.post {
                        if (gen != generation || egl == null) {
                            bitmap.recycle()
                            return@post
                        }
                        val layer = ImageLayer(bitmap)
                        bitmap.recycle()
                        decodedForSize = targetW to targetH
                        activate(layer)
                    }
                }
            }

            MediaType.VIDEO -> {
                val variant = if (loopMode == LoopMode.PINGPONG) pingPongVariant(path) else null
                val end = when (loopMode) {
                    LoopMode.LOOP -> VideoEnd.REPEAT
                    LoopMode.FREEZE -> VideoEnd.HOLD
                    LoopMode.CROSSFADE -> VideoEnd.CROSSFADE
                    // Cross-fade until the ping-pong copy has been generated.
                    LoopMode.PINGPONG -> if (variant != null) VideoEnd.REPEAT else VideoEnd.CROSSFADE
                }
                startVideo(variant?.path ?: path, item, end)
            }
        }
    }

    private fun startVideo(path: String, item: WallpaperEntity, end: VideoEnd) {
        val layer = VideoLayer(
            context = context,
            handler = handler,
            path = path,
            fallbackWidth = item.width.takeIf { it > 0 } ?: 1920,
            fallbackHeight = item.height.takeIf { it > 0 } ?: 1080,
            end = end,
            onFrame = { layer ->
                if (layer === pending) {
                    layer.latchFrame()
                    activate(layer)
                } else {
                    requestFrame()
                }
            },
            onError = { layer, _ ->
                if (layer === pending) {
                    pending = null
                    // Not from inside the player's own listener callback.
                    handler.post { layer.release() }
                }
            },
        )
        layer.setPlaying(visible)
        pending = layer
    }

    /** Starts a second copy of the current video shortly before it ends and fades into it. */
    private fun queueLoopCrossfade() {
        val layer = current as? VideoLayer ?: return
        if (layer.end != VideoEnd.CROSSFADE || pending != null || outgoing != null || !visible) return
        val item = requested ?: return
        val duration = layer.durationMs ?: return
        val fade = max(transitionMs, MIN_LOOP_FADE_MS)
        if (duration < fade * 2L) {
            layer.repeatDirectly()
            return
        }
        val remaining = layer.remainingMs ?: return
        if (remaining > fade + LOOP_PREPARE_MS) return
        pendingAnimate = true
        pendingFadeMs = fade
        startVideo(layer.path, item, VideoEnd.CROSSFADE)
    }

    private fun activate(layer: Layer) {
        if (pending === layer) pending = null
        outgoing?.release()
        outgoing = null
        val previous = current
        if (pendingAnimate && visible && previous != null && pendingFadeMs > 0) {
            outgoing = previous
            fadeMs = pendingFadeMs
            transitionStart = SystemClock.uptimeMillis()
        } else {
            previous?.release()
        }
        current = layer
        requestFrame()
    }

    private fun requestFrame() {
        if (frameScheduled || egl == null) return
        frameScheduled = true
        choreographer.postFrameCallback(frameCallback)
    }

    private fun drawFrame() {
        val core = egl ?: return
        if (eglSurface == EGL14.EGL_NO_SURFACE || viewW == 0) return
        val q = quad ?: return

        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        val progress = if (outgoing != null) {
            ((SystemClock.uptimeMillis() - transitionStart).toFloat() / fadeMs).coerceIn(0f, 1f)
        } else {
            1f
        }
        outgoing?.let { drawLayer(q, it, 1f) }
        current?.let { drawLayer(q, it, smoothStep(progress)) }
        core.swapBuffers(eglSurface)

        if (outgoing != null) {
            if (progress >= 1f) {
                outgoing?.release()
                outgoing = null
            } else {
                requestFrame()
            }
        }
        queueLoopCrossfade()
    }

    private fun drawLayer(q: QuadRenderer, layer: Layer, alpha: Float) {
        if (scaleMode == ScaleMode.FIT && layer.ready && hasBars(layer)) backdrop?.draw(q, layer, viewW, viewH, alpha)
        layer.draw(q, viewW, viewH, scaleMode, alpha)
    }

    private fun hasBars(layer: Layer) = abs(layer.aspect / (viewW.toFloat() / viewH) - 1f) > 0.01f

    private fun releaseGl() {
        generation++
        listOfNotNull(current, outgoing, pending).forEach { it.release() }
        current = null
        outgoing = null
        pending = null
        if (frameScheduled) {
            choreographer.removeFrameCallback(frameCallback)
            frameScheduled = false
        }
        quad?.release()
        quad = null
        backdrop?.release()
        backdrop = null
        egl?.let { core ->
            if (eglSurface != EGL14.EGL_NO_SURFACE) core.releaseSurface(eglSurface)
            core.release()
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        egl = null
    }

    private fun smoothStep(t: Float) = t * t * (3f - 2f * t)

    private companion object {
        const val TAG = "WallpaperRenderer"
        const val MIN_LOOP_FADE_MS = 300
        /** Head start for the next copy's decoder to deliver its first frame. */
        const val LOOP_PREPARE_MS = 300

        /** Decodes to a software bitmap no larger than needed to cover/fit the view. */
        fun decode(source: ImageDecoder.Source, viewW: Int, viewH: Int, mode: ScaleMode, maxTexture: Int): Bitmap =
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width.toFloat()
                val h = info.size.height.toFloat()
                val needed = when (mode) {
                    ScaleMode.CROP -> max(viewW / w, viewH / h)
                    ScaleMode.FIT -> min(viewW / w, viewH / h)
                }
                val limit = maxTexture / max(w, h)
                val scale = minOf(1f, needed, limit)
                if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            }
    }
}
