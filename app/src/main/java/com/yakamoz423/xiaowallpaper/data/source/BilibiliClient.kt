package com.yakamoz423.xiaowallpaper.data.source

import android.net.Uri
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.net.AppJson
import com.yakamoz423.xiaowallpaper.data.net.BROWSER_UA
import com.yakamoz423.xiaowallpaper.data.net.BiliCookieJar
import com.yakamoz423.xiaowallpaper.data.net.await
import com.yakamoz423.xiaowallpaper.data.net.getString
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Cookie
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

class BiliException(message: String) : IOException(message)

data class BiliUser(val mid: String, val name: String, val face: String?, val fans: Int = 0, val videos: Int = 0)

data class BiliStream(val url: String, val backupUrls: List<String>, val width: Int, val height: Int, val tag: String)

/** DASH streams of a video; [audio] is null for silent videos and has no size. */
data class BiliPlayback(val video: BiliStream, val audio: BiliStream?)

sealed interface QrPollResult {
    data object Waiting : QrPollResult
    data object Scanned : QrPollResult
    data object Expired : QrPollResult
    data class Success(val cookie: String) : QrPollResult
}

class BilibiliClient(
    private val http: OkHttpClient,
    private val cookieJar: BiliCookieJar,
    private val settings: SettingsRepository,
) : SourceClient {

    @Serializable
    private data class Resp<T>(val code: Int, val message: String = "", val data: T? = null)

    @Serializable
    private data class Spi(@SerialName("b_3") val b3: String, @SerialName("b_4") val b4: String = "")

    @Serializable
    private data class ArchivePage(val archives: List<Archive> = emptyList(), val page: PageInfo? = null)

    @Serializable
    private data class PageInfo(val num: Int = 1, val size: Int = 0, val total: Int = 0)

    @Serializable
    private data class Archive(
        val bvid: String,
        val title: String,
        val pic: String,
        val duration: Int = 0,
        val pubdate: Long = 0,
        val desc: String = "",
        val stat: Stat? = null,
    )

    @Serializable
    private data class Stat(val view: Long = 0)

    @Serializable
    private data class CardData(val card: Card)

    @Serializable
    private data class Card(val mid: String, val name: String, val face: String? = null, val fans: Int = 0)

    @Serializable
    private data class SearchData(val result: List<SearchUser> = emptyList())

    @Serializable
    private data class SearchUser(
        val mid: Long,
        val uname: String,
        val upic: String? = null,
        val fans: Int = 0,
        val videos: Int = 0,
    )

    @Serializable
    private data class PageListItem(val cid: Long, val dimension: Dimension? = null)

    @Serializable
    private data class Dimension(val width: Int = 0, val height: Int = 0, val rotate: Int = 0)

    @Serializable
    private data class PlayUrl(val dash: Dash? = null)

    @Serializable
    private data class Dash(val video: List<DashVideo> = emptyList(), val audio: List<DashAudio>? = null)

    @Serializable
    private data class DashAudio(val id: Int, val baseUrl: String, val backupUrl: List<String>? = null)

    @Serializable
    private data class DashVideo(
        val id: Int,
        val codecid: Int,
        val width: Int = 0,
        val height: Int = 0,
        val baseUrl: String,
        val backupUrl: List<String>? = null,
    )

    @Serializable
    private data class QrGenerate(val url: String, @SerialName("qrcode_key") val key: String)

    @Serializable
    private data class QrPoll(val code: Int, val url: String = "", val message: String = "")

    @Serializable
    private data class VideoTag(@SerialName("tag_name") val name: String, @SerialName("tag_type") val type: String = "")

    @Serializable
    private data class ViewDetail(
        @SerialName("View") val view: ViewInfo,
        @SerialName("Tags") val tags: List<VideoTag> = emptyList(),
    )

    @Serializable
    private data class ViewInfo(val dimension: Dimension? = null, val desc: String = "", val pubdate: Long = 0)

    @Serializable
    private data class Nav(val isLogin: Boolean = false, val uname: String? = null)

    override suspend fun load(source: SourceEntity, page: Int, filter: MediaFilter): RemotePage {
        val pn = page + 1
        val data = api(
            "$API/x/series/recArchivesByKeywords?mid=${source.param}&keywords=&ps=$PAGE_SIZE&pn=$pn&orderby=pubdate",
            ArchivePage.serializer(),
        )
        val items = data.archives.map { it.toItem(source.name) }
        val total = data.page?.total ?: 0
        return RemotePage(items, if (items.isNotEmpty() && pn * PAGE_SIZE < total) page + 1 else null)
    }

    /** Video size and the uploader's tags, without event topics ("原神UP主激励计划") and BGM credits. */
    suspend fun details(bvid: String): RemoteDetails {
        val data = api("$API/x/web-interface/view/detail?bvid=$bvid", ViewDetail.serializer())
        val dim = data.view.dimension
        val rotated = dim?.rotate == 1
        return RemoteDetails(
            width = (if (rotated) dim?.height else dim?.width) ?: 0,
            height = (if (rotated) dim?.width else dim?.height) ?: 0,
            tags = data.tags
                .filter { it.type !in IGNORED_TAG_TYPES }
                .map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .distinct(),
            description = data.view.desc.cleanDesc(),
            publishedAt = data.view.pubdate * 1000,
        )
    }

    suspend fun user(mid: String): BiliUser {
        val card = api("$API/x/web-interface/card?mid=$mid", CardData.serializer()).card
        return BiliUser(card.mid, card.name, card.face?.https(), card.fans)
    }

    /** Accepts a UID, a space link or a nickname. */
    suspend fun resolveUser(input: String): List<BiliUser> {
        val text = input.trim()
        val mid = Regex("""space\.bilibili\.com/(\d+)""").find(text)?.groupValues?.get(1)
            ?: text.removePrefix("UID:").removePrefix("uid:").trim().takeIf { s -> s.all { it.isDigit() } && s.isNotEmpty() }
        if (mid != null) return listOf(user(mid))
        val encoded = URLEncoder.encode(text, "UTF-8")
        return api("$API/x/web-interface/search/type?search_type=bili_user&keyword=$encoded", SearchData.serializer())
            .result.take(10)
            .map { BiliUser(it.mid.toString(), it.uname.stripTags(), it.upic?.https(), it.fans, it.videos) }
    }

    /** Picks the best video-only DASH stream not above [maxQn]. */
    suspend fun resolveStream(bvid: String, maxQn: Int): BiliStream = resolvePlayback(bvid, maxQn).video

    /** [resolveStream] plus the best audio stream. */
    suspend fun resolvePlayback(bvid: String, maxQn: Int): BiliPlayback {
        val page = api("$API/x/player/pagelist?bvid=$bvid", ListSerializer(PageListItem.serializer()))
            .firstOrNull() ?: throw BiliException("视频没有分P")
        val play = api(
            "$API/x/player/playurl?bvid=$bvid&cid=${page.cid}&qn=$maxQn&fnval=4048&fnver=0&fourk=1",
            PlayUrl.serializer(),
        )
        val videos = play.dash?.video.orEmpty()
        if (videos.isEmpty()) throw BiliException("未获取到视频流")
        val eligible = videos.filter { it.id <= maxQn }.ifEmpty { videos }
        val bestQn = eligible.maxOf { it.id }
        val best = eligible.filter { it.id == bestQn }.minBy { CODEC_PREFERENCE.indexOf(it.codecid).let { i -> if (i < 0) 99 else i } }
        val video = BiliStream(
            url = best.baseUrl,
            backupUrls = best.backupUrl.orEmpty(),
            width = best.width,
            height = best.height,
            tag = "q${best.id}c${best.codecid}",
        )
        // Audio ids rank quality: 30216 (64K) < 30232 (132K) < 30280 (192K).
        val audio = play.dash?.audio?.maxByOrNull { it.id }?.let {
            BiliStream(url = it.baseUrl, backupUrls = it.backupUrl.orEmpty(), width = 0, height = 0, tag = "a${it.id}")
        }
        return BiliPlayback(video, audio)
    }

    suspend fun qrGenerate(): Pair<String, String> {
        val data = api("$PASSPORT/x/passport-login/web/qrcode/generate", QrGenerate.serializer(), needDeviceId = false)
        return data.url to data.key
    }

    suspend fun qrPoll(key: String): QrPollResult {
        val request = Request.Builder()
            .url("$PASSPORT/x/passport-login/web/qrcode/poll?qrcode_key=$key")
            .header("User-Agent", BROWSER_UA)
            .header("Referer", REFERER)
            .build()
        val (text, issued) = http.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.string() to Cookie.parseAll(response.request.url, response.headers)
        }
        // Risk-control HTML page; the caller polls again shortly.
        if (text.trimStart().startsWith("<")) return QrPollResult.Waiting
        val data = AppJson.decodeFromString(Resp.serializer(QrPoll.serializer()), text).data
            ?: throw BiliException("B站接口返回为空")
        return when (data.code) {
            0 -> {
                // Login cookies arrive as Set-Cookie headers; older responses also repeated them in the URL query.
                val query = data.url.takeIf { it.isNotEmpty() }?.let(Uri::parse)
                val cookie = LOGIN_COOKIES.mapNotNull { name ->
                    val value = issued.lastOrNull { it.name == name }?.value ?: query?.getQueryParameter(name)
                    value?.let { "$name=$it" }
                }.joinToString("; ")
                if (cookie.contains("SESSDATA")) QrPollResult.Success(cookie) else throw BiliException("登录返回缺少 SESSDATA")
            }
            86090 -> QrPollResult.Scanned
            86038 -> QrPollResult.Expired
            else -> QrPollResult.Waiting
        }
    }

    /** Returns the user name if [cookie] is a valid login. */
    suspend fun verifyLogin(cookie: String): String? {
        val previous = cookieJar.loginCookie
        cookieJar.loginCookie = cookie
        return try {
            val nav = api("$API/x/web-interface/nav", Nav.serializer(), allowNonZero = true, syncLogin = false)
            if (nav.isLogin) nav.uname ?: "" else null
        } finally {
            cookieJar.loginCookie = previous
        }
    }

    private suspend fun <T> api(
        url: String,
        serializer: KSerializer<T>,
        needDeviceId: Boolean = true,
        allowNonZero: Boolean = false,
        syncLogin: Boolean = true,
    ): T {
        if (syncLogin) cookieJar.loginCookie = settings.biliCookie.first()
        if (needDeviceId) ensureDeviceId()
        var lastError: Exception? = null
        // The API intermittently answers with an HTML risk-control page; a retry usually passes.
        repeat(4) { attempt ->
            if (attempt > 0) delay(400L * attempt)
            try {
                val text = http.getString(url, mapOf("Referer" to "https://www.bilibili.com/"))
                if (text.trimStart().startsWith("<")) {
                    lastError = BiliException("被 B 站风控拦截，请稍后重试")
                    return@repeat
                }
                val resp = AppJson.decodeFromString(Resp.serializer(serializer), text)
                if (resp.code != 0 && !allowNonZero) throw BiliException("B站接口错误 ${resp.code}: ${resp.message}")
                return resp.data ?: throw BiliException("B站接口返回为空 (${resp.code})")
            } catch (e: BiliException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: BiliException("请求失败")
    }

    private suspend fun ensureDeviceId() {
        if (cookieJar.hasDeviceId()) return
        val text = http.getString("$API/x/frontend/finger/spi")
        val spi = AppJson.decodeFromString(Resp.serializer(Spi.serializer()), text).data ?: return
        cookieJar.putDeviceCookie("buvid3", spi.b3)
        if (spi.b4.isNotEmpty()) cookieJar.putDeviceCookie("buvid4", spi.b4)
    }

    private fun Archive.toItem(upName: String): RemoteItem {
        val cover = pic.https()
        return RemoteItem(
            key = "bili:$bvid",
            sourceType = SourceType.BILIBILI_UP,
            mediaType = MediaType.VIDEO,
            title = title,
            author = upName,
            description = desc.cleanDesc(),
            thumbnailUrl = "$cover@480w_270h_1c.webp",
            previewUrl = "$cover@1280w.webp",
            downloadUrl = null,
            pageUrl = "https://www.bilibili.com/video/$bvid",
            durationSec = duration,
            publishedAt = pubdate * 1000,
            coverUrl = cover,
        )
    }

    companion object {
        const val REFERER = "https://www.bilibili.com/"
        /** What B站's CDN requires of stream requests. */
        val STREAM_HEADERS = mapOf("Referer" to REFERER, "User-Agent" to BROWSER_UA)
        private const val API = "https://api.bilibili.com"
        private const val PASSPORT = "https://passport.bilibili.com"
        private const val PAGE_SIZE = 30
        /** HEVC, AVC, AV1. */
        private val CODEC_PREFERENCE = listOf(12, 7, 13)
        private val LOGIN_COOKIES = listOf("DedeUserID", "DedeUserID__ckMd5", "SESSDATA", "bili_jct")
        private val IGNORED_TAG_TYPES = setOf("topic", "bgm")

        fun bvidOf(key: String): String = key.substringAfter(':')

        private fun String.https() = when {
            startsWith("//") -> "https:$this"
            startsWith("http://") -> "https://" + removePrefix("http://")
            else -> this
        }

        private fun String.stripTags() = replace(Regex("<[^>]+>"), "")

        /** Uploaders without a description get "-"; keep the first line only. */
        private fun String.cleanDesc() = trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.takeUnless { it == "-" }.orEmpty()
    }
}

fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
