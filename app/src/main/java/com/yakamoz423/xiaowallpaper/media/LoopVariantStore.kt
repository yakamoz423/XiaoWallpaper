package com.yakamoz423.xiaowallpaper.media

import android.content.Context
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Pre-rendered ping-pong copies of library videos, made by [PingPongTranscoder]. */
class LoopVariantStore(private val context: Context) {
    private val dir get() = File(context.filesDir, "loops").apply { mkdirs() }
    val tempDir get() = File(context.cacheDir, "loops").apply { mkdirs() }

    private val _changes = MutableStateFlow(0)
    /** Bumped whenever a variant appears or disappears. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun variantFor(videoPath: String) = File(dir, MediaRef.stem(videoPath) + ".pingpong.mp4")

    fun readyVariant(videoPath: String): File? = variantFor(videoPath).takeIf { it.exists() }

    fun needsVariant(item: WallpaperEntity): Boolean {
        val path = item.localPath ?: return false
        return item.mediaType == MediaType.VIDEO && !variantFor(path).exists() && !failedMarker(path).exists()
    }

    fun markFailed(videoPath: String) {
        failedMarker(videoPath).createNewFile()
        notifyChanged()
    }

    fun notifyChanged() = _changes.update { it + 1 }

    fun delete(videoPath: String) {
        variantFor(videoPath).delete()
        failedMarker(videoPath).delete()
        notifyChanged()
    }

    /** Removes leftovers of transcodes interrupted by a process death. */
    fun deletePartials() {
        dir.listFiles { f -> f.name.endsWith(PingPongTranscoder.PARTIAL_SUFFIX) }?.forEach { it.delete() }
    }

    fun totalBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    private fun failedMarker(videoPath: String) = File(dir, MediaRef.stem(videoPath) + ".failed")
}
