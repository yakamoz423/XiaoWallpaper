package com.yakamoz423.xiaowallpaper.ui.sources

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.isLocal
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.filter.filterFacts
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import com.yakamoz423.xiaowallpaper.AppContainer
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.ui.components.mediaBadge
import com.yakamoz423.xiaowallpaper.ui.preview.MediaViewer
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerAction
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerPage
import com.yakamoz423.xiaowallpaper.ui.preview.ViewerTagRow
import com.yakamoz423.xiaowallpaper.ui.preview.biliStream
import com.yakamoz423.xiaowallpaper.ui.preview.openPage
import com.yakamoz423.xiaowallpaper.ui.preview.viewerInfo

/** A source's gallery in the fullscreen viewer; swiping towards the end loads the next page. */
@Composable
internal fun RemoteViewer(vm: BrowseViewModel, initialKey: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val library by vm.libraryItems.collectAsStateWithLifecycle()
    val container = (context.applicationContext as XiaoApp).container
    val source by vm.source.collectAsStateWithLifecycle()
    MediaViewer(
        items = state.items,
        initialKey = initialKey,
        key = { it.key },
        page = { it.viewerPage(it.authorIn(source), state.metas[it.key], library[it.key], container) },
        messages = vm.messages,
        onDismiss = onDismiss,
        onSettled = { index -> if (index >= state.items.size - LOAD_AHEAD) vm.loadMore() },
        tags = { item -> ViewerTagRow(state.metas[item.key]?.tags.orEmpty()) },
    ) { item ->
        val added = item.key in library
        listOfNotNull(
            ViewerAction("保存到相册", Icons.Filled.Download) { vm.saveToGallery(item) }.takeIf { item.sourceType.canSaveToGallery },
            ViewerAction(
                label = when {
                    added -> "已添加到资料库"
                    item.mediaType == MediaType.VIDEO -> "添加为动态壁纸"
                    else -> "添加到资料库中"
                },
                icon = if (added) Icons.Filled.Check else Icons.Filled.Add,
                kind = ViewerAction.Kind.PRIMARY,
                muted = added,
            ) { if (added) vm.remove(item) else vm.add(item) },
            item.asCoverImage()?.let { cover ->
                val coverAdded = cover.key in library
                ViewerAction(
                    label = if (coverAdded) "封面已添加" else "封面作静态壁纸",
                    icon = Icons.Outlined.Image,
                    kind = ViewerAction.Kind.TONAL,
                    muted = coverAdded,
                ) { if (coverAdded) vm.remove(cover) else vm.addCover(item) }
            },
            item.pageUrl?.let { url ->
                ViewerAction("打开原页面", Icons.AutoMirrored.Filled.OpenInNew) { vm.notify(context.openPage(url)) }
            },
        )
    }
}

/** How close to the end of the loaded items the next page is requested. */
private const val LOAD_AHEAD = 3

/** [saved] is this item's library entry; once downloaded, its file stands in for the remote media. */
private fun RemoteItem.viewerPage(shownAuthor: String, meta: RemoteMetaEntity?, saved: WallpaperEntity?, container: AppContainer): ViewerPage {
    val savedPath = saved?.localPath?.takeIf { saved.status == DownloadStatus.READY }
    // Local videos play straight from the device; Bilibili ones from their download, else online.
    val playable = if (mediaType == MediaType.VIDEO) downloadUrl?.takeIf(MediaRef::isUri) ?: savedPath else null
    return ViewerPage(
        title = title,
        info = viewerInfo(
            author = shownAuthor,
            publishedAt = publishedAtWith(meta),
            kind = mediaBadge(mediaType, durationSec, filterFacts(meta).shape).text,
            width = meta?.width?.takeIf { it > 0 } ?: width,
            height = meta?.height?.takeIf { it > 0 } ?: height,
            fileSize = fileSize,
        ),
        // A local file's description is its size line, already part of the info.
        description = descriptionWith(meta).takeUnless { sourceType.isLocal }.orEmpty(),
        placeholder = thumbnailUrl,
        image = when {
            mediaType == MediaType.IMAGE && savedPath != null -> MediaRef.model(savedPath)
            playable != null -> null
            else -> previewUrl.takeIf { it != thumbnailUrl }
        },
        video = playable,
        stream = if (sourceType == SourceType.BILIBILI_UP && mediaType == MediaType.VIDEO) container.biliStream(key) else null,
    )
}
