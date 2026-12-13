package com.yakamoz423.xiaowallpaper.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

enum class MediaType { IMAGE, VIDEO }

enum class SourceType { BING, BILIBILI_UP, WALLHAVEN, GALLERY, FOLDER }

/** Gallery and folder items are referenced in place by a `content://` URI rather than downloaded. */
val SourceType.isLocal get() = this == SourceType.GALLERY || this == SourceType.FOLDER

enum class DownloadStatus { PENDING, DOWNLOADING, READY, FAILED }

/** A wallpaper that lives in the user's library. */
@Entity(
    tableName = "wallpapers",
    indices = [Index(value = ["sourceKey"], unique = true)],
)
data class WallpaperEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Globally unique key, e.g. `bing:OHR.Foo_ZH-CN123`, `bili:BV1xx`, `local:media:42`. */
    val sourceKey: String,
    val sourceType: SourceType,
    val mediaType: MediaType,
    val title: String,
    val thumbnailUrl: String? = null,
    /** Direct file URL. Null when it must be resolved at download time (Bilibili videos). */
    val downloadUrl: String? = null,
    val pageUrl: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Int = 0,
    val localPath: String? = null,
    val fileSize: Long = 0,
    val status: DownloadStatus = DownloadStatus.PENDING,
    val progress: Int = 0,
    val error: String? = null,
    val inRotation: Boolean = true,
    val addedAt: Long = System.currentTimeMillis(),
    /** Labels from the source plus the user's own edits. */
    val tags: List<String> = emptyList(),
    /** Source tags are requested only once, so tags the user removed do not come back. */
    val tagsFetched: Boolean = false,
    /** Who published it: the Bilibili uploader, the site name, or the album or folder of a local file. */
    val author: String = "",
    val description: String = "",
    /** When the source published it (the file date for local files); 0 if unknown. */
    val publishedAt: Long = 0,
    /** The [SourceEntity] it was added from; null once that source is removed. */
    val sourceId: Long? = null,
)

enum class PictureShape(val label: String) { LANDSCAPE("横屏"), PORTRAIT("竖屏"), SQUARE("方形") }

/** Null while the size is still unknown. */
fun pictureShapeOf(width: Int, height: Int): PictureShape? {
    if (width <= 0 || height <= 0) return null
    val ratio = width.toFloat() / height
    return when {
        ratio > 1.1f -> PictureShape.LANDSCAPE
        ratio < 0.9f -> PictureShape.PORTRAIT
        else -> PictureShape.SQUARE
    }
}

/** Null while the size is still unknown (not downloaded yet). */
val WallpaperEntity.shape: PictureShape? get() = pictureShapeOf(width, height)

val SourceType.label: String
    get() = when (this) {
        SourceType.BING -> "必应壁纸"
        SourceType.BILIBILI_UP -> "哔哩哔哩"
        SourceType.WALLHAVEN -> "Wallhaven"
        SourceType.GALLERY -> SourceNames.GALLERY
        SourceType.FOLDER -> "本地文件"
    }

/** The titles new sources get. */
object SourceNames {
    const val GALLERY = "相册图库"

    val BING_MARKETS = listOf(
        "zh-CN" to "中国", "en-US" to "美国", "ja-JP" to "日本", "en-GB" to "英国",
        "de-DE" to "德国", "fr-FR" to "法国", "en-AU" to "澳大利亚", "en-IN" to "印度",
    )

    fun bing(market: String) = "必应" + (BING_MARKETS.firstOrNull { it.first.equals(market, ignoreCase = true) }?.second ?: market)

    fun wallhaven(keyword: String) = keyword.trim().ifEmpty { "本月热门" }
}

class Converters {
    @TypeConverter
    fun tagsToString(tags: List<String>): String = joinTags(tags)

    @TypeConverter
    fun stringToTags(value: String): List<String> = if (value.isEmpty()) emptyList() else value.split(TAG_SEPARATOR)

    companion object {
        private const val TAG_SEPARATOR = "\n"

        fun joinTags(tags: List<String>) = tags.joinToString(TAG_SEPARATOR)
    }
}

/** A configured wallpaper source the user can browse and subscribe to. */
@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: SourceType,
    val name: String,
    /** Bing: market (zh-CN); Bilibili: UP mid; Wallhaven: search keyword; folder: tree URI; gallery: empty. */
    val param: String,
    val avatarUrl: String? = null,
    /** Automatically add newly published items to the library. */
    val autoAdd: Boolean = false,
    /** Only items published after this instant are auto-added. */
    val autoAddSince: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** The gallery filter, a [com.yakamoz423.xiaowallpaper.data.filter.MediaFilter] as JSON. */
    val filterJson: String = "",
    /** The gallery filter as it was when auto-add was (re-)enabled; later gallery edits do not change it. */
    val autoAddFilterJson: String = "",
)

/** Details a source's list endpoint lacks (Bilibili size and tags, Wallhaven tags), cached per item. */
@Entity(tableName = "remote_meta")
data class RemoteMetaEntity(
    /** The item's [WallpaperEntity.sourceKey] form, e.g. `bili:BV1xx`. */
    @PrimaryKey val sourceKey: String,
    val width: Int,
    val height: Int,
    val tags: List<String>,
    val description: String = "",
    val publishedAt: Long = 0,
)
