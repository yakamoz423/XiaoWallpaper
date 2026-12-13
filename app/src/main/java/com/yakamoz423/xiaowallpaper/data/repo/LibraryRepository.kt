package com.yakamoz423.xiaowallpaper.data.repo

import android.content.Context
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.yakamoz423.xiaowallpaper.data.db.Converters
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperDao
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import com.yakamoz423.xiaowallpaper.media.LoopVariantStore
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class LibraryRepository(
    private val context: Context,
    private val dao: WallpaperDao,
    private val downloads: DownloadScheduler,
    private val loopVariants: LoopVariantStore,
) {
    val wallpapers: Flow<List<WallpaperEntity>> = dao.observeAll()
    val ready: Flow<List<WallpaperEntity>> = dao.observeReady()
    val keys: Flow<Set<String>> = dao.observeKeys().map { it.toSet() }
    val totalSize: Flow<Long> = combine(dao.observeTotalSize(), loopVariants.changes) { library, _ ->
        library + loopVariants.totalBytes()
    }.flowOn(Dispatchers.IO)

    fun observe(id: Long): Flow<WallpaperEntity?> = dao.observe(id)

    suspend fun get(id: Long) = dao.get(id)

    /** Returns true if the item was new. Local items are referenced in place rather than copied. */
    suspend fun add(item: RemoteItem, sourceId: Long?): Boolean {
        if (item.sourceType == SourceType.LOCAL) {
            val url = item.downloadUrl ?: return false
            return dao.insert(item.toEntity(sourceId).copy(localPath = url, status = DownloadStatus.READY, progress = 100)) > 0
        }
        val id = dao.insert(item.toEntity(sourceId))
        if (id <= 0) return false
        downloads.enqueue(id)
        downloads.enqueueSourceInfoFetch()
        return true
    }

    /**
     * Inserts oldest published first, so the library (latest added on top) lists the batch newest
     * first. Undated items keep their order, as sources list newest first. Returns how many were new.
     */
    suspend fun addAll(items: List<RemoteItem>, sourceId: Long?): Int =
        items.asReversed().sortedBy { it.publishedAt }.count { add(it, sourceId) }

    /**
     * Links items that do not know their source (added before items remembered it, or whose
     * source was removed and added again) to the one source they can only have come from.
     */
    suspend fun attributeSources(sources: List<SourceEntity>) {
        if (sources.isEmpty()) return
        val byType = sources.groupBy { it.type }
        val folders = byType[SourceType.FOLDER].orEmpty().mapNotNull { s -> folderKeyPrefix(s.param)?.let { it to s.id } }
        for (item in dao.unattributed()) {
            val sourceId = when (item.sourceType) {
                SourceType.BILIBILI_UP -> byType[item.sourceType]?.firstOrNull { it.name == item.author }?.id
                // Bing keys carry the market, e.g. bing:OHR.Foo_ZH-CN123.
                SourceType.BING -> byType[item.sourceType]?.let { bing ->
                    bing.firstOrNull { item.sourceKey.contains("_${it.param}", ignoreCase = true) } ?: bing.singleOrNull()
                }?.id
                SourceType.WALLHAVEN -> byType[item.sourceType]?.singleOrNull()?.id
                SourceType.LOCAL -> if (item.sourceKey.startsWith(GALLERY_KEY_PREFIX)) {
                    byType[SourceType.GALLERY]?.singleOrNull()?.id
                } else {
                    folders.firstOrNull { (prefix, _) -> item.sourceKey.isInFolder(prefix) }?.second
                }
                SourceType.GALLERY, SourceType.FOLDER -> null
            }
            if (sourceId != null) dao.setSourceId(item.id, sourceId)
        }
    }

    /** `local:doc:<authority>:<tree document id>`, the key prefix of everything under a folder source. */
    private fun folderKeyPrefix(treeUri: String): String? = runCatching {
        val tree = treeUri.toUri()
        "local:doc:${tree.authority}:${DocumentsContract.getTreeDocumentId(tree)}"
    }.getOrNull()

    /** Document ids are paths below the tree's, like `primary:Pictures/a.jpg`; a volume root ends in ':'. */
    private fun String.isInFolder(prefix: String) =
        startsWith(prefix) && (prefix.endsWith(':') || length == prefix.length || this[prefix.length] == '/')

    /**
     * Re-checks every item referenced from a local source: those whose file was deleted or whose
     * permission was revoked are marked failed (so rotation skips them), and come back once readable.
     */
    suspend fun verifyReferences() = withContext(Dispatchers.IO) {
        for (item in dao.references()) {
            val readable = MediaRef.exists(context, item.localPath ?: continue)
            when {
                !readable && item.status == DownloadStatus.READY -> dao.updateStatus(item.id, DownloadStatus.FAILED, 0, UNAVAILABLE)
                readable && item.status == DownloadStatus.FAILED -> dao.updateStatus(item.id, DownloadStatus.READY, 100)
            }
        }
    }

    /** Marks a referenced item failed if its file can no longer be read; returns whether it did. */
    suspend fun markIfUnavailable(item: WallpaperEntity): Boolean = withContext(Dispatchers.IO) {
        val path = item.localPath ?: return@withContext false
        if (!MediaRef.isUri(path) || MediaRef.exists(context, path)) return@withContext false
        dao.updateStatus(item.id, DownloadStatus.FAILED, 0, UNAVAILABLE)
        true
    }

    suspend fun needingSourceInfo() = dao.needingSourceInfo()

    /**
     * Fills in what the source knows: tags merged after any the user added by hand, and the
     * description and publish time of rows that predate them. Null [meta] just marks the row done.
     */
    suspend fun applySourceInfo(id: Long, meta: RemoteMetaEntity?) {
        val item = dao.get(id) ?: return
        if (!item.tagsFetched) {
            dao.setSourceTags(id, Converters.joinTags((item.tags + meta?.tags.orEmpty()).distinct()))
        }
        if (!item.infoFetched) {
            dao.setSourceInfo(
                id = id,
                description = item.description.ifEmpty { meta?.description.orEmpty() },
                publishedAt = meta?.publishedAt?.takeIf { it > 0 } ?: item.publishedAt,
            )
        }
    }

    suspend fun setTags(id: Long, tags: List<String>) =
        dao.setTags(id, Converters.joinTags(tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()))

    /** Returns false when a referenced local file is still unreadable. */
    suspend fun retry(id: Long): Boolean {
        val entity = dao.get(id) ?: return false
        val path = entity.localPath
        if (path != null && MediaRef.isUri(path)) {
            val readable = withContext(Dispatchers.IO) { MediaRef.exists(context, path) }
            if (readable) dao.updateStatus(id, DownloadStatus.READY, 100)
            return readable
        }
        dao.updateStatus(id, DownloadStatus.PENDING, 0)
        downloads.enqueue(id)
        return true
    }

    suspend fun resumeUnfinished() {
        dao.unfinished().forEach { downloads.enqueue(it.id) }
    }

    suspend fun setInRotation(id: Long, inRotation: Boolean) = dao.setInRotation(id, inRotation)

    suspend fun setInRotation(ids: Collection<Long>, inRotation: Boolean) = dao.setInRotation(ids.toList(), inRotation)

    suspend fun delete(ids: Collection<Long>) = ids.forEach { delete(it) }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        val entity = dao.get(id) ?: return@withContext
        downloads.cancel(id)
        entity.localPath?.let {
            // A referenced original belongs to the user.
            if (!MediaRef.isUri(it)) File(it).delete()
            loopVariants.delete(it)
        }
        val prefix = partFilePrefix(entity)
        wallpaperDir(context).listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".part") }
            ?.forEach { it.delete() }
        // Files imported before local sources existed kept their own video thumbnail.
        if (entity.sourceType == SourceType.LOCAL) entity.thumbnailUrl?.takeIf { it.startsWith("/") }?.let { File(it).delete() }
        dao.delete(id)
    }

    companion object {
        private const val GALLERY_KEY_PREFIX = "local:media:"
        const val UNAVAILABLE = "无法访问原文件：可能已被删除或移动，或相册/文件夹的访问权限已失效"

        fun wallpaperDir(context: Context) = File(context.filesDir, "wallpapers").apply { mkdirs() }
        /** Stable, filesystem-safe prefix derived from the source key. */
        fun partFilePrefix(entity: WallpaperEntity) = entity.sourceKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}
