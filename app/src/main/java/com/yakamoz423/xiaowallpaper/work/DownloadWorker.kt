package com.yakamoz423.xiaowallpaper.work

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.net.BROWSER_UA
import com.yakamoz423.xiaowallpaper.data.net.await
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.source.BiliStream
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.media.Mp4Remuxer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as XiaoApp).container
    private val dao = container.database.wallpaperDao()

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        val entity = dao.get(id) ?: return Result.success()
        if (entity.status == DownloadStatus.READY) return Result.success()
        dao.updateStatus(id, DownloadStatus.DOWNLOADING, entity.progress)

        return try {
            val target = resolveTarget(entity)
            val dir = LibraryRepository.wallpaperDir(applicationContext)
            val prefix = LibraryRepository.partFilePrefix(entity)
            val part = File(dir, "${prefix}_${target.tag}.part")
            val sound = target.audio?.let { it to File(dir, "${prefix}_${it.tag}.part") }
            val audioPart = sound?.second
            // Stale partial files from another stream variant can't be resumed.
            dir.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".part") && f != part && f != audioPart }
                ?.forEach { it.delete() }

            // Sound is small beside the picture, so it gets the last tenth of the progress.
            val videoShare = if (audioPart != null) 90 else 100
            val contentType = download(id, target, part, 0, videoShare)
            val ext = when {
                entity.mediaType == MediaType.VIDEO -> "mp4"
                contentType?.contains("png") == true -> "png"
                contentType?.contains("webp") == true -> "webp"
                else -> "jpg"
            }
            val finalFile = File(dir, "$prefix.$ext")
            val muxed = sound?.let { (audio, file) -> withSound(id, audio, file, part, File(dir, "${prefix}_mux.part"), videoShare) }
            finalFile.delete()
            if (!(muxed ?: part).renameTo(finalFile)) throw IOException("无法保存文件")
            part.delete()
            audioPart?.delete()

            var width = target.width
            var height = target.height
            if (entity.mediaType == MediaType.IMAGE) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(finalFile.path, opts)
                if (opts.outWidth > 0) {
                    width = opts.outWidth
                    height = opts.outHeight
                } else {
                    finalFile.delete()
                    throw IOException("下载的图片无法解码")
                }
            }
            dao.markReady(id, finalFile.path, finalFile.length(), width, height)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "download $id failed", e)
            val message = e.message ?: e.javaClass.simpleName
            if (runAttemptCount < MAX_ATTEMPTS) {
                dao.updateStatus(id, DownloadStatus.PENDING, entity.progress, message)
                Result.retry()
            } else {
                dao.updateStatus(id, DownloadStatus.FAILED, 0, message)
                Result.failure()
            }
        }
    }

    private class Target(
        val urls: List<String>,
        val headers: Map<String, String>,
        val width: Int,
        val height: Int,
        val tag: String,
        /** A separate sound stream, muxed into the video once both are down. */
        val audio: Target? = null,
    )

    private suspend fun resolveTarget(entity: WallpaperEntity): Target {
        if (entity.sourceType == SourceType.BILIBILI_UP && entity.mediaType == MediaType.VIDEO) {
            val quality = container.settings.current().videoQuality
            val playback = container.bilibili.resolvePlayback(BilibiliClient.bvidOf(entity.sourceKey), quality.qn)
            val headers = mapOf("Referer" to BilibiliClient.REFERER)
            fun BiliStream.target(audio: Target? = null) = Target(listOf(url) + backupUrls, headers, width, height, tag, audio)
            return playback.video.target(playback.audio?.target())
        }
        val url = entity.downloadUrl ?: throw IOException("缺少下载地址")
        val headers = if (entity.sourceType == SourceType.BILIBILI_UP) mapOf("Referer" to BilibiliClient.REFERER) else emptyMap()
        return Target(listOf(url), headers, entity.width, entity.height, "img")
    }

    /**
     * Downloads [audio] into [audioPart] and muxes it with [video] into [output]. Returns null, for the
     * video to be kept silent, when that cannot be done: wallpapers play without sound and the viewer
     * can stream it.
     */
    private suspend fun withSound(id: Long, audio: Target, audioPart: File, video: File, output: File, progressFrom: Int): File? {
        try {
            download(id, audio, audioPart, progressFrom, 100 - progressFrom)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Retried along with the video, whose finished part resumes at once, until the last attempt.
            if (runAttemptCount < MAX_ATTEMPTS) throw e
            Log.w(TAG, "sound for $id left out", e)
            return null
        }
        return try {
            withContext(Dispatchers.IO) {
                RandomAccessFile(output, "rw").use {
                    it.setLength(0)
                    Mp4Remuxer.remux(listOf(video, audioPart), it.fd)
                }
            }
            output
        } catch (e: Exception) {
            Log.w(TAG, "sound for $id could not be muxed", e)
            output.delete()
            null
        }
    }

    /**
     * Downloads into [part], resuming if possible, reporting progress from [progressFrom] over
     * [progressSpan] percent. Returns the response content type.
     */
    private suspend fun download(id: Long, target: Target, part: File, progressFrom: Int, progressSpan: Int): String? = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (url in target.urls) {
            try {
                return@withContext downloadFrom(id, url, target.headers, part, progressFrom, progressSpan)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("下载失败")
    }

    private suspend fun downloadFrom(id: Long, url: String, headers: Map<String, String>, part: File, progressFrom: Int, progressSpan: Int): String? =
        withContext(Dispatchers.IO) {
            val existing = if (part.exists()) part.length() else 0L
            val request = Request.Builder().url(url).apply {
                header("User-Agent", BROWSER_UA)
                headers.forEach { (k, v) -> header(k, v) }
                if (existing > 0) header("Range", "bytes=$existing-")
            }.build()
            container.http.newCall(request).await().use { response ->
                if (response.code == 416) return@withContext response.header("Content-Type")
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val resumed = response.code == 206
                val offset = if (resumed) existing else 0L
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 }?.plus(offset) ?: -1L
                var written = offset
                var lastReported = -1
                var lastReportAt = 0L
                FileOutputStream(part, resumed).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            written += n
                            if (total > 0) {
                                val percent = progressFrom + (written * progressSpan / total).toInt()
                                val now = System.currentTimeMillis()
                                if (percent != lastReported && now - lastReportAt > 400) {
                                    lastReported = percent
                                    lastReportAt = now
                                    dao.updateStatus(id, DownloadStatus.DOWNLOADING, percent)
                                }
                            }
                        }
                    }
                }
                if (total > 0 && written < total) throw IOException("连接中断")
                response.header("Content-Type")
            }
        }

    companion object {
        const val KEY_ID = "wallpaper_id"
        private const val TAG = "DownloadWorker"
        private const val MAX_ATTEMPTS = 4
    }
}
