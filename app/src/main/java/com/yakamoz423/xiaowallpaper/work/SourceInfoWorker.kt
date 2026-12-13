package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.source.BiliException
import kotlinx.serialization.SerializationException

/** Fetches source tags (and, for older rows, description and publish time) once per library item. */
class SourceInfoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as XiaoApp).container
        var transientFailure = false
        for (item in container.library.needingSourceInfo()) {
            if (isStopped) break
            try {
                container.library.applySourceInfo(item.id, container.remoteMeta.get(item.sourceKey, item.sourceType))
            } catch (e: Exception) {
                Log.w(TAG, "details for ${item.sourceKey} failed", e)
                // API-level errors (deleted video, unexpected payload) will not fix themselves.
                if (e is BiliException || e is SerializationException) {
                    container.library.applySourceInfo(item.id, null)
                } else {
                    transientFailure = true
                }
            }
        }
        return if (transientFailure) Result.retry() else Result.success()
    }

    private companion object {
        const val TAG = "SourceInfoWorker"
    }
}
