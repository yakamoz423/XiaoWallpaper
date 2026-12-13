package com.yakamoz423.xiaowallpaper.ui.components

import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.video.videoFrameMillis
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.media.MediaRef

/** Width / height of the whole display in its current rotation, i.e. of the wallpaper surface. */
@Composable
fun rememberScreenAspect(): Float {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val windows = context.getSystemService(WindowManager::class.java)
        val bounds = if (Build.VERSION.SDK_INT >= 30) {
            windows.maximumWindowMetrics.bounds
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics().also { windows.defaultDisplay.getRealMetrics(it) }
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        bounds.width().toFloat() / bounds.height()
    }
}

/**
 * A library item rendered the way the wallpaper shows it: cropped to fill, or fitted over a
 * blurred, dimmed copy of itself. Downloaded items use the file itself (a frame for videos)
 * rather than the source's small landscape cover.
 */
@Composable
fun WallpaperThumbnail(item: WallpaperEntity, scaleMode: ScaleMode, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    val path = item.localPath?.takeIf { item.status == DownloadStatus.READY }
    val model = remember(path, item.thumbnailUrl) {
        if (path == null) {
            item.thumbnailModel()
        } else {
            ImageRequest.Builder(context)
                .data(MediaRef.model(path))
                .apply { if (item.mediaType == MediaType.VIDEO) videoFrameMillis(VIDEO_FRAME_MS) }
                .build()
        }
    }
    Box(modifier) {
        if (scaleMode == ScaleMode.FIT) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(12.dp, BlurredEdgeTreatment.Rectangle)
                    .drawWithContent {
                        drawContent()
                        drawRect(Color.Black.copy(alpha = 0.28f))
                    },
            )
        }
        AsyncImage(
            model = model,
            contentDescription = item.title,
            contentScale = if (scaleMode == ScaleMode.FIT) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Skips fade-ins at the very start of most clips. */
private const val VIDEO_FRAME_MS = 1_000L
