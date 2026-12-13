package com.yakamoz423.xiaowallpaper.data.filter

import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.db.pictureShapeOf
import com.yakamoz423.xiaowallpaper.data.db.shape
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import com.yakamoz423.xiaowallpaper.media.MediaRef

fun WallpaperEntity.filterFacts(origin: Origin) = FilterFacts(
    mediaType = mediaType,
    durationSec = durationSec,
    shape = shape,
    tags = tags,
    title = title,
    description = description,
    author = author,
    origin = origin,
    inRotation = inRotation,
    downloading = status != DownloadStatus.READY && !MediaRef.isUri(localPath),
)

/**
 * [meta] fills in what the list endpoint left out; until it arrives a Bilibili video's shape is
 * unknown. Keywords match the title alone, as saved auto-update rules expect.
 */
fun RemoteItem.filterFacts(meta: RemoteMetaEntity?) = FilterFacts(
    mediaType = mediaType,
    durationSec = durationSec,
    shape = meta?.let { pictureShapeOf(it.width, it.height) } ?: pictureShapeOf(width, height),
    tags = meta?.tags.orEmpty(),
    title = title,
    album = album,
)

/** Whether matching [this] against remote items needs their fetched details. */
val MediaFilter.needsDetails get() = shape != null || tags.isNotEmpty()
