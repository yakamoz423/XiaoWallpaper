package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.yakamoz423.xiaowallpaper.R
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.media.GallerySaveRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves one item to the device gallery; queued one after another, so the outcome is told by toast. */
class GallerySaveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val request = GallerySaveRequest.from(inputData)
        promoteToForeground(request.title)
        val message = try {
            (applicationContext as XiaoApp).container.gallerySaver.save(request)
            "已保存到相册：${request.title}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "saving ${request.key} failed", e)
            "保存失败：${request.title}（${e.message ?: e.javaClass.simpleName}）"
        }
        withContext(Dispatchers.Main) { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
        // A failure would cancel the saves queued after this one.
        return Result.success()
    }

    private suspend fun promoteToForeground(title: String) {
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("保存到相册")
                .build(),
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_next)
            .setContentTitle("正在保存到相册")
            .setContentText(title)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        // Long video downloads should survive leaving the app; refused when started in the background.
        runCatching { setForeground(ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)) }
            .onFailure { Log.w(TAG, "could not run in foreground", it) }
    }

    private companion object {
        const val TAG = "GallerySaveWorker"
        const val CHANNEL_ID = "gallery-save"
        const val NOTIFICATION_ID = 2002
    }
}
