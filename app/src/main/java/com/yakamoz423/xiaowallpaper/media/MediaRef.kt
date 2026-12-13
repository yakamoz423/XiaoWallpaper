package com.yakamoz423.xiaowallpaper.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.File
import java.io.InputStream

/**
 * Where a library item's media lives ([com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity.localPath]):
 * an app-owned file path for downloads, or a `content://` URI for items referenced from a local
 * source, which the app neither copies nor deletes and may lose access to.
 */
object MediaRef {
    fun isUri(path: String?) = path?.startsWith(ContentResolver.SCHEME_CONTENT + ":") == true

    fun uri(path: String): Uri = if (isUri(path)) path.toUri() else Uri.fromFile(File(path))

    /** A Coil model. */
    fun model(path: String): Any = if (isUri(path)) path.toUri() else File(path)

    fun exists(context: Context, path: String): Boolean = if (isUri(path)) {
        runCatching { context.contentResolver.openFileDescriptor(path.toUri(), "r")?.use { true } }.getOrNull() == true
    } else {
        File(path).exists()
    }

    fun size(context: Context, path: String): Long = if (isUri(path)) {
        runCatching {
            context.contentResolver.query(path.toUri(), arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
            }
        }.getOrNull() ?: 0L
    } else {
        File(path).length()
    }

    fun open(context: Context, path: String): InputStream? =
        if (isUri(path)) context.contentResolver.openInputStream(path.toUri()) else File(path).inputStream()

    fun imageSource(context: Context, path: String): ImageDecoder.Source =
        if (isUri(path)) ImageDecoder.createSource(context.contentResolver, path.toUri()) else ImageDecoder.createSource(File(path))

    fun decodeBounds(context: Context, path: String, options: BitmapFactory.Options) {
        open(context, path)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    fun setDataSource(extractor: MediaExtractor, context: Context, path: String) =
        if (isUri(path)) extractor.setDataSource(context, path.toUri(), null) else extractor.setDataSource(path)

    fun setDataSource(retriever: MediaMetadataRetriever, context: Context, path: String) =
        if (isUri(path)) retriever.setDataSource(context, path.toUri()) else retriever.setDataSource(path)

    /** A file name stem unique to [path], for derived files such as loop variants. */
    fun stem(path: String): String =
        if (isUri(path)) "ref_" + java.util.UUID.nameUUIDFromBytes(path.toByteArray()) else File(path).nameWithoutExtension
}
