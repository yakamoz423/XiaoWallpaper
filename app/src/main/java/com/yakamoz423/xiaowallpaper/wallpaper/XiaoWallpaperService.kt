package com.yakamoz423.xiaowallpaper.wallpaper

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.media.MediaMetadataRetriever
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.settings.INTERVAL_ON_SCREEN_OFF
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.wallpaper.gl.WallpaperRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class XiaoWallpaperService : WallpaperService() {

    private val container get() = (application as XiaoApp).container
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            serviceScope.launch {
                if (container.settings.current().intervalMinutes == INTERVAL_ON_SCREEN_OFF) container.rotation.next()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(
            this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = XiaoEngine()

    private inner class XiaoEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val renderer = WallpaperRenderer(applicationContext, container.loopVariants::readyVariant)
        private var colors: WallpaperColors? = null
        private var doubleTapNext = true

        private val gestures = GestureDetector(this@XiaoWallpaperService, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (doubleTapNext) scope.launch { container.rotation.next() }
                return doubleTapNext
            }
        })

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            surfaceHolder.setFormat(PixelFormat.RGBX_8888)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(false)
            container.rotation.attachEngine()

            scope.launch {
                container.settings.settings.collect {
                    renderer.setOptions(it.scaleMode, it.transitionMs, it.loopMode)
                    doubleTapNext = it.doubleTapNext
                }
            }
            scope.launch {
                container.loopVariants.changes.collect { renderer.onLoopVariantsChanged() }
            }
            scope.launch {
                container.rotation.current
                    .distinctUntilChangedBy { it?.id to it?.localPath }
                    .collect { item ->
                        // Rotation moves on by itself once the item is no longer ready.
                        if (item != null && container.library.markIfUnavailable(item)) return@collect
                        renderer.show(item, animate = isVisible)
                        updateColors(item)
                    }
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            renderer.surfaceCreated(holder.surface)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            renderer.surfaceChanged(width, height)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            renderer.surfaceDestroyed()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            renderer.setVisible(visible)
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestures.onTouchEvent(event)
        }

        override fun onComputeColors(): WallpaperColors? = colors

        override fun onDestroy() {
            scope.cancel()
            renderer.release()
            container.rotation.detachEngine()
            super.onDestroy()
        }

        /** Lets the system derive Material You colors from the current wallpaper. */
        private suspend fun updateColors(item: WallpaperEntity?) {
            val path = item?.localPath ?: return
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { sampleBitmap(path, item.mediaType) }.getOrNull()
            } ?: return
            colors = WallpaperColors.fromBitmap(bitmap)
            bitmap.recycle()
            notifyColorsChanged()
        }

        private fun sampleBitmap(path: String, type: MediaType): Bitmap? = when (type) {
            MediaType.IMAGE -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                MediaRef.decodeBounds(this@XiaoWallpaperService, path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
                MediaRef.open(this@XiaoWallpaperService, path)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            }
            MediaType.VIDEO -> MediaMetadataRetriever().use {
                MediaRef.setDataSource(it, this@XiaoWallpaperService, path)
                it.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
            }
        }
    }
}
