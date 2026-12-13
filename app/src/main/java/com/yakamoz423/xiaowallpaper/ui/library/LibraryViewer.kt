package com.yakamoz423.xiaowallpaper.ui.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakamoz423.xiaowallpaper.AppContainer
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.isLocal
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.db.shape
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.ui.components.mediaBadge
import com.yakamoz423.xiaowallpaper.ui.components.thumbnailModel
import com.yakamoz423.xiaowallpaper.ui.preview.AddTagDialog
import com.yakamoz423.xiaowallpaper.ui.preview.MediaViewer
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerAction
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerPage
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerTagRow
import com.yakamoz423.xiaowallpaper.ui.preview.biliStream
import com.yakamoz423.xiaowallpaper.ui.preview.openPage
import com.yakamoz423.xiaowallpaper.ui.preview.viewerInfo

/**
 * Library items in the fullscreen viewer, with their tags and wallpaper actions. Pages through the
 * filtered list, or the whole library when [all] (an item opened from outside the filter).
 */
@Composable
internal fun LibraryViewer(vm: LibraryViewModel, initialId: Long, all: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val items = if (all) state.all else state.items
    val currentId = state.current?.id
    val container = (context.applicationContext as XiaoApp).container
    val tagSuggestions by vm.tagSuggestions.collectAsStateWithLifecycle()
    var addingTagTo by rememberSaveable { mutableStateOf<Long?>(null) }

    MediaViewer(
        items = items,
        initialKey = initialId,
        key = { it.id },
        page = { it.viewerPage(state.authorOf(it), container) },
        messages = vm.messages,
        onDismiss = onDismiss,
        overlay = { item ->
            when (item.status) {
                DownloadStatus.PENDING, DownloadStatus.DOWNLOADING -> DownloadOverlay(item)
                DownloadStatus.FAILED -> FailedOverlay(item.error) { vm.retry(item) }
                DownloadStatus.READY -> Unit
            }
        },
        tags = { item ->
            ViewerTagRow(item.tags, onRemove = { vm.removeTag(item, it) }, onAdd = { addingTagTo = item.id })
        },
    ) { item ->
        val isCurrent = item.id == currentId
        val unavailable = when {
            isCurrent -> "已经是当前壁纸了"
            item.status == DownloadStatus.FAILED -> "下载失败，请先重试"
            item.status != DownloadStatus.READY -> "下载完成后才能设置为壁纸"
            else -> null
        }
        listOfNotNull(
            ViewerAction(
                label = if (item.inRotation) EXCLUDE else UNEXCLUDE,
                icon = if (item.inRotation) Icons.Outlined.Block else Icons.Outlined.Circle,
            ) { vm.toggleRotation(item) },
            ViewerAction("保存到相册", Icons.Filled.Download) { vm.saveToGallery(item) }.takeIf { item.sourceType.canSaveToGallery },
            ViewerAction(
                label = if (isCurrent) "已经是当前壁纸" else "设置为当前壁纸",
                icon = Icons.Filled.Wallpaper,
                kind = ViewerAction.Kind.PRIMARY,
                muted = unavailable != null,
            ) { if (unavailable != null) vm.notify(unavailable) else vm.setCurrent(item) },
            item.pageUrl?.let { url ->
                ViewerAction("打开原页面", Icons.AutoMirrored.Filled.OpenInNew) { vm.notify(context.openPage(url)) }
            },
            ViewerAction("删除", Icons.Filled.Delete) { vm.delete(item) },
        )
    }

    items.find { it.id == addingTagTo }?.let { item ->
        AddTagDialog(
            suggestions = tagSuggestions - item.tags.toSet(),
            onAdd = { vm.addTag(item, it); addingTagTo = null },
            onDismiss = { addingTagTo = null },
        )
    }
}

private fun WallpaperEntity.viewerPage(shownAuthor: String, container: AppContainer): ViewerPage {
    val path = localPath?.takeIf { status == DownloadStatus.READY }
    return ViewerPage(
        title = title,
        info = viewerInfo(shownAuthor, publishedAt, mediaBadge(mediaType, durationSec, shape).text, width, height, fileSize),
        // A local file's description is its size line, already part of the info.
        description = description.takeUnless { sourceType.isLocal }.orEmpty(),
        placeholder = thumbnailModel(),
        image = path?.takeIf { mediaType == MediaType.IMAGE }?.let(MediaRef::model),
        video = path?.takeIf { mediaType == MediaType.VIDEO },
        stream = if (sourceType == SourceType.BILIBILI_UP && mediaType == MediaType.VIDEO) container.biliStream(sourceKey) else null,
    )
}
