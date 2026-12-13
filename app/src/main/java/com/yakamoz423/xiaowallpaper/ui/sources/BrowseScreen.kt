package com.yakamoz423.xiaowallpaper.ui.sources

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.isLocal
import com.yakamoz423.xiaowallpaper.data.filter.Facet
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.filter.filterFacts
import com.yakamoz423.xiaowallpaper.data.filter.needsDetails
import com.yakamoz423.xiaowallpaper.data.settings.autoUpdateLabel
import com.yakamoz423.xiaowallpaper.data.source.MEDIA_READ_PERMISSIONS
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import com.yakamoz423.xiaowallpaper.data.source.hasMediaReadPermission
import com.yakamoz423.xiaowallpaper.ui.components.AdaptiveStaggeredColumns
import com.yakamoz423.xiaowallpaper.ui.components.CardCornerButton
import com.yakamoz423.xiaowallpaper.ui.components.EmptyState
import com.yakamoz423.xiaowallpaper.ui.components.FilterDialog
import com.yakamoz423.xiaowallpaper.ui.components.FilterDialogHost
import com.yakamoz423.xiaowallpaper.ui.components.GalleryCard
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.ui.components.LocalFullscreenHost
import com.yakamoz423.xiaowallpaper.ui.components.MediaFilterBar
import com.yakamoz423.xiaowallpaper.ui.components.SelectionTopBar
import com.yakamoz423.xiaowallpaper.ui.components.galleryMeta
import com.yakamoz423.xiaowallpaper.ui.components.isCompactWidth
import com.yakamoz423.xiaowallpaper.ui.components.mediaBadge
import com.yakamoz423.xiaowallpaper.ui.components.appViewModel
import com.yakamoz423.xiaowallpaper.ui.components.WithTooltip
import com.yakamoz423.xiaowallpaper.ui.preview.openPage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(sourceId: Long, onBack: () -> Unit, onGoSettings: () -> Unit) {
    val vm = appViewModel(key = "browse-$sourceId") {
        BrowseViewModel(sourceId, it.sources, it.library, it.remoteMeta, it.downloads, it.settings)
    }
    val source by vm.source.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val saved by vm.libraryItems.collectAsStateWithLifecycle()
    val keys = saved.keys
    val biliLoggedIn by vm.biliLoggedIn.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val fullscreen = LocalFullscreenHost.current
    var filterDialog by rememberSaveable { mutableStateOf<FilterDialog?>(null) }
    val selection by vm.selection.collectAsStateWithLifecycle()
    val autoUpdate = source?.autoUpdateState(state.filter) ?: AutoUpdateState.OFF
    val compact = isCompactWidth()
    val context = LocalContext.current
    var mediaGranted by remember { mutableStateOf(context.hasMediaReadPermission()) }
    val onMediaPermission = {
        val now = context.hasMediaReadPermission()
        if (now && !mediaGranted) vm.refresh()
        mediaGranted = now
    }
    // The user may grant it in system settings and come back.
    LifecycleResumeEffect(Unit) {
        onMediaPermission()
        onPauseOrDispose {}
    }
    val mediaPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onMediaPermission() }
    val needsMediaPermission = source?.type == SourceType.GALLERY && !mediaGranted

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            val selected = selection
            if (selected != null) {
                SelectionTopBar(
                    count = selected.size,
                    allSelected = state.items.isNotEmpty() && selected.containsAll(state.items.map { it.key }),
                    onSelectAll = vm::toggleSelectAll,
                    onClose = vm::endSelection,
                ) {
                    if (source?.type?.canSaveToGallery == true) {
                        WithTooltip("保存到相册") {
                            IconButton(onClick = { vm.saveSelectedToGallery() }, enabled = selected.isNotEmpty()) {
                                Icon(Icons.Outlined.Download, contentDescription = "保存到相册")
                            }
                        }
                    }
                    Button(onClick = { vm.addSelected() }, enabled = selected.any { it !in keys }) {
                        Icon(Icons.Filled.LibraryAdd, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("加入资料库")
                    }
                    Spacer(Modifier.width(8.dp))
                }
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(source?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            source?.let {
                                Text(
                                    it.describe(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        WithTooltip("返回") {
                            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
                        }
                    },
                    actions = {
                        WithTooltip("多选") {
                            IconButton(onClick = { vm.startSelection() }, enabled = state.items.isNotEmpty()) {
                                Icon(Icons.Outlined.Checklist, contentDescription = "多选")
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        // At phone width, the same buttons without their labels.
                        if (compact && autoUpdate == AutoUpdateState.CURRENT) {
                            WithTooltip("自动更新中") {
                                FilledTonalIconButton(onClick = { vm.disableAutoUpdate() }) {
                                    Icon(Icons.Filled.Check, contentDescription = "自动更新中")
                                }
                            }
                        } else if (compact) {
                            WithTooltip("启用自动更新") {
                                FilledIconButton(onClick = { vm.enableAutoUpdate() }, enabled = source != null) {
                                    Icon(Icons.Filled.Autorenew, contentDescription = "启用自动更新")
                                }
                            }
                        } else if (autoUpdate == AutoUpdateState.CURRENT) {
                            FilledTonalButton(onClick = { vm.disableAutoUpdate() }) {
                                Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("自动更新中")
                            }
                        } else {
                            Button(onClick = { vm.enableAutoUpdate() }, enabled = source != null) {
                                Icon(Icons.Filled.Autorenew, contentDescription = null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("启用自动更新")
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            LazyVerticalStaggeredGrid(
                columns = AdaptiveStaggeredColumns(200.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = 12.dp,
            ) {
                if (source?.type == SourceType.BILIBILI_UP && biliLoggedIn == false) {
                    item(span = StaggeredGridItemSpan.FullLine) {
                        Card(
                            onClick = onGoSettings,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        ) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Info, contentDescription = null)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "未登录 B 站时视频最高只能下载 480P。点此前往设置扫码登录，可下载 1080P 及以上。",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
                if (needsMediaPermission) {
                    item(span = StaggeredGridItemSpan.FullLine) {
                        EmptyState(
                            icon = Icons.Outlined.PhotoLibrary,
                            title = "需要访问相册",
                            message = "授予相册访问权限后，才能在这里浏览照片和视频。如果之前拒绝过，请在系统设置里开启。",
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { mediaPermission.launch(MEDIA_READ_PERMISSIONS) }) { Text("授予权限") }
                                OutlinedButton(onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                                    )
                                }) { Text("去系统设置") }
                            }
                        }
                    }
                }
                source?.takeUnless { needsMediaPermission }?.let { src ->
                    item(span = StaggeredGridItemSpan.FullLine) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MediaFilterBar(
                                filter = state.filter,
                                counts = state.counts,
                                facets = src.type.browseFacets,
                                onChange = vm::setFilter,
                                onOpenDialog = { filterDialog = it },
                            )
                            browseStatus(state, src, autoUpdate)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(state.items, key = { it.key }) { item ->
                    val added = item.key in keys
                    val selecting = selection != null
                    RemoteCard(
                        item = item,
                        author = item.authorIn(source),
                        meta = state.metas[item.key],
                        added = added,
                        coverAdded = item.asCoverImage()?.key in keys,
                        selected = selection?.let { item.key in it },
                        onClick = {
                            if (selecting) vm.toggleSelected(item) else fullscreen.open { close -> RemoteViewer(vm, item.key, close) }
                        },
                        onAdd = { vm.add(item) },
                        onRemove = { vm.remove(item) },
                        onAddCover = { vm.addCover(item) },
                        onRemoveCover = { item.asCoverImage()?.let(vm::remove) },
                        onOpenPage = item.pageUrl?.let { url -> { vm.notify(context.openPage(url)) } },
                        onSave = if (item.sourceType.canSaveToGallery) ({ vm.saveToGallery(item) }) else null,
                        onSelect = { vm.startSelection(item) },
                    )
                }
                item(span = StaggeredGridItemSpan.FullLine) {
                    when {
                        state.error != null -> EmptyState(
                            icon = Icons.Outlined.CloudOff,
                            title = "加载失败",
                            message = state.error!!,
                        ) { Button(onClick = { if (state.loadedCount == 0) vm.refresh() else vm.loadMore() }) { Text("重试") } }

                        // With a filter, matches can be sparse; page on demand instead of fetching endlessly.
                        state.nextPage != null && state.filter.isActive && state.loadedCount > 0 -> Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (state.items.isEmpty()) {
                                Text("已加载的 ${state.loadedCount} 项中没有符合条件的", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(12.dp))
                            }
                            if (state.loading) {
                                CircularProgressIndicator()
                            } else {
                                OutlinedButton(onClick = { vm.loadMore() }) { Text("加载更多（已加载 ${state.loadedCount} 项）") }
                            }
                        }

                        state.nextPage != null -> {
                            LaunchedEffect(state.loadedCount) { vm.loadMore() }
                            Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
                        }

                        state.items.isEmpty() && state.loadedCount > 0 -> EmptyState(
                            icon = Icons.Outlined.FilterAltOff,
                            title = "没有符合条件的内容",
                            message = "换个筛选条件试试",
                        ) { OutlinedButton(onClick = { vm.setFilter(MediaFilter()) }) { Text("清除筛选") } }

                        state.items.isNotEmpty() -> Text(
                            "没有更多了",
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }

    FilterDialogHost(
        dialog = filterDialog,
        filter = state.filter,
        counts = state.counts,
        onChange = vm::setFilter,
        onDismiss = { filterDialog = null },
        tagsEmptyHint = if (state.detailsPending > 0) "正在获取标签…" else "已加载的内容没有标签",
    )
}

private val SourceType.browseFacets: Set<Facet>
    get() = when (this) {
        SourceType.BILIBILI_UP -> setOf(Facet.SHAPE, Facet.DURATION, Facet.TAGS, Facet.KEYWORD)
        SourceType.WALLHAVEN -> setOf(Facet.SHAPE, Facet.TAGS)
        SourceType.BING -> setOf(Facet.SHAPE, Facet.KEYWORD)
        SourceType.GALLERY -> setOf(Facet.ALBUM, Facet.SHAPE, Facet.DURATION, Facet.KEYWORD)
        SourceType.FOLDER -> setOf(Facet.SHAPE, Facet.DURATION, Facet.KEYWORD)
    }

private enum class AutoUpdateState { OFF, CURRENT, OTHER_RULE }

/** Auto-update keeps the filter it was enabled with; [CURRENT] means that is what the gallery shows now. */
private fun SourceEntity.autoUpdateState(filter: MediaFilter): AutoUpdateState = when {
    !autoAdd -> AutoUpdateState.OFF
    MediaFilter.fromJson(autoAddFilterJson) == filter -> AutoUpdateState.CURRENT
    else -> AutoUpdateState.OTHER_RULE
}

/** One line under the filters: detail loading progress and the auto-update rule. */
private fun browseStatus(state: BrowseUiState, source: SourceEntity, autoUpdate: AutoUpdateState): String? {
    val rule = MediaFilter.fromJson(source.autoAddFilterJson).summary()
    return listOfNotNull(
        state.detailsPending.takeIf { it > 0 && state.filter.needsDetails }?.let { "正在获取方向与标签（剩余 $it 项），结果会陆续补全" },
        when (autoUpdate) {
            AutoUpdateState.OFF -> null
            AutoUpdateState.CURRENT -> {
                val matching = rule.ifEmpty { null }?.let { "符合「$it」的" }.orEmpty()
                "自动更新已开启：${autoUpdateLabel(state.autoUpdateHours)}检查一次，${matching}新内容会自动加入资料库"
            }
            AutoUpdateState.OTHER_RULE ->
                "自动更新仍按「${rule.ifEmpty { "不限条件" }}」进行，与当前筛选不同；点「启用自动更新」改用当前筛选"
        },
    ).joinToString("\n").ifEmpty { null }
}

private fun RemoteItem.aspect(): Float =
    if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.56f, 1.8f) else 16f / 9f

/** The source title, except that gallery and folder items name their album or folder. */
internal fun RemoteItem.authorIn(source: SourceEntity?) = if (sourceType.isLocal) author else source?.name ?: author

/** List endpoints may omit these; the per-item details fill them in. */
internal fun RemoteItem.descriptionWith(meta: RemoteMetaEntity?) = description.ifBlank { meta?.description.orEmpty() }
internal fun RemoteItem.publishedAtWith(meta: RemoteMetaEntity?) = publishedAt.takeIf { it > 0 } ?: meta?.publishedAt ?: 0

@Composable
private fun RemoteCard(
    item: RemoteItem,
    author: String,
    meta: RemoteMetaEntity?,
    added: Boolean,
    coverAdded: Boolean,
    selected: Boolean?,
    onClick: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onAddCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onOpenPage: (() -> Unit)?,
    onSave: (() -> Unit)?,
    onSelect: () -> Unit,
) {
    GalleryCard(
        title = item.title,
        description = item.descriptionWith(meta),
        meta = galleryMeta(author, item.publishedAtWith(meta)),
        imageAspect = item.aspect(),
        onClick = onClick,
        badge = mediaBadge(item.mediaType, item.durationSec, item.filterFacts(meta).shape),
        selected = selected,
        topEnd = {
            if (added) {
                CardCornerButton(
                    label = "从资料库移除",
                    icon = Icons.Filled.Check,
                    onClick = onRemove,
                    container = MaterialTheme.colorScheme.primary,
                    content = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                CardCornerButton(label = "加入资料库", icon = Icons.Filled.Add, onClick = onAdd)
            }
        },
        menu = { close ->
            DropdownMenuItem(
                text = { Text(if (added) "从资料库移除" else "加入资料库") },
                onClick = { close(); if (added) onRemove() else onAdd() },
            )
            if (item.coverUrl != null) {
                DropdownMenuItem(
                    text = { Text(if (coverAdded) "从资料库移除封面" else "封面作静态壁纸") },
                    onClick = { close(); if (coverAdded) onRemoveCover() else onAddCover() },
                )
            }
            onSave?.let { save -> DropdownMenuItem(text = { Text("保存到相册") }, onClick = { close(); save() }) }
            onOpenPage?.let { open -> DropdownMenuItem(text = { Text("打开原页面") }, onClick = { close(); open() }) }
            DropdownMenuItem(text = { Text("多选") }, onClick = { close(); onSelect() })
        },
    ) {
        AsyncImage(
            model = item.thumbnailUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
