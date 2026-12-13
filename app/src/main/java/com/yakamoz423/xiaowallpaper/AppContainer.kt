package com.yakamoz423.xiaowallpaper

import android.content.Context
import com.yakamoz423.xiaowallpaper.data.db.AppDatabase
import com.yakamoz423.xiaowallpaper.data.net.BiliCookieJar
import com.yakamoz423.xiaowallpaper.data.net.createHttpClient
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.repo.RemoteMetaRepository
import com.yakamoz423.xiaowallpaper.data.repo.SourceRepository
import com.yakamoz423.xiaowallpaper.data.settings.LoopMode
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.data.source.BingClient
import com.yakamoz423.xiaowallpaper.data.source.DeviceFolderClient
import com.yakamoz423.xiaowallpaper.data.source.DeviceGalleryClient
import com.yakamoz423.xiaowallpaper.data.source.WallhavenClient
import com.yakamoz423.xiaowallpaper.media.GallerySaver
import com.yakamoz423.xiaowallpaper.media.LoopVariantStore
import com.yakamoz423.xiaowallpaper.rotation.RotationController
import com.yakamoz423.xiaowallpaper.rotation.screenLandscape
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Manual dependency graph, one instance per process. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database = AppDatabase.create(context)
    val settings = SettingsRepository(context)

    private val cookieJar = BiliCookieJar()
    val http = createHttpClient(cookieJar)

    val bilibili = BilibiliClient(http, cookieJar, settings)
    val wallhaven = WallhavenClient(http)
    val downloads = DownloadScheduler(context, settings)
    val loopVariants = LoopVariantStore(context)
    val gallerySaver = GallerySaver(context, http, bilibili, settings)
    val library = LibraryRepository(context, database.wallpaperDao(), downloads, loopVariants)
    val sources = SourceRepository(
        dao = database.sourceDao(),
        bing = BingClient(http),
        bilibili = bilibili,
        wallhaven = wallhaven,
        gallery = DeviceGalleryClient(context),
        folder = DeviceFolderClient(context),
    )
    val remoteMeta = RemoteMetaRepository(database.remoteMetaDao(), bilibili, wallhaven)
    val rotation = RotationController(appScope, settings, library, context.screenLandscape(appScope))

    fun scheduleAutoAdd() = appScope.launch {
        settings.settings.map { it.autoUpdateHours }.distinctUntilChanged().collect { downloads.schedulePeriodicAutoAdd(it) }
    }

    /** Re-links unattributed library items whenever sources are added or removed. */
    fun watchSourceAttribution() = appScope.launch {
        sources.sources.collect { library.attributeSources(it) }
    }

    /** Keeps ping-pong variants generated for every ready video while that loop mode is selected. */
    fun watchLoopVariants() = appScope.launch {
        var known = emptySet<Long>()
        combine(
            settings.settings.map { it.loopMode }.distinctUntilChanged(),
            library.ready,
            loopVariants.changes,
        ) { mode, ready, _ ->
            if (mode == LoopMode.PINGPONG) ready.filter(loopVariants::needsVariant).map { it.id }.toSet() else null
        }.distinctUntilChanged().collect { missing ->
            if (missing == null) {
                downloads.cancelLoopVariants()
                known = emptySet()
            } else {
                if ((missing - known).isNotEmpty()) downloads.enqueueLoopVariants()
                known = missing
            }
        }
    }
}
