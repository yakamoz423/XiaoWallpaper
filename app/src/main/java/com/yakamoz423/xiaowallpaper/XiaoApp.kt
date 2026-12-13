package com.yakamoz423.xiaowallpaper

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import kotlinx.coroutines.launch

class XiaoApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch {
            container.library.resumeUnfinished()
            container.library.verifyReferences()
        }
        container.scheduleAutoAdd()
        container.downloads.enqueueSourceInfoFetch(afterAdd = false)
        container.watchLoopVariants()
        container.watchSourceAttribution()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.http }))
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
}
