package com.yakamoz423.xiaowallpaper.data.source

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private const val LOCAL_PAGE_SIZE = 60

/** Runtime permissions that let [DeviceGalleryClient] see the whole photo library (or the photos the user picked). */
val MEDIA_READ_PERMISSIONS: Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** Without any of these, MediaStore silently returns only the app's own files. */
fun Context.hasMediaReadPermission(): Boolean =
    MEDIA_READ_PERMISSIONS.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

private fun String.withoutExtension() = substringBeforeLast('.').ifEmpty { this }

private fun sizeLine(width: Int, height: Int, bytes: Long): String = listOfNotNull(
    "${width}×${height}".takeIf { width > 0 && height > 0 },
    formatFileSize(bytes).takeIf { bytes > 0 },
).joinToString(" · ")

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${(bytes shr 10).coerceAtLeast(1)} KB"
}

/** The device's photo library, newest first; [MediaFilter.album] narrows the query to one album. */
class DeviceGalleryClient(private val context: Context) : SourceClient {

    private val filesUri get() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val mediaSelection = "${FileColumns.MEDIA_TYPE} IN (?, ?)"
    private val mediaArgs = arrayOf(FileColumns.MEDIA_TYPE_IMAGE.toString(), FileColumns.MEDIA_TYPE_VIDEO.toString())

    /** Every album with its photo and video count, largest first. */
    suspend fun albums(): List<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val counts = HashMap<String, Int>()
        context.contentResolver.query(filesUri, arrayOf(FileColumns.BUCKET_DISPLAY_NAME), mediaSelection, mediaArgs, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { counts.merge(it, 1, Int::plus) }
        }
        counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    override suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter): RemotePage = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.DISPLAY_NAME, FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.WIDTH, FileColumns.HEIGHT, FileColumns.ORIENTATION, FileColumns.DURATION,
            FileColumns.DATE_ADDED, FileColumns.SIZE,
        )
        val args = Bundle().apply {
            val album = filter.album
            if (album == null) {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, mediaSelection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, mediaArgs)
            } else {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$mediaSelection AND ${FileColumns.BUCKET_DISPLAY_NAME} = ?")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, mediaArgs + album)
            }
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(FileColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            // One extra row tells whether another page exists.
            putInt(ContentResolver.QUERY_ARG_LIMIT, LOCAL_PAGE_SIZE + 1)
            putInt(ContentResolver.QUERY_ARG_OFFSET, page * LOCAL_PAGE_SIZE)
        }
        val items = mutableListOf<RemoteItem>()
        context.contentResolver.query(filesUri, projection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val isVideo = c.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
                val name = c.getString(2).orEmpty()
                val rotated = c.getInt(6) % 180 != 0
                val width = if (rotated) c.getInt(5) else c.getInt(4)
                val height = if (rotated) c.getInt(4) else c.getInt(5)
                val album = c.getString(3)?.ifBlank { null }
                val uri = ContentUris.withAppendedId(
                    if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id,
                ).toString()
                items += RemoteItem(
                    key = "local:media:$id",
                    sourceType = SourceType.GALLERY,
                    mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                    title = name.withoutExtension(),
                    author = album ?: source.name,
                    description = sizeLine(width, height, c.getLong(9)),
                    thumbnailUrl = uri,
                    previewUrl = uri,
                    downloadUrl = uri,
                    pageUrl = null,
                    width = width,
                    height = height,
                    durationSec = (c.getLong(7) / 1000).toInt(),
                    publishedAt = c.getLong(8) * 1000,
                    fileSize = c.getLong(9),
                    album = album,
                )
            }
        }
        val hasMore = items.size > LOCAL_PAGE_SIZE
        RemotePage(items.take(LOCAL_PAGE_SIZE), if (hasMore) page + 1 else null)
    }
}

/**
 * A folder (and its subfolders) the user granted through the system folder picker; the source
 * param is the tree URI. Listing happens on the first page and is reused for later ones.
 */
class DeviceFolderClient(private val context: Context) : SourceClient {

    private class Entry(val uri: Uri, val docId: String, val name: String, val mime: String, val folder: String, val modified: Long, val size: Long)

    private val listings = ConcurrentHashMap<Long, List<Entry>>()

    override suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter): RemotePage = withContext(Dispatchers.IO) {
        val tree = source.param.toUri()
        val entries = if (page == 0) scan(tree, source.name).also { listings[source.id] = it } else listings[source.id] ?: scan(tree, source.name)
        val slice = entries.drop(page * LOCAL_PAGE_SIZE).take(LOCAL_PAGE_SIZE)
        val hasMore = entries.size > (page + 1) * LOCAL_PAGE_SIZE
        RemotePage(slice.map { it.toItem(tree) }, if (hasMore) page + 1 else null)
    }

    /** Takes a lasting read grant for [tree] and returns the folder's name. */
    fun adopt(tree: Uri): String {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return context.contentResolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "本地文件夹"
    }

    fun release(tree: String) {
        runCatching { context.contentResolver.releasePersistableUriPermission(tree.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun scan(tree: Uri, rootName: String): List<Entry> {
        val result = mutableListOf<Entry>()
        val queue = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to rootName))
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE,
        )
        while (queue.isNotEmpty()) {
            val (parentId, folderName) = queue.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            context.contentResolver.query(children, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0)
                    val name = c.getString(1).orEmpty()
                    val mime = c.getString(2).orEmpty()
                    when {
                        mime == Document.MIME_TYPE_DIR -> if (!name.startsWith('.')) queue.addLast(docId to name)
                        mime.startsWith("image/") || mime.startsWith("video/") -> result += Entry(
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId),
                            docId = docId,
                            name = name,
                            mime = mime,
                            folder = folderName,
                            modified = c.getLong(3),
                            size = c.getLong(4),
                        )
                    }
                }
            }
        }
        return result.sortedByDescending { it.modified }
    }

    private fun Entry.toItem(tree: Uri): RemoteItem {
        val isVideo = mime.startsWith("video/")
        val probe = LocalMediaProbe.probe(context, uri, isVideo)
        val url = uri.toString()
        return RemoteItem(
            key = "local:doc:${tree.authority}:$docId",
            sourceType = SourceType.FOLDER,
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
            title = name.withoutExtension(),
            author = folder,
            description = sizeLine(probe.width, probe.height, size),
            album = folder,
            thumbnailUrl = url,
            previewUrl = url,
            downloadUrl = url,
            pageUrl = null,
            width = probe.width,
            height = probe.height,
            durationSec = probe.durationSec,
            publishedAt = modified,
            fileSize = size,
        )
    }
}

/** Reads size and duration of a local image or video without decoding it. */
object LocalMediaProbe {
    data class Info(val width: Int, val height: Int, val durationSec: Int)

    fun probe(context: Context, uri: Uri, isVideo: Boolean): Info = runCatching {
        if (isVideo) {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(context, uri)
                val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotated = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
                val duration = ((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000).toInt()
                if (rotated) Info(h, w, duration) else Info(w, h, duration)
            }
        } else {
            val resolver = context.contentResolver
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val rotated = resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } in ROTATED_ORIENTATIONS
            if (rotated) Info(opts.outHeight, opts.outWidth, 0) else Info(opts.outWidth, opts.outHeight, 0)
        }
    }.getOrDefault(Info(0, 0, 0))

    private val ROTATED_ORIENTATIONS = setOf(
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE,
    )
}
