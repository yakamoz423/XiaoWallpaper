package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.source.BiliException
import kotlinx.serialization.SerializationException

/** Fetches the source's tags once per library item. */
class SourceInfoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as XiaoApp).container
        var transientFailure = false
        for (item in container.library.needingSourceTags()) {
            if (isStopped) break
            try {
                container.library.applySourceTags(item.id, container.remoteMeta.get(item.sourceKey, item.sourceType)?.tags.orEmpty())
            } catch (e: Exception) {
                Log.w(TAG, "details for ${item.sourceKey} failed", e)
                // API-level errors (deleted video, unexpected payload) will not fix themselves.
                if (e is BiliException || e is SerializationException) {
                    container.library.applySourceTags(item.id, emptyList())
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
