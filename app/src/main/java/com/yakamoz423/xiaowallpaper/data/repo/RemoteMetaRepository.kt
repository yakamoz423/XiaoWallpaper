package com.yakamoz423.xiaowallpaper.data.repo

import android.os.SystemClock
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaDao
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.data.source.WallhavenClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Fetches and caches the per-item details (size, tags) that list endpoints leave out. */
class RemoteMetaRepository(
    private val dao: RemoteMetaDao,
    private val bilibili: BilibiliClient,
    private val wallhaven: WallhavenClient,
) {
    /** Spaces requests out: Bilibili's risk control, Wallhaven's 45 requests per minute. */
    private val pacers = mapOf(
        SourceType.BILIBILI_UP to Pacer(300),
        SourceType.WALLHAVEN to Pacer(1_500),
    )

    fun hasDetails(type: SourceType) = type in pacers

    /** A video's cover entry (`bilicover:BV…`) shares the video's details. */
    fun keyFor(sourceKey: String, type: SourceType): String =
        if (type == SourceType.BILIBILI_UP) "bili:" + BilibiliClient.bvidOf(sourceKey) else sourceKey

    suspend fun cached(keys: Collection<String>): Map<String, RemoteMetaEntity> =
        keys.distinct().chunked(MAX_QUERY_ARGS).flatMap { dao.get(it) }.associateBy { it.sourceKey }

    /** From the cache, or fetched over the network; throws when the request fails. */
    suspend fun get(sourceKey: String, type: SourceType): RemoteMetaEntity? {
        if (!hasDetails(type)) return null
        val key = keyFor(sourceKey, type)
        dao.get(listOf(key)).firstOrNull()?.let { return it }
        pacers.getValue(type).await()
        val details = when (type) {
            SourceType.BILIBILI_UP -> bilibili.details(BilibiliClient.bvidOf(key))
            SourceType.WALLHAVEN -> wallhaven.details(key.substringAfter(':'))
            SourceType.BING, SourceType.LOCAL, SourceType.GALLERY, SourceType.FOLDER -> return null
        }
        return RemoteMetaEntity(
            sourceKey = key,
            width = details.width,
            height = details.height,
            tags = details.tags,
            description = details.description,
            publishedAt = details.publishedAt,
        ).also { dao.put(it) }
    }

    private class Pacer(private val gapMs: Long) {
        private val mutex = Mutex()
        private var last = 0L

        suspend fun await() = mutex.withLock {
            val wait = last + gapMs - SystemClock.elapsedRealtime()
            if (wait > 0) delay(wait)
            last = SystemClock.elapsedRealtime()
        }
    }

    private companion object {
        /** SQLite's bound-parameter limit is 999 on older devices. */
        const val MAX_QUERY_ARGS = 500
    }
}
