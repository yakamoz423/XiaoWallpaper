package com.yakamoz423.xiaowallpaper.data.source

import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.net.AppJson
import com.yakamoz423.xiaowallpaper.data.net.getString
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Wallhaven public API, SFW only. */
class WallhavenClient(private val http: OkHttpClient) : SourceClient {

    @Serializable
    private data class Response(val data: List<Wallpaper> = emptyList(), val meta: Meta? = null)

    @Serializable
    private data class Meta(
        @SerialName("current_page") val currentPage: Int = 1,
        @SerialName("last_page") val lastPage: Int = 1,
    )

    @Serializable
    private data class Wallpaper(
        val id: String,
        val url: String,
        val path: String,
        val resolution: String = "",
        @SerialName("dimension_x") val width: Int = 0,
        @SerialName("dimension_y") val height: Int = 0,
        @SerialName("created_at") val createdAt: String = "",
        val category: String = "",
        val thumbs: Thumbs,
    )

    @Serializable
    private data class Thumbs(val large: String, val original: String)

    override suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter): RemotePage {
        val keyword = source.param.trim()
        val sorting = if (keyword.isEmpty()) "toplist&topRange=1M" else "relevance"
        val url = buildString {
            append("https://wallhaven.cc/api/v1/search?categories=110&purity=100&atleast=1920x1080")
            append("&sorting=").append(sorting)
            append("&page=").append(page + 1)
            if (keyword.isNotEmpty()) append("&q=").append(URLEncoder.encode(keyword, "UTF-8"))
        }
        val response = AppJson.decodeFromString(Response.serializer(), http.getString(url))
        val meta = response.meta
        val hasMore = meta != null && meta.currentPage < meta.lastPage
        return RemotePage(response.data.map { it.toItem() }, if (hasMore) page + 1 else null)
    }

    /** Size and the most relevant tags of wallpaper [id]; Wallhaven lists dozens per image. */
    suspend fun details(id: String): RemoteDetails {
        val data = AppJson.decodeFromString(Detail.serializer(), http.getString("https://wallhaven.cc/api/v1/w/$id")).data
        return RemoteDetails(data.width, data.height, data.tags.take(MAX_TAGS).map { it.name }, publishedAt = parseTime(data.createdAt))
    }

    private fun parseTime(createdAt: String) = runCatching {
        LocalDateTime.parse(createdAt, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toInstant(ZoneOffset.UTC).toEpochMilli()
    }.getOrDefault(0L)

    @Serializable
    private data class Detail(val data: DetailData)

    @Serializable
    private data class DetailData(
        @SerialName("dimension_x") val width: Int = 0,
        @SerialName("dimension_y") val height: Int = 0,
        @SerialName("created_at") val createdAt: String = "",
        val tags: List<Tag> = emptyList(),
    )

    @Serializable
    private data class Tag(val name: String)

    private fun Wallpaper.toItem() = RemoteItem(
        key = "wallhaven:$id",
        sourceType = SourceType.WALLHAVEN,
        mediaType = MediaType.IMAGE,
        title = "Wallhaven $id",
        author = "Wallhaven",
        description = "$resolution · $category",
        thumbnailUrl = thumbs.large,
        previewUrl = thumbs.original,
        downloadUrl = path,
        pageUrl = url,
        width = width,
        height = height,
        publishedAt = parseTime(createdAt),
    )

    private companion object {
        const val MAX_TAGS = 8
    }
}
