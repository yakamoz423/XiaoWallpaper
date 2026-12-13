package com.yakamoz423.xiaowallpaper.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakamoz423.xiaowallpaper.data.db.DownloadStatus
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.db.shape
import com.yakamoz423.xiaowallpaper.data.filter.Facet
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.settings.LibrarySort
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.media.MediaRef
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.ui.components.AdaptiveColumns
import com.yakamoz423.xiaowallpaper.ui.components.Badge
import com.yakamoz423.xiaowallpaper.ui.components.CardCornerButton
import com.yakamoz423.xiaowallpaper.ui.components.EmptyState
import com.yakamoz423.xiaowallpaper.ui.components.FilterDialog
import com.yakamoz423.xiaowallpaper.ui.components.FilterDialogHost
import com.yakamoz423.xiaowallpaper.ui.components.GalleryCard
import com.yakamoz423.xiaowallpaper.ui.components.LocalFullscreenHost
import com.yakamoz423.xiaowallpaper.ui.components.MediaFilterBar
import com.yakamoz423.xiaowallpaper.ui.components.SelectionTopBar
import com.yakamoz423.xiaowallpaper.ui.components.WallpaperThumbnail
import com.yakamoz423.xiaowallpaper.ui.components.WithTooltip
import com.yakamoz423.xiaowallpaper.ui.components.appViewModel
import com.yakamoz423.xiaowallpaper.ui.components.galleryMeta
import com.yakamoz423.xiaowallpaper.ui.components.mediaBadge
import com.yakamoz423.xiaowallpaper.ui.components.rememberLiveWallpaperState
import com.yakamoz423.xiaowallpaper.ui.components.rememberScreenAspect
import com.yakamoz423.xiaowallpaper.ui.sources.SourceAvatar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onGoSources: () -> Unit) {
    val vm = appViewModel { LibraryViewModel(it.library, it.rotation, it.settings, it.downloads, it.sources) }
    val state by vm.state.collectAsStateWithLifecycle()
    val checkingSources by vm.checkingSources.collectAsStateWithLifecycle()
    // Hidden while scrolling down the grid, back on scrolling up.
    var fabShown by rememberSaveable { mutableStateOf(true) }
    val fabScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -1f) fabShown = false else if (available.y > 1f) fabShown = true
                return Offset.Zero
            }
        }
    }
    val screenAspect = rememberScreenAspect()
    val snackbar = remember { SnackbarHostState() }
    val liveWallpaper = rememberLiveWallpaperState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var filterDialog by rememberSaveable { mutableStateOf<FilterDialog?>(null) }
    val selection by vm.selection.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val fullscreen = LocalFullscreenHost.current
    val open = { item: WallpaperEntity ->
        val all = state.items.none { it.id == item.id }
        fullscreen.open { close -> LibraryViewer(vm, item.id, all, close) }
    }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Access to referenced local files may have been granted or revoked while away.
    LifecycleResumeEffect(Unit) {
        vm.verifyReferences()
        onPauseOrDispose {}
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val selected = selection
            if (selected != null) {
                SelectionTopBar(
                    count = selected.size,
                    allSelected = state.items.isNotEmpty() && selected.containsAll(state.items.map { it.id }),
                    onSelectAll = vm::toggleSelectAll,
                    onClose = vm::endSelection,
                ) {
                    WithTooltip(UNEXCLUDE) {
                        IconButton(onClick = { vm.setSelectedInRotation(true) }, enabled = selected.isNotEmpty()) {
                            Icon(Icons.Outlined.Circle, contentDescription = UNEXCLUDE)
                        }
                    }
                    WithTooltip(EXCLUDE) {
                        IconButton(onClick = { vm.setSelectedInRotation(false) }, enabled = selected.isNotEmpty()) {
                            Icon(Icons.Outlined.Block, contentDescription = EXCLUDE)
                        }
                    }
                    WithTooltip("保存到相册") {
                        IconButton(onClick = { vm.saveSelectedToGallery() }, enabled = selected.isNotEmpty()) {
                            Icon(Icons.Outlined.Download, contentDescription = "保存到相册")
                        }
                    }
                    WithTooltip("删除") {
                        IconButton(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty()) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除")
                        }
                    }
                }
            } else {
                TopAppBar(
                    title = { Text("资料库") },
                    actions = {
                        SortMenu(state.sort, state.groupBySource, vm::setSort, vm::setGroupBySource)
                        WithTooltip("多选") {
                            IconButton(onClick = { vm.startSelection() }, enabled = state.items.isNotEmpty()) {
                                Icon(Icons.Outlined.Checklist, contentDescription = "多选")
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = fabShown && selection == null,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut(),
            ) {
                WithTooltip(if (checkingSources) "正在检查自动更新的源" else "检查自动更新的源") {
                    FloatingActionButton(onClick = vm::checkSources) {
                        if (checkingSources) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "检查自动更新的源")
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyVerticalGrid(
            columns = AdaptiveColumns(if (screenAspect > 1f) 220.dp else 160.dp),
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(fabScroll),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                // Clear of the button, so the last row can be scrolled out from under it.
                bottom = padding.calculateBottomPadding() + 88.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                CurrentCard(
                    current = state.current,
                    playlistSize = state.playlistSize,
                    adaptiveSizes = state.adaptiveSizes,
                    scaleMode = state.scaleMode,
                    screenAspect = screenAspect,
                    liveActive = liveWallpaper.isActive,
                    onNext = { vm.next() },
                    onApply = liveWallpaper.apply,
                    onOpen = { state.current?.let(open) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                MediaFilterBar(
                    filter = state.filter,
                    counts = state.counts,
                    facets = LIBRARY_FACETS,
                    onChange = vm::setFilter,
                    onOpenDialog = { filterDialog = it },
                )
            }
            if (state.loaded && state.items.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (state.counts.total == 0) {
                        EmptyState(
                            icon = Icons.Outlined.PhotoLibrary,
                            title = "这里还空空如也",
                            message = "去「壁纸源」添加必应壁纸、哔哩哔哩 UP 主、Wallhaven，或相册图库、本地文件，再挑选喜欢的壁纸",
                        ) { Button(onClick = onGoSources) { Text("去逛逛壁纸源") } }
                    } else {
                        EmptyState(
                            icon = Icons.Outlined.FilterAltOff,
                            title = "没有符合条件的壁纸",
                            message = "换个筛选条件试试",
                        ) {
                            OutlinedButton(onClick = { vm.setFilter(MediaFilter()) }) { Text("清除筛选") }
                        }
                    }
                }
            }
            val card: @Composable LazyGridItemScope.(WallpaperEntity) -> Unit = { item ->
                WallpaperCard(
                    item = item,
                    author = state.authorOf(item),
                    isCurrent = item.id == state.current?.id,
                    selected = selection?.let { item.id in it },
                    scaleMode = state.scaleMode,
                    screenAspect = screenAspect,
                    onClick = { if (selection != null) vm.toggleSelected(item) else open(item) },
                    onToggleRotation = { vm.toggleRotation(item) },
                    onSetCurrent = { vm.setCurrent(item) },
                    onRetry = { vm.retry(item) },
                    onDelete = { vm.delete(item) },
                    onSave = if (item.sourceType.canSaveToGallery) ({ vm.saveToGallery(item) }) else null,
                    onSelect = { vm.startSelection(item) },
                    modifier = Modifier.animateItem(),
                )
            }
            val groups = state.groups
            if (groups == null) {
                items(state.items, key = { it.id }) { card(it) }
            } else {
                groups.forEach { group ->
                    item(key = "group:${group.origin.sourceId ?: group.origin.label}", span = { GridItemSpan(maxLineSpan) }) {
                        GroupHeader(group, Modifier.animateItem())
                    }
                    items(group.items, key = { it.id }) { card(it) }
                }
            }
        }
    }
    if (confirmDelete) {
        val ids = selection.orEmpty()
        val (local, downloaded) = state.items.filter { it.id in ids }.partition { MediaRef.isUri(it.localPath) }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除 ${ids.size} 项？") },
            text = {
                Text(
                    when {
                        local.isEmpty() -> "会同时删除已下载的文件，并移出轮播。"
                        downloaded.isEmpty() -> "仅从资料库和轮播中移除，相册或文件夹中的原文件不受影响。"
                        else -> "会删除已下载的文件并移出轮播；本地相册或文件夹中的原文件不受影响。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteSelected() }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
    FilterDialogHost(
        dialog = filterDialog,
        filter = state.filter,
        counts = state.counts,
        onChange = vm::setFilter,
        onDismiss = { filterDialog = null },
        tagsEmptyHint = "还没有标签。B 站和 Wallhaven 的壁纸会自动获取标签，也可以在预览页手动添加。",
        keywordHint = "标题、简介或作者包含的文字，留空不限",
    )
}

@Composable
private fun SortMenu(sort: LibrarySort, grouped: Boolean, onSelect: (LibrarySort) -> Unit, onGroup: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        WithTooltip("排序：${sort.label}" + if (grouped) "，按来源分组" else "") {
            IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "排序") }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LibrarySort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("按${option.label}") },
                    onClick = { open = false; onSelect(option) },
                    leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null) },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text("按来源分组显示") },
                onClick = { open = false; onGroup(!grouped) },
                leadingIcon = { if (grouped) Icon(Icons.Filled.Check, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun GroupHeader(group: LibraryGroup, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        group.source?.let {
            SourceAvatar(it.type, it.avatarUrl, Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            group.origin.label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Text(group.items.size.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val LIBRARY_FACETS =
    setOf(Facet.SHAPE, Facet.DURATION, Facet.SOURCE, Facet.ROTATION, Facet.TAGS, Facet.KEYWORD, Facet.DOWNLOADING)

internal const val EXCLUDE = "排除出轮播"
internal const val UNEXCLUDE = "加入轮播"

@Composable
private fun CurrentCard(
    current: WallpaperEntity?,
    playlistSize: Int,
    adaptiveSizes: Pair<Int, Int>?,
    scaleMode: ScaleMode,
    screenAspect: Float,
    liveActive: Boolean,
    onNext: () -> Unit,
    onApply: () -> Unit,
    onOpen: () -> Unit,
) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .height(128.dp)
                    .aspectRatio(screenAspect, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (current != null) {
                    WallpaperThumbnail(current, scaleMode, Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Filled.Wallpaper, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("当前壁纸", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    current?.title ?: "尚未选择",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    (adaptiveSizes?.let { (landscape, portrait) -> "轮播列表 横屏 $landscape 张 · 竖屏 $portrait 张" } ?: "轮播列表 $playlistSize 张") +
                        if (liveActive) "" else " · 动态壁纸未启用",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (liveActive) {
                    FilledTonalButton(onClick = onNext, enabled = playlistSize > 1) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("下一张")
                    }
                } else {
                    Button(onClick = onApply) {
                        Icon(Icons.Filled.Wallpaper, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("设为壁纸")
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperCard(
    item: WallpaperEntity,
    author: String,
    isCurrent: Boolean,
    selected: Boolean?,
    scaleMode: ScaleMode,
    screenAspect: Float,
    onClick: () -> Unit,
    onToggleRotation: () -> Unit,
    onSetCurrent: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onSave: (() -> Unit)?,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GalleryCard(
        title = item.title,
        description = item.description,
        meta = galleryMeta(author, item.publishedAt),
        imageAspect = screenAspect,
        onClick = onClick,
        modifier = modifier,
        badge = mediaBadge(item.mediaType, item.durationSec, item.shape),
        selected = selected,
        // Everything is in the rotation unless excluded here.
        topEnd = {
            if (item.inRotation) {
                CardCornerButton(label = EXCLUDE, icon = Icons.Outlined.Circle, onClick = onToggleRotation)
            } else {
                CardCornerButton(
                    label = UNEXCLUDE,
                    icon = Icons.Filled.Block,
                    onClick = onToggleRotation,
                    container = MaterialTheme.colorScheme.error,
                    content = MaterialTheme.colorScheme.onError,
                )
            }
        },
        overlay = {
            if (!item.inRotation && item.status == DownloadStatus.READY) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            }
            if (isCurrent) {
                Badge(
                    text = "当前",
                    container = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                )
            }
            when (item.status) {
                DownloadStatus.PENDING, DownloadStatus.DOWNLOADING -> DownloadOverlay(item)
                DownloadStatus.FAILED -> FailedOverlay(item.error, onRetry)
                DownloadStatus.READY -> Unit
            }
        },
        menu = { close ->
            if (item.status == DownloadStatus.READY) {
                DropdownMenuItem(text = { Text("设置为当前壁纸") }, onClick = { close(); onSetCurrent() })
            }
            DropdownMenuItem(
                text = { Text(if (item.inRotation) EXCLUDE else UNEXCLUDE) },
                onClick = { close(); onToggleRotation() },
            )
            if (item.status == DownloadStatus.FAILED) {
                val isReference = item.localPath?.let(MediaRef::isUri) == true
                DropdownMenuItem(text = { Text(if (isReference) "重新检查" else "重新下载") }, onClick = { close(); onRetry() })
            }
            onSave?.let { save -> DropdownMenuItem(text = { Text("保存到相册") }, onClick = { close(); save() }) }
            DropdownMenuItem(text = { Text("删除") }, onClick = { close(); onDelete() })
            DropdownMenuItem(text = { Text("多选") }, onClick = { close(); onSelect() })
        },
    ) {
        WallpaperThumbnail(item, scaleMode, Modifier.fillMaxSize())
    }
}

@Composable
internal fun DownloadOverlay(item: WallpaperEntity) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (item.status == DownloadStatus.DOWNLOADING && item.progress > 0) {
                CircularProgressIndicator(progress = { item.progress / 100f }, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text("${item.progress}%", color = Color.White, style = MaterialTheme.typography.labelLarge)
            } else {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (item.error != null) "等待重试" else "等待下载",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
internal fun FailedOverlay(error: String?, onRetry: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Color.White)
            Text(
                error ?: "下载失败",
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRetry) { Text("重试", color = Color.White) }
        }
    }
}
