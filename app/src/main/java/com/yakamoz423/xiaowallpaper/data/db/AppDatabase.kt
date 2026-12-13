package com.yakamoz423.xiaowallpaper.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [WallpaperEntity::class, SourceEntity::class, RemoteMetaEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao
    abstract fun sourceDao(): SourceDao
    abstract fun remoteMetaDao(): RemoteMetaDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "xiao_wallpaper.db").build()
    }
}
