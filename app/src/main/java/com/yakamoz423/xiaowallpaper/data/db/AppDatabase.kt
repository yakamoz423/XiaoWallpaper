package com.yakamoz423.xiaowallpaper.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.Instant
import java.time.ZoneId

@Database(
    entities = [WallpaperEntity::class, SourceEntity::class, RemoteMetaEntity::class],
    version = 10,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = AppDatabase.BackfillItemInfo::class),
        AutoMigration(from = 4, to = 5, spec = AppDatabase.DropSubtitle::class),
        // Existing rows are linked by LibraryRepository.attributeSources.
        AutoMigration(from = 6, to = 7),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao
    abstract fun sourceDao(): SourceDao
    abstract fun remoteMetaDao(): RemoteMetaDao

    /**
     * Derives author/description/publishedAt from the old free-form subtitle where it held them
     * ("2026-12-12 · copyright" for Bing, "UP主 · 0:13" for Bilibili); the rest is fetched by
     * [com.yakamoz423.xiaowallpaper.work.SourceInfoWorker].
     */
    class BackfillItemInfo : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "UPDATE wallpapers SET author = '必应', description = substr(subtitle, 14), " +
                    "publishedAt = CAST(strftime('%s', substr(subtitle, 1, 10)) AS INTEGER) * 1000 " +
                    "WHERE sourceType = 'BING' AND subtitle LIKE '____-__-__ · %'"
            )
            db.execSQL("UPDATE wallpapers SET author = '本地导入', publishedAt = addedAt WHERE sourceType = 'LOCAL'")
            db.execSQL(
                "UPDATE wallpapers SET author = CASE WHEN instr(subtitle, ' · ') > 0 " +
                    "THEN substr(subtitle, 1, instr(subtitle, ' · ') - 1) ELSE COALESCE(subtitle, '') END, " +
                    "infoFetched = 0 WHERE sourceType = 'BILIBILI_UP'"
            )
            db.execSQL(
                "UPDATE wallpapers SET author = 'Wallhaven', description = COALESCE(subtitle, ''), infoFetched = 0 " +
                    "WHERE sourceType = 'WALLHAVEN'"
            )
            // Cached details predate description/publishedAt.
            db.execSQL("DELETE FROM remote_meta")
            db.execSQL("UPDATE sources SET autoAddFilterJson = filterJson WHERE autoAdd = 1")
        }
    }

    @DeleteColumn(tableName = "wallpapers", columnName = "subtitle")
    class DropSubtitle : AutoMigrationSpec

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "xiao_wallpaper.db")
                .addMigrations(REORDER_BATCHES, UNIFY_NAMES, SHORT_WALLHAVEN_NAMES, BING_DATES)
                .build()

        /**
         * Gives existing sources the titles new ones get ([SourceNames]), and tags items added from
         * the gallery or a folder with their album or folder, as adding them does now.
         */
        private val UNIFY_NAMES = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val bing = db.query("SELECT id, param FROM sources WHERE type = 'BING'").use { c ->
                    buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
                }
                bing.forEach { (id, market) -> db.execSQL("UPDATE sources SET name = ? WHERE id = ?", arrayOf<Any>(SourceNames.bing(market), id)) }
                renameWallhaven(db)
                db.execSQL("UPDATE sources SET name = ? WHERE type = 'GALLERY'", arrayOf<Any>(SourceNames.GALLERY))

                // A gallery item without an album was authored by the gallery source itself.
                val local = db.query(
                    "SELECT id, author, tags FROM wallpapers WHERE (sourceKey LIKE 'local:media:%' OR sourceKey LIKE 'local:doc:%') " +
                        "AND author != '' AND author != '手机相册'"
                ).use { c ->
                    buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) }
                }
                val converters = Converters()
                for ((id, album, joined) in local) {
                    val tags = converters.stringToTags(joined)
                    if (album in tags) continue
                    db.execSQL("UPDATE wallpapers SET tags = ? WHERE id = ?", arrayOf<Any>(Converters.joinTags(listOf(album) + tags), id))
                }
            }
        }

        /** Wallhaven sources were titled "Wallhaven <keyword>"; now just the keyword. */
        private val SHORT_WALLHAVEN_NAMES = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) = renameWallhaven(db)
        }

        /**
         * Bing items were dated by their startdate at local midnight; a zh-CN picture's startdate is
         * the day before Beijing's midnight, when it actually went live.
         */
        private val BING_DATES = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val rows = db.query("SELECT id, publishedAt FROM wallpapers WHERE sourceType = 'BING' AND sourceKey LIKE '%\\_ZH-CN%' ESCAPE '\\' AND publishedAt > 0").use { c ->
                    buildList { while (c.moveToNext()) add(c.getLong(0) to c.getLong(1)) }
                }
                val beijing = ZoneId.of("Asia/Shanghai")
                for ((id, publishedAt) in rows) {
                    val startDate = Instant.ofEpochMilli(publishedAt).atZone(ZoneId.systemDefault()).toLocalDate()
                    val live = startDate.plusDays(1).atStartOfDay(beijing).toInstant().toEpochMilli()
                    db.execSQL("UPDATE wallpapers SET publishedAt = ? WHERE id = ?", arrayOf<Any>(live, id))
                }
            }
        }

        private fun renameWallhaven(db: SupportSQLiteDatabase) {
            val wallhaven = db.query("SELECT id, param FROM sources WHERE type = 'WALLHAVEN'").use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
            }
            wallhaven.forEach { (id, keyword) ->
                db.execSQL("UPDATE sources SET name = ? WHERE id = ?", arrayOf<Any>(SourceNames.wallhaven(keyword), id))
            }
        }

        /**
         * Batch adds used to insert in list order, newest first, so each batch showed up oldest
         * first. Re-dates every batch as [com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository.addAll]
         * now inserts it; batches stay where they were relative to each other.
         */
        private val REORDER_BATCHES = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val rows = db.query("SELECT id, sourceType, addedAt, publishedAt FROM wallpapers ORDER BY addedAt, id").use { c ->
                    buildList { while (c.moveToNext()) add(BatchRow(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3))) }
                }
                val batches = mutableListOf<MutableList<BatchRow>>()
                for (row in rows) {
                    val batch = batches.lastOrNull()
                    val last = batch?.last()
                    if (last != null && last.sourceType == row.sourceType && row.addedAt - last.addedAt <= BATCH_GAP_MS) {
                        batch.add(row)
                    } else {
                        batches.add(mutableListOf(row))
                    }
                }
                for (batch in batches.filter { it.size > 1 }) {
                    val start = batch.first().addedAt
                    batch.asReversed().sortedBy { it.publishedAt }.forEachIndexed { i, row ->
                        db.execSQL("UPDATE wallpapers SET addedAt = ? WHERE id = ?", arrayOf<Any>(start + i, row.id))
                    }
                }
            }
        }

        /** Auto-add may fetch details between inserts, so a batch can take a few seconds. */
        private const val BATCH_GAP_MS = 10_000L
    }

    private class BatchRow(val id: Long, val sourceType: String, val addedAt: Long, val publishedAt: Long)
}
