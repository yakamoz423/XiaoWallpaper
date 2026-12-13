package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.filter.filterFacts
import com.yakamoz423.xiaowallpaper.data.filter.needsDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Adds newly published items that pass each subscribed source's gallery filter to the library. */
class AutoAddWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as XiaoApp).container

    override suspend fun doWork(): Result {
        var added = 0
        var failed = 0
        for (source in container.database.sourceDao().autoAddSources()) {
            try {
                added += addNew(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "source ${source.name} failed", e)
                failed++
            }
        }
        // A run the user asked for reports back at once rather than retrying later.
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        return if (failed > 0 && !manual && runAttemptCount < 3) {
            Result.retry()
        } else {
            Result.success(workDataOf(KEY_ADDED to added, KEY_FAILED to failed))
        }
    }

    /** Returns how many items were added. */
    private suspend fun addNew(source: SourceEntity): Int {
        val filter = MediaFilter.fromJson(source.autoAddFilterJson)
        val page = container.sources.clientFor(source.type).load(source, 0, filter)
        val inLibrary = container.library.keys.first()
        // Allow a day of slack so today's Bing image is picked up when subscribing.
        val since = source.autoAddSince - DAY_MS
        val matches = page.items.filter { item ->
            if (item.publishedAt < since || item.key in inLibrary) return@filter false
            val meta = if (filter.needsDetails) container.remoteMeta.get(item.key, item.sourceType) else null
            filter.matches(item.filterFacts(meta))
        }
        return container.library.addAll(matches, source.id)
    }

    companion object {
        const val KEY_MANUAL = "manual"
        /** Output: items added and sources that failed. */
        const val KEY_ADDED = "added"
        const val KEY_FAILED = "failed"
        private const val TAG = "AutoAddWorker"
        private const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
