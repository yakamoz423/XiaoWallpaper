package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.media.GallerySaveRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.util.concurrent.TimeUnit

class DownloadScheduler(context: Context, private val settings: SettingsRepository) {
    private val workManager = WorkManager.getInstance(context)

    suspend fun enqueue(wallpaperId: Long) {
        val network = if (settings.current().wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to wallpaperId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_DOWNLOAD)
            .build()
        workManager.enqueueUniqueWork(nameFor(wallpaperId), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(wallpaperId: Long) {
        workManager.cancelUniqueWork(nameFor(wallpaperId))
    }

    /** Queued one at a time, so large videos do not download side by side. */
    fun saveToGallery(requests: List<GallerySaveRequest>) {
        requests.forEach { request ->
            val work = OneTimeWorkRequestBuilder<GallerySaveWorker>().setInputData(request.toData()).build()
            workManager.enqueueUniqueWork(GALLERY_SAVE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }

    /** UPDATE keeps the current period's start, so re-scheduling on every launch does not postpone runs. */
    fun schedulePeriodicAutoAdd(hours: Int) {
        val request = PeriodicWorkRequestBuilder<AutoAddWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniquePeriodicWork(AUTO_ADD, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** [manual] runs, asked for by the user, report back instead of retrying; follow them with [workInfo]. */
    fun runAutoAddNow(manual: Boolean = false): UUID {
        val request = OneTimeWorkRequestBuilder<AutoAddWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(AutoAddWorker.KEY_MANUAL to manual))
            .build()
        workManager.enqueueUniqueWork("$AUTO_ADD-now", ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun workInfo(id: UUID): Flow<WorkInfo?> = workManager.getWorkInfoByIdFlow(id)

    /**
     * [afterAdd] appends so that items added while a run is finishing are still picked up; the
     * startup backfill keeps any run that is already queued.
     */
    fun enqueueSourceInfoFetch(afterAdd: Boolean = true) {
        val request = OneTimeWorkRequestBuilder<SourceInfoWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        val policy = if (afterAdd) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        workManager.enqueueUniqueWork(SOURCE_INFO, policy, request)
    }

    /** Appends so that videos added while a run is finishing are still picked up. */
    fun enqueueLoopVariants() {
        val request = OneTimeWorkRequestBuilder<LoopVariantWorker>()
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .build()
        workManager.enqueueUniqueWork(LOOP_VARIANTS, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancelLoopVariants() {
        workManager.cancelUniqueWork(LOOP_VARIANTS)
    }

    val loopVariantProgress: Flow<LoopVariantProgress?> =
        workManager.getWorkInfosForUniqueWorkFlow(LOOP_VARIANTS).map { infos ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING } ?: return@map null
            val data = running.progress
            LoopVariantProgress(
                title = data.getString(LoopVariantWorker.KEY_TITLE),
                fraction = data.getFloat(LoopVariantWorker.KEY_FRACTION, 0f),
                remaining = data.getInt(LoopVariantWorker.KEY_REMAINING, 0),
            )
        }

    private fun nameFor(id: Long) = "download-$id"

    private companion object {
        const val TAG_DOWNLOAD = "download"
        const val AUTO_ADD = "auto-add"
        const val LOOP_VARIANTS = "loop-variants"
        const val SOURCE_INFO = "fetch-source-info"
        const val GALLERY_SAVE = "gallery-save"
    }
}

data class LoopVariantProgress(val title: String?, val fraction: Float, val remaining: Int)
