package com.yakamoz423.xiaowallpaper.data.filter

import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.PictureShape
import com.yakamoz423.xiaowallpaper.data.net.AppJson
import kotlinx.serialization.Serializable

/** Media kind and video length in one facet; the length buckets only match videos. */
enum class DurationFilter(val label: String, private val seconds: IntRange?) {
    STATIC("静态", null),
    DYNAMIC("动态", null),
    UNDER_15("15 秒内", 0..15),
    UNDER_30("15–30 秒", 16..30),
    UNDER_60("30 秒–1 分钟", 31..60),
    UNDER_300("1–5 分钟", 61..300),
    LONGER("5 分钟以上", 301..Int.MAX_VALUE),
    ;

    fun matches(mediaType: MediaType, durationSec: Int): Boolean = when (this) {
        STATIC -> mediaType == MediaType.IMAGE
        DYNAMIC -> mediaType == MediaType.VIDEO
        else -> mediaType == MediaType.VIDEO && durationSec in seconds!!
    }

    val isLengthBucket get() = seconds != null
}

/** The wallpaper source a library item came from, or a stand-in label once that is unknown. */
@Serializable
data class Origin(val sourceId: Long?, val label: String)

/** What the filters look at, for library items and remote items alike. */
data class FilterFacts(
    val mediaType: MediaType,
    val durationSec: Int,
    /** Null while unknown, e.g. a Bilibili video whose details are still loading. */
    val shape: PictureShape?,
    val tags: List<String>,
    val title: String,
    val description: String = "",
    val author: String = "",
    /** Library items only. */
    val origin: Origin? = null,
    /** Library items only. */
    val inRotation: Boolean? = null,
    val downloading: Boolean = false,
    /** The photo album (MediaStore bucket) of a gallery item. */
    val album: String? = null,
)

enum class Facet { ALBUM, SHAPE, DURATION, SOURCE, ROTATION, TAGS, KEYWORD, DOWNLOADING }

@Serializable
data class MediaFilter(
    val shape: PictureShape? = null,
    val duration: DurationFilter? = null,
    val origin: Origin? = null,
    /** True for items in the rotation, false for excluded ones. */
    val inRotation: Boolean? = null,
    /** Matches items carrying any of these tags. */
    val tags: Set<String> = emptySet(),
    /** Case-insensitive substring of the title, description or author. */
    val keyword: String = "",
    val downloadingOnly: Boolean = false,
    val album: String? = null,
) {
    val isActive get() = this != MediaFilter()

    fun matches(f: FilterFacts, ignoring: Facet? = null): Boolean =
        (ignoring == Facet.ALBUM || album == null || f.album == album) &&
            (ignoring == Facet.SHAPE || shape == null || f.shape == shape) &&
            (ignoring == Facet.DURATION || duration == null || duration.matches(f.mediaType, f.durationSec)) &&
            (ignoring == Facet.SOURCE || origin == null || f.origin == origin) &&
            (ignoring == Facet.ROTATION || inRotation == null || f.inRotation == inRotation) &&
            (ignoring == Facet.TAGS || tags.isEmpty() || f.tags.any { it in tags }) &&
            (ignoring == Facet.KEYWORD || keyword.isBlank() || f.containsText(keyword.trim())) &&
            (ignoring == Facet.DOWNLOADING || !downloadingOnly || f.downloading)

    private fun FilterFacts.containsText(text: String) =
        title.contains(text, ignoreCase = true) || description.contains(text, ignoreCase = true) || author.contains(text, ignoreCase = true)

    /** Short description, e.g. "竖屏 · 15 秒内 · 2 个标签". */
    fun summary(): String = listOfNotNull(
        album?.let { "相册「$it」" },
        shape?.label,
        duration?.label,
        origin?.label,
        inRotation?.let(::rotationLabel),
        when (tags.size) {
            0 -> null
            1 -> "标签「${tags.first()}」"
            else -> "${tags.size} 个标签"
        },
        keyword.takeIf { it.isNotBlank() }?.let { "含「${it.trim()}」" },
    ).joinToString(" · ")

    fun toJson(): String = if (isActive) AppJson.encodeToString(serializer(), this) else ""

    companion object {
        fun fromJson(json: String): MediaFilter =
            if (json.isBlank()) MediaFilter() else runCatching { AppJson.decodeFromString(serializer(), json) }.getOrDefault(MediaFilter())
    }
}

fun rotationLabel(inRotation: Boolean) = if (inRotation) "在轮播中" else "已排除"

/** For every facet, how many items each option would leave given the other active filters. */
data class FacetCounts(
    /** Every item, ignoring the filters. */
    val total: Int = 0,
    val shape: Map<PictureShape, Int> = emptyMap(),
    val duration: Map<DurationFilter, Int> = emptyMap(),
    val source: Map<Origin, Int> = emptyMap(),
    val rotation: Map<Boolean, Int> = emptyMap(),
    /** Most used first. */
    val tags: List<Pair<String, Int>> = emptyList(),
    val downloading: Int = 0,
    /** Largest first. */
    val albums: List<Pair<String, Int>> = emptyList(),
)

fun <T> MediaFilter.countFacets(items: List<T>, factsOf: (T) -> FilterFacts): FacetCounts {
    val facts = items.map(factsOf)
    fun without(facet: Facet) = facts.filter { matches(it, ignoring = facet) }
    return FacetCounts(
        total = facts.size,
        shape = without(Facet.SHAPE).mapNotNull { it.shape }.groupingBy { it }.eachCount(),
        duration = without(Facet.DURATION).let { base ->
            DurationFilter.entries.associateWith { d -> base.count { d.matches(it.mediaType, it.durationSec) } }
        },
        source = without(Facet.SOURCE).mapNotNull { it.origin }.groupingBy { it }.eachCount(),
        rotation = without(Facet.ROTATION).mapNotNull { it.inRotation }.groupingBy { it }.eachCount(),
        tags = without(Facet.TAGS).flatMap { it.tags.distinct() }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value },
        downloading = without(Facet.DOWNLOADING).count { it.downloading },
        albums = without(Facet.ALBUM).mapNotNull { it.album }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key to it.value },
    )
}
