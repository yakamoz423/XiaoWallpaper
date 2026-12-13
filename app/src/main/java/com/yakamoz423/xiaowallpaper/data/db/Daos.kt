package com.yakamoz423.xiaowallpaper.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WallpaperDao {
    @Query("SELECT * FROM wallpapers ORDER BY addedAt DESC, id DESC")
    fun observeAll(): Flow<List<WallpaperEntity>>

    /** Ready wallpapers in insertion order, which is the sequential playlist order. */
    @Query("SELECT * FROM wallpapers WHERE status = 'READY' ORDER BY addedAt ASC, id ASC")
    fun observeReady(): Flow<List<WallpaperEntity>>

    @Query("SELECT sourceKey FROM wallpapers")
    fun observeKeys(): Flow<List<String>>

    @Query("SELECT * FROM wallpapers WHERE id = :id")
    fun observe(id: Long): Flow<WallpaperEntity?>

    @Query("SELECT * FROM wallpapers WHERE id = :id")
    suspend fun get(id: Long): WallpaperEntity?

    @Query("SELECT * FROM wallpapers WHERE sourceKey = :key")
    suspend fun getByKey(key: String): WallpaperEntity?

    @Query("SELECT * FROM wallpapers WHERE status IN ('PENDING', 'DOWNLOADING')")
    suspend fun unfinished(): List<WallpaperEntity>

    /** Space the app itself uses; files referenced from local sources are not counted. */
    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM wallpapers WHERE localPath IS NULL OR localPath NOT LIKE 'content:%'")
    fun observeTotalSize(): Flow<Long>

    @Query("SELECT * FROM wallpapers WHERE localPath LIKE 'content:%'")
    suspend fun references(): List<WallpaperEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: WallpaperEntity): Long

    @Update
    suspend fun update(entity: WallpaperEntity)

    @Query("UPDATE wallpapers SET status = :status, progress = :progress, error = :error WHERE id = :id")
    suspend fun updateStatus(id: Long, status: DownloadStatus, progress: Int, error: String? = null)

    @Query(
        "UPDATE wallpapers SET status = 'READY', progress = 100, error = NULL, localPath = :path, " +
            "fileSize = :size, width = :width, height = :height WHERE id = :id"
    )
    suspend fun markReady(id: Long, path: String, size: Long, width: Int, height: Int)

    @Query("SELECT * FROM wallpapers WHERE (tagsFetched = 0 OR infoFetched = 0) AND sourceType IN ('BILIBILI_UP', 'WALLHAVEN')")
    suspend fun needingSourceInfo(): List<WallpaperEntity>

    @Query("UPDATE wallpapers SET description = :description, publishedAt = :publishedAt, infoFetched = 1 WHERE id = :id")
    suspend fun setSourceInfo(id: Long, description: String, publishedAt: Long)

    @Query("UPDATE wallpapers SET inRotation = :inRotation WHERE id IN (:ids)")
    suspend fun setInRotation(ids: List<Long>, inRotation: Boolean)

    /** [tags] is pre-joined by [Converters.joinTags]; a List parameter would be expanded as an IN list. */
    @Query("UPDATE wallpapers SET tags = :tags WHERE id = :id")
    suspend fun setTags(id: Long, tags: String)

    @Query("UPDATE wallpapers SET tags = :tags, tagsFetched = 1 WHERE id = :id")
    suspend fun setSourceTags(id: Long, tags: String)

    @Query("UPDATE wallpapers SET inRotation = :inRotation WHERE id = :id")
    suspend fun setInRotation(id: Long, inRotation: Boolean)

    @Query("SELECT * FROM wallpapers WHERE sourceId IS NULL")
    suspend fun unattributed(): List<WallpaperEntity>

    @Query("UPDATE wallpapers SET sourceId = :sourceId WHERE id = :id")
    suspend fun setSourceId(id: Long, sourceId: Long)

    @Query("DELETE FROM wallpapers WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources WHERE id = :id")
    fun observe(id: Long): Flow<SourceEntity?>

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun get(id: Long): SourceEntity?

    @Query("SELECT * FROM sources WHERE autoAdd = 1")
    suspend fun autoAddSources(): List<SourceEntity>

    @Query("SELECT COUNT(*) FROM sources WHERE type = :type AND param = :param")
    suspend fun count(type: SourceType, param: String): Int

    @Insert
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("UPDATE sources SET autoAdd = :enabled, autoAddSince = :since, autoAddFilterJson = :filterJson WHERE id = :id")
    suspend fun setAutoAdd(id: Long, enabled: Boolean, since: Long, filterJson: String)

    @Query("UPDATE sources SET filterJson = :json WHERE id = :id")
    suspend fun setFilter(id: Long, json: String)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)

    /** Unlinks a removed source's items, so the source can claim them again if it is re-added. */
    @Query("UPDATE wallpapers SET sourceId = NULL WHERE sourceId = :id")
    suspend fun detachWallpapers(id: Long)
}

@Dao
interface RemoteMetaDao {
    @Query("SELECT * FROM remote_meta WHERE sourceKey IN (:keys)")
    suspend fun get(keys: List<String>): List<RemoteMetaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(meta: RemoteMetaEntity)
}
