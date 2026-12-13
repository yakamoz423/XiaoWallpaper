package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yakamoz423.xiaowallpaper.R
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.settings.LoopMode
import com.yakamoz423.xiaowallpaper.media.PingPongTranscoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Generates ping-pong variants for every library video that lacks one, one at a time. */
class LoopVariantWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as XiaoApp).container
        val store = container.loopVariants
        store.deletePartials()
        while (!isStopped && container.settings.current().loopMode == LoopMode.PINGPONG) {
            val pending = container.library.ready.first().filter(store::needsVariant)
            val item = pending.firstOrNull() ?: break
            val path = item.localPath ?: continue
            promoteToForeground(item.title, pending.size)
            try {
                withContext(Dispatchers.IO) {
                    PingPongTranscoder.transcode(
                        context = applicationContext,
                        input = path,
                        output = store.variantFor(path),
                        tempDir = store.tempDir,
                        isCancelled = { isStopped },
                    ) { fraction ->
                        setProgressAsync(workDataOf(KEY_TITLE to item.title, KEY_FRACTION to fraction, KEY_REMAINING to pending.size))
                    }
                }
                store.notifyChanged()
            } catch (_: PingPongTranscoder.Cancelled) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "ping-pong transcode failed for $path", e)
                store.markFailed(path)
            }
        }
        return Result.success()
    }

    private suspend fun promoteToForeground(title: String, remaining: Int) {
        val manager = NotificationManagerCompat.from(applicationContext)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("视频处理")
                .build(),
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_next)
            .setContentTitle("正在生成倒放衔接版本")
            .setContentText("$title · 剩余 $remaining 个")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        // Not allowed when started from the background on recent Android; the work then simply
        // runs under the normal execution limit and resumes on the next trigger if stopped.
        runCatching { setForeground(ForegroundInfo(NOTIFICATION_ID, notification, type)) }
            .onFailure { Log.w(TAG, "could not run in foreground", it) }
    }

    companion object {
        const val KEY_TITLE = "title"
        const val KEY_FRACTION = "fraction"
        const val KEY_REMAINING = "remaining"
        private const val TAG = "LoopVariantWorker"
        private const val CHANNEL_ID = "processing"
        private const val NOTIFICATION_ID = 2001
    }
}
