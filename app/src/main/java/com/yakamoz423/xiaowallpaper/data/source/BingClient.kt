package com.yakamoz423.xiaowallpaper.data.source

import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.net.AppJson
import com.yakamoz423.xiaowallpaper.data.net.getString
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class BingClient(private val http: OkHttpClient) : SourceClient {

    @Serializable
    private data class Response(val images: List<Image> = emptyList())

    @Serializable
    private data class Image(
        val startdate: String,
        /** When the picture went live in its market, as UTC "yyyyMMddHHmm": that market's midnight. */
        val fullstartdate: String = "",
        val urlbase: String,
        val copyright: String = "",
        val title: String = "",
        val copyrightlink: String? = null,
    )

    override suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter): RemotePage {
        // The archive endpoint only reaches back ~15 days: idx 0..7 with n <= 8.
        val idx = if (page == 0) 0 else 7
        val market = source.param.ifBlank { "zh-CN" }
        val text = http.getString("$API_HOST/HPImageArchive.aspx?format=js&idx=$idx&n=8&mkt=$market")
        val images = AppJson.decodeFromString(Response.serializer(), text).images
        val items = images.map { it.toItem() }.let { if (page == 0) it else it.drop(1) }
        return RemotePage(items, nextPage = if (page == 0) 1 else null)
    }

    private fun Image.toItem(): RemoteItem {
        val id = urlbase.substringAfter("id=")
        // startdate is the UTC date of fullstartdate: the day before for markets east of UTC.
        val published = runCatching {
            LocalDateTime.parse(fullstartdate, FULL_START_DATE).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.recoverCatching {
            LocalDate.parse(startdate, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrDefault(0L)
        return RemoteItem(
            key = "bing:$id",
            sourceType = SourceType.BING,
            mediaType = MediaType.IMAGE,
            title = title.ifBlank { copyright.substringBefore(" (") },
            author = "必应",
            description = copyright,
            // 16:9 like the picture itself; 800x480 is 5:3.
            thumbnailUrl = "$HOST${urlbase}_640x360.jpg",
            previewUrl = "$HOST${urlbase}_1920x1080.jpg",
            downloadUrl = "$HOST${urlbase}_UHD.jpg",
            pageUrl = copyrightlink,
            width = 3840,
            height = 2160,
            publishedAt = published,
        )
    }

    private fun String.formatDate() =
        if (length == 8) "${substring(0, 4)}-${substring(4, 6)}-${substring(6, 8)}" else this

    private companion object {
        const val HOST = "https://www.bing.com"
        /** www.bing.com ignores mkt for mainland China addresses and always answers zh-CN. */
        const val API_HOST = "https://global.bing.com"
        val FULL_START_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm")
    }
}
