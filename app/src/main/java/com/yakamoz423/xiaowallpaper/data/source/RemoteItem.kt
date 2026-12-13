package com.yakamoz423.xiaowallpaper.data.source

import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter

/** An item offered by a remote source that can be added to the library. */
data class RemoteItem(
    val key: String,
    val sourceType: SourceType,
    val mediaType: MediaType,
    val title: String,
    /** Who published it: the uploader, or the site name. */
    val author: String,
    val description: String,
    val thumbnailUrl: String,
    /** A larger image for the in-app preview. */
    val previewUrl: String,
    /** Null when the file URL has to be resolved at download time. */
    val downloadUrl: String?,
    val pageUrl: String?,
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Int = 0,
    val publishedAt: Long = 0,
    /** Known up front only for local files. */
    val fileSize: Long = 0,
    /** The photo album of a gallery item, or the folder of a folder item. */
    val album: String? = null,
    /** Full-size cover, for video items that can also be added as a static wallpaper. */
    val coverUrl: String? = null,
) {
    fun toEntity(sourceId: Long? = null) = WallpaperEntity(
        sourceKey = key,
        sourceId = sourceId,
        sourceType = sourceType,
        mediaType = mediaType,
        title = title,
        author = author,
        description = description,
        publishedAt = publishedAt,
        thumbnailUrl = thumbnailUrl,
        downloadUrl = downloadUrl,
        pageUrl = pageUrl,
        width = width,
        height = height,
        durationSec = durationSec,
        fileSize = fileSize,
        tags = listOfNotNull(album),
    )

    /** The static cover of a video item, as its own library entry. */
    fun asCoverImage(): RemoteItem? = coverUrl?.let {
        copy(
            key = key.replaceBefore(':', key.substringBefore(':') + "cover"),
            mediaType = MediaType.IMAGE,
            downloadUrl = it,
            durationSec = 0,
            coverUrl = null,
        )
    }
}

data class RemotePage(val items: List<RemoteItem>, val nextPage: Int?)

/** Per-item details that list endpoints leave out. */
data class RemoteDetails(
    val width: Int,
    val height: Int,
    val tags: List<String>,
    val description: String = "",
    val publishedAt: Long = 0,
)

interface SourceClient {
    /**
     * Loads one page of items. The first page is 0. A client may apply parts of [filter] itself
     * (the gallery queries a single album); callers still match the results against it.
     */
    suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter = MediaFilter()): RemotePage
}
