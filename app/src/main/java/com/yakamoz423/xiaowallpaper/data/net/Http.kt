package com.yakamoz423.xiaowallpaper.data.net

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"

val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/**
 * Cookie jar that only cares about bilibili.com. Device-id cookies (buvid3 etc.) are kept in memory
 * and the optional login cookie string is injected from settings.
 */
class BiliCookieJar : CookieJar {
    private val deviceCookies = ConcurrentHashMap<String, String>()

    @Volatile
    var loginCookie: String? = null

    fun hasDeviceId(): Boolean = deviceCookies.containsKey("buvid3")

    fun putDeviceCookie(name: String, value: String) {
        deviceCookies[name] = value
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!url.host.endsWith("bilibili.com")) return
        cookies.filter { it.name.startsWith("buvid") || it.name == "b_nut" }
            .forEach { deviceCookies[it.name] = it.value }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!url.host.endsWith("bilibili.com")) return emptyList()
        val all = LinkedHashMap(deviceCookies)
        loginCookie?.split(';')?.forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) all[part.substring(0, idx).trim()] = part.substring(idx + 1).trim()
        }
        return all.mapNotNull { (name, value) ->
            runCatching {
                Cookie.Builder().name(name).value(value).domain("bilibili.com").path("/").build()
            }.getOrNull()
        }
    }
}

fun createHttpClient(cookieJar: CookieJar): OkHttpClient = OkHttpClient.Builder()
    .cookieJar(cookieJar)
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

suspend fun OkHttpClient.getString(url: String, headers: Map<String, String> = emptyMap()): String {
    val request = Request.Builder().url(url).apply {
        header("User-Agent", BROWSER_UA)
        headers.forEach { (k, v) -> header(k, v) }
    }.build()
    newCall(request).await().use { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        return response.body.string()
    }
}
