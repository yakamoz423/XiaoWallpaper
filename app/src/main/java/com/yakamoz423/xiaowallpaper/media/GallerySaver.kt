package com.yakamoz423.xiaowallpaper.media

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.work.Data
import androidx.work.workDataOf
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.net.BROWSER_UA
import com.yakamoz423.xiaowallpaper.data.net.await
import com.yakamoz423.xiaowallpaper.data.settings.GalleryDate
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** An item to copy into the device gallery. */
data class GallerySaveRequest(
    val key: String,
    val sourceType: SourceType,
    val mediaType: MediaType,
    val title: String,
    /** The file's URL; null for Bilibili videos, whose streams are resolved when saving. */
    val url: String?,
    /** A downloaded copy, used instead of fetching the file again. */
    val localPath: String?,
    /** 0 when unknown. */
    val publishedAt: Long,
) {
    fun toData(): Data = workDataOf(
        "key" to key,
        "sourceType" to sourceType.name,
        "mediaType" to mediaType.name,
        "title" to title,
        "url" to url,
        "localPath" to localPath,
        "publishedAt" to publishedAt,
    )

    companion object {
        fun from(data: Data) = GallerySaveRequest(
            key = data.getString("key").orEmpty(),
            sourceType = SourceType.valueOf(data.getString("sourceType")!!),
            mediaType = MediaType.valueOf(data.getString("mediaType")!!),
            title = data.getString("title").orEmpty(),
            url = data.getString("url"),
            localPath = data.getString("localPath"),
            publishedAt = data.getLong("publishedAt", 0),
        )
    }
}

/** Items from local sources are on the device already. */
val SourceType.canSaveToGallery get() = this !in setOf(SourceType.LOCAL, SourceType.GALLERY, SourceType.FOLDER)

fun WallpaperEntity.toGallerySaveRequest() = GallerySaveRequest(
    key = sourceKey,
    sourceType = sourceType,
    mediaType = mediaType,
    title = title,
    url = downloadUrl,
    localPath = localPath?.takeIf { status == DownloadStatus.READY && !MediaRef.isUri(it) },
    publishedAt = publishedAt,
)

/** [saved] is the item's library entry, whose download can be reused. */
fun RemoteItem.toGallerySaveRequest(saved: WallpaperEntity?, publishedAt: Long = this.publishedAt) = GallerySaveRequest(
    key = key,
    sourceType = sourceType,
    mediaType = mediaType,
    title = title,
    url = downloadUrl,
    localPath = saved?.toGallerySaveRequest()?.localPath,
    publishedAt = publishedAt,
)

/**
 * Copies images to Pictures/XiaoWallpaper and videos to Movies/XiaoWallpaper. Bilibili videos
 * downloaded before downloads carried sound get their audio stream fetched and muxed in.
 */
class GallerySaver(
    private val context: Context,
    private val http: OkHttpClient,
    private val bilibili: BilibiliClient,
    private val settings: SettingsRepository,
) {
    suspend fun save(request: GallerySaveRequest) = withContext(Dispatchers.IO) {
        val temps = mutableListOf<File>()
        val headers = if (request.sourceType == SourceType.BILIBILI_UP) BilibiliClient.STREAM_HEADERS else emptyMap()
        fun temp() = File.createTempFile("save", null, context.cacheDir).also(temps::add)
        suspend fun fetch(url: String) = temp().also { download(url, headers, it) }
        // A library download must stay as it is, so it is copied before being stamped.
        fun writable(file: File) = if (file in temps) file else temp().also { file.copyTo(it, overwrite = true) }
        val date = request.publishedAt.takeIf { it > 0 && settings.current().galleryDate == GalleryDate.PUBLISHED }
        val name = fileName(request)
        val local = request.localPath?.let(::File)?.takeIf(File::exists)
        try {
            when {
                request.mediaType == MediaType.VIDEO && request.sourceType == SourceType.BILIBILI_UP &&
                    local?.let { Mp4Remuxer.hasAudio(context, it.path) } != true -> {
                    val playback = bilibili.resolvePlayback(BilibiliClient.bvidOf(request.key), settings.current().videoQuality.qn)
                    val video = local ?: fetch(playback.video.url)
                    val audio = playback.audio?.let { fetch(it.url) }
                    val muxed = temp()
                    RandomAccessFile(muxed, "rw").use { Mp4Remuxer.remux(listOfNotNull(video, audio), it.fd) }
                    date?.let { Mp4Remuxer.setCreationTime(muxed, it) }
                    insert(MediaType.VIDEO, "$name.mp4", "video/mp4", date) { copy(muxed, it) }
                }
                request.mediaType == MediaType.VIDEO -> {
                    var file = local ?: fetch(request.url ?: throw IOException("缺少下载地址"))
                    if (date != null) file = writable(file).also { Mp4Remuxer.setCreationTime(it, date) }
                    insert(MediaType.VIDEO, "$name.mp4", "video/mp4", date) { copy(file, it) }
                }
                else -> {
                    var file = local ?: fetch(request.url ?: throw IOException("缺少下载地址"))
                    val mime = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        .also { BitmapFactory.decodeFile(file.path, it) }.outMimeType
                        ?: throw IOException("图片无法解码")
                    if (date != null) file = writable(file).also { setExifTime(it, date) }
                    insert(MediaType.IMAGE, "$name.${IMAGE_EXTENSIONS[mime] ?: "jpg"}", mime, date) { copy(file, it) }
                }
            }
        } finally {
            temps.forEach(File::delete)
        }
    }

    private fun copy(file: File, uri: Uri) {
        val out = context.contentResolver.openOutputStream(uri) ?: throw IOException("无法写入相册")
        out.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    /** Written while pending, so the gallery never shows a partial file. */
    private fun insert(type: MediaType, name: String, mime: String, takenAt: Long?, write: (Uri) -> Unit) {
        val resolver = context.contentResolver
        val (collection, dir) = when (type) {
            MediaType.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
            MediaType.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/$ALBUM")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            takenAt?.let { put(MediaStore.MediaColumns.DATE_TAKEN, it) }
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法写入相册")
        try {
            write(uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** GIFs carry no EXIF; they keep the save time. */
    private fun setExifTime(file: File, epochMs: Long) {
        val time = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
        val text = EXIF_TIME.format(time)
        val offset = EXIF_OFFSET.format(time)
        runCatching {
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
                setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
                setAttribute(ExifInterface.TAG_DATETIME, text)
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
                setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offset)
                setAttribute(ExifInterface.TAG_OFFSET_TIME, offset)
                saveAttributes()
            }
        }.onFailure { Log.w(TAG, "could not write EXIF time to ${file.name}", it) }
    }

    private suspend fun download(url: String, headers: Map<String, String>, target: File) {
        val request = Request.Builder().url(url).header("User-Agent", BROWSER_UA).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        http.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            target.outputStream().use { out -> response.body.byteStream().use { it.copyTo(out) } }
        }
    }

    private fun fileName(request: GallerySaveRequest): String {
        val title = request.title.replace(Regex("""[\\/:*?"<>|\s]+"""), " ").trim().take(60)
        val id = request.key.substringAfter(':').takeLast(16).replace(Regex("""[^\w-]"""), "").trim('_', '-')
        return listOf(title, id).filter { it.isNotEmpty() }.joinToString("_")
    }

    private companion object {
        const val TAG = "GallerySaver"
        const val ALBUM = "XiaoWallpaper"
        val EXIF_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
        val EXIF_OFFSET: DateTimeFormatter = DateTimeFormatter.ofPattern("xxx")
        val IMAGE_EXTENSIONS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp", "image/gif" to "gif")
    }
}
