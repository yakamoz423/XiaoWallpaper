package com.yakamoz423.xiaowallpaper.data.repo

import android.net.Uri
import com.yakamoz423.xiaowallpaper.data.db.SourceDao
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.data.source.BingClient
import com.yakamoz423.xiaowallpaper.data.source.DeviceFolderClient
import com.yakamoz423.xiaowallpaper.data.source.DeviceGalleryClient
import com.yakamoz423.xiaowallpaper.data.source.SourceClient
import com.yakamoz423.xiaowallpaper.data.source.WallhavenClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class SourceRepository(
    private val dao: SourceDao,
    private val bing: BingClient,
    val bilibili: BilibiliClient,
    private val wallhaven: WallhavenClient,
    private val gallery: DeviceGalleryClient,
    private val folder: DeviceFolderClient,
) {
    val sources: Flow<List<SourceEntity>> = dao.observeAll()

    fun observe(id: Long): Flow<SourceEntity?> = dao.observe(id)

    suspend fun get(id: Long): SourceEntity? = dao.get(id)

    fun clientFor(type: SourceType): SourceClient = when (type) {
        SourceType.BING -> bing
        SourceType.BILIBILI_UP -> bilibili
        SourceType.WALLHAVEN -> wallhaven
        SourceType.GALLERY -> gallery
        SourceType.FOLDER -> folder
        SourceType.LOCAL -> error("LOCAL marks library items, not a source")
    }

    suspend fun galleryAlbums() = gallery.albums()

    /** Returns false if an identical source already exists. */
    suspend fun add(type: SourceType, name: String, param: String, avatarUrl: String? = null): Boolean {
        if (dao.count(type, param) > 0) return false
        dao.insert(SourceEntity(type = type, name = name, param = param, avatarUrl = avatarUrl))
        return true
    }

    /** Returns the folder's name, or null if it was already a source. */
    suspend fun addFolder(tree: Uri): String? {
        val name = withContext(Dispatchers.IO) { folder.adopt(tree) }
        return name.takeIf { add(SourceType.FOLDER, it, tree.toString()) }
    }

    suspend fun delete(id: Long) {
        val source = dao.get(id) ?: return
        dao.detachWallpapers(id)
        dao.delete(id)
        if (source.type == SourceType.FOLDER) folder.release(source.param)
    }

    /**
     * Auto-adds items matching [filter] (a snapshot; later gallery edits do not change it). Only
     * items published after the first enabling count; re-enabling with a new filter keeps that start.
     */
    suspend fun enableAutoAdd(id: Long, filter: MediaFilter) {
        val source = dao.get(id) ?: return
        val since = if (source.autoAdd) source.autoAddSince else System.currentTimeMillis()
        dao.setAutoAdd(id, enabled = true, since = since, filterJson = filter.toJson())
    }

    suspend fun disableAutoAdd(id: Long) = dao.setAutoAdd(id, enabled = false, since = 0, filterJson = "")

    suspend fun setFilter(id: Long, filter: MediaFilter) = dao.setFilter(id, filter.toJson())
}
