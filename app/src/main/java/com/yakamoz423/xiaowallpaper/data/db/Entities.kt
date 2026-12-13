package com.yakamoz423.xiaowallpaper.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

enum class MediaType { IMAGE, VIDEO }

/**
 * [GALLERY] and [FOLDER] are local wallpaper sources; what they add to the library is copied in
 * and stored as [LOCAL], like files imported before those sources existed.
 */
enum class SourceType { BING, BILIBILI_UP, WALLHAVEN, LOCAL, GALLERY, FOLDER }

enum class DownloadStatus { PENDING, DOWNLOADING, READY, FAILED }

/** A wallpaper that lives in the user's library. */
@Entity(
    tableName = "wallpapers",
    indices = [Index(value = ["sourceKey"], unique = true)],
)
data class WallpaperEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Globally unique key, e.g. `bing:OHR.Foo_ZH-CN123`, `bili:BV1xx`, `local:uuid`. */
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
    @ColumnInfo(defaultValue = "") val tags: List<String> = emptyList(),
    /** Source tags are requested only once, so tags the user removed do not come back. */
    @ColumnInfo(defaultValue = "0") val tagsFetched: Boolean = false,
    /** Who published it: the Bilibili uploader, 必应, Wallhaven or 本地导入. */
    @ColumnInfo(defaultValue = "") val author: String = "",
    @ColumnInfo(defaultValue = "") val description: String = "",
    /** When the source published it (import time for local files); 0 if unknown. */
    @ColumnInfo(defaultValue = "0") val publishedAt: Long = 0,
    /** [author], [description] and [publishedAt] arrive with the item; rows from before they existed get them fetched. */
    @ColumnInfo(defaultValue = "1") val infoFetched: Boolean = true,
    /** The [SourceEntity] it was added from; null for older imports, or once that source is removed. */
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
        SourceType.LOCAL, SourceType.FOLDER -> "本地文件"
    }

/** The titles new sources get; [AppDatabase]'s 7→8 migration gave existing sources the same. */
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
    @ColumnInfo(defaultValue = "") val filterJson: String = "",
    /** The gallery filter as it was when auto-add was (re-)enabled; later gallery edits do not change it. */
    @ColumnInfo(defaultValue = "") val autoAddFilterJson: String = "",
)

/** Details a source's list endpoint lacks (Bilibili size and tags, Wallhaven tags), cached per item. */
@Entity(tableName = "remote_meta")
data class RemoteMetaEntity(
    /** The item's [WallpaperEntity.sourceKey] form, e.g. `bili:BV1xx`. */
    @PrimaryKey val sourceKey: String,
    val width: Int,
    val height: Int,
    val tags: List<String>,
    val fetchedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "") val description: String = "",
    @ColumnInfo(defaultValue = "0") val publishedAt: Long = 0,
)
