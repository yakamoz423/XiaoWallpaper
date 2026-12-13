package com.yakamoz423.xiaowallpaper.ui.sources

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceNames
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.label
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.source.MEDIA_READ_PERMISSIONS
import com.yakamoz423.xiaowallpaper.ui.components.EmptyState
import com.yakamoz423.xiaowallpaper.ui.components.WithTooltip
import com.yakamoz423.xiaowallpaper.ui.components.appViewModel

val SourceType.icon: ImageVector
    get() = when (this) {
        SourceType.BING -> Icons.Outlined.Public
        SourceType.BILIBILI_UP -> Icons.Outlined.SmartDisplay
        SourceType.WALLHAVEN -> Icons.Outlined.Image
        SourceType.LOCAL -> Icons.Outlined.Image
        SourceType.GALLERY -> Icons.Outlined.PhotoLibrary
        SourceType.FOLDER -> Icons.Outlined.Folder
    }

fun SourceEntity.describe(): String = when (type) {
    SourceType.BING -> "${type.label} · ${param.ifBlank { "zh-CN" }}"
    SourceType.BILIBILI_UP -> "${type.label} · UID $param"
    SourceType.WALLHAVEN -> "${type.label} · " + param.ifBlank { "本月热门" }
    SourceType.LOCAL -> type.label
    SourceType.GALLERY -> "设备上的照片视频媒体"
    SourceType.FOLDER -> "${type.label} · ${folderPath(param)}"
}

/**
 * The file-system path behind a tree URI, e.g. "primary:Pictures" reads as
 * "/storage/emulated/0/Pictures". Providers other than local storage keep their document ID.
 */
private fun folderPath(tree: String): String {
    val uri = tree.toUri()
    val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return "已授权的文件夹"
    if (id.startsWith("raw:")) return id.removePrefix("raw:")
    return when (uri.authority) {
        "com.android.externalstorage.documents" -> {
            val volume = id.substringBefore(':')
            val root = when (volume) {
                "primary" -> "/storage/emulated/0"
                "home" -> "/storage/emulated/0/Documents"
                else -> "/storage/$volume"
            }
            listOf(root, id.substringAfter(':', "")).filter { it.isNotEmpty() }.joinToString("/")
        }
        "com.android.providers.downloads.documents" -> if (id == "downloads") "/storage/emulated/0/Download" else id
        else -> id
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(onOpen: (Long) -> Unit) {
    val vm = appViewModel { SourcesViewModel(it.sources, it.downloads) }
    val sources by vm.sources.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showAdd by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = { TopAppBar(title = { Text("壁纸源") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("添加源") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (sources?.isEmpty() == true) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.TravelExplore,
                        title = "还没有壁纸源",
                        message = "点右下角「添加源」，可以添加必应壁纸、哔哩哔哩 UP 主、Wallhaven，或相册图库、本地文件",
                    )
                }
            }
            items(sources.orEmpty(), key = { it.id }) { source ->
                SourceCard(
                    source = source,
                    onClick = { onOpen(source.id) },
                    onAutoAdd = { vm.setAutoAdd(source, it) },
                    onDelete = { vm.delete(source) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }

    if (showAdd) {
        AddSourceDialog(vm = vm, onDismiss = { showAdd = false; vm.clearSearch() })
    }
}

@Composable
private fun SourceCard(
    source: SourceEntity,
    onClick: () -> Unit,
    onAutoAdd: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var pressAt by remember { mutableStateOf(Offset.Zero) }
    var menuOpen by remember { mutableStateOf(false) }
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Box {
            Column(
                Modifier
                    .pointerInput(Unit) {
                        awaitEachGesture { pressAt = awaitFirstDown(requireUnconsumed = false).position }
                    }
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuOpen = true
                        },
                    )
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceAvatar(source.type, source.avatarUrl, Modifier.size(52.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            source.describe(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        autoUpdateText(source),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (source.autoAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = source.autoAdd, onCheckedChange = onAutoAdd)
                }
            }
            // Zero-size anchor at the press point, so the menu opens under the finger.
            Box(Modifier.offset { IntOffset(pressAt.x.toInt(), pressAt.y.toInt()) }.size(0.dp)) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("浏览") }, onClick = { menuOpen = false; onClick() })
                    DropdownMenuItem(text = { Text("移除此源") }, onClick = { menuOpen = false; onDelete() })
                }
            }
        }
    }
}

/** "自动更新：已启用，标签「动态壁纸」". */
private fun autoUpdateText(source: SourceEntity): String {
    if (!source.autoAdd) return "自动更新：未启用"
    val rule = MediaFilter.fromJson(source.autoAddFilterJson).summary()
    return "自动更新：已启用" + if (rule.isEmpty()) "" else "，$rule"
}

@Composable
fun SourceAvatar(type: SourceType, avatarUrl: String?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarUrl != null) {
            AsyncImage(model = avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(type.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/** What can be added; the local kinds are added straight from the list, the others ask for details first. */
private enum class NewSource(val type: SourceType, val description: String) {
    BING(SourceType.BING, "必应首页每天一张图，可选地区"),
    BILIBILI(SourceType.BILIBILI_UP, "UP 主投稿的视频，可设为动态壁纸"),
    WALLHAVEN(SourceType.WALLHAVEN, "按关键词浏览高清壁纸"),
    GALLERY(SourceType.GALLERY, "浏览相册里的照片和视频，需要授予相册访问权限"),
    FOLDER(SourceType.FOLDER, "选择一个文件夹，浏览其中（含子文件夹）的图片和视频"),
    ;

    val title get() = type.label
}

@Composable
private fun AddSourceDialog(vm: SourcesViewModel, onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf<NewSource?>(null) }
    var biliInput by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var market by rememberSaveable { mutableStateOf(SourceNames.BING_MARKETS.first().first) }
    val search by vm.userSearch.collectAsStateWithLifecycle()
    // Denying still adds the source; its gallery then explains and asks again.
    val mediaPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.addGallery()
        onDismiss()
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            vm.addFolder(tree)
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kind?.let { "添加${it.title}" } ?: "添加壁纸源") },
        text = {
            when (kind) {
                null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    NewSource.entries.forEachIndexed { i, entry ->
                        if (i > 0) HorizontalDivider()
                        val local = entry == NewSource.GALLERY || entry == NewSource.FOLDER
                        ListItem(
                            onClick = {
                                when (entry) {
                                    NewSource.GALLERY -> mediaPermission.launch(MEDIA_READ_PERMISSIONS)
                                    NewSource.FOLDER -> folderPicker.launch(null)
                                    else -> kind = entry
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { SourceAvatar(entry.type, null, Modifier.size(40.dp)) },
                            supportingContent = { Text(entry.description) },
                            trailingContent = {
                                if (local) Icon(Icons.Filled.Add, contentDescription = "添加") else Icon(Icons.Filled.ChevronRight, contentDescription = null)
                            },
                        ) { Text(entry.title) }
                    }
                }

                NewSource.BILIBILI -> Column {
                    OutlinedTextField(
                        value = biliInput,
                        onValueChange = { biliInput = it },
                        label = { Text("UID、空间链接或昵称") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.searchUser(biliInput) }),
                        trailingIcon = {
                            WithTooltip("搜索") {
                                IconButton(onClick = { vm.searchUser(biliInput) }) { Icon(Icons.Filled.Search, contentDescription = "搜索") }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    when {
                        search.loading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator() }
                        search.error != null -> Text(search.error!!, color = MaterialTheme.colorScheme.error)
                    }
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(search.results, key = { it.mid }) { user ->
                            ListItem(
                                onClick = { vm.addBilibili(user); onDismiss() },
                                supportingContent = {
                                    Text(buildString {
                                        append("UID ${user.mid}")
                                        if (user.fans > 0) append(" · 粉丝 ${user.fans}")
                                        if (user.videos > 0) append(" · 视频 ${user.videos}")
                                    })
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = { SourceAvatar(SourceType.BILIBILI_UP, user.face, Modifier.size(40.dp)) },
                                trailingContent = { Icon(Icons.Filled.Add, contentDescription = "添加") },
                            ) { Text(user.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            HorizontalDivider()
                        }
                    }
                }

                NewSource.WALLHAVEN -> OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("关键词（留空为本月热门）") },
                    placeholder = { Text("如 landscape、anime、city") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                NewSource.BING -> Column {
                    Text("选择地区", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceNames.BING_MARKETS.forEach { (code, label) ->
                            FilterChip(selected = market == code, onClick = { market = code }, label = { Text(label) })
                        }
                    }
                }

                NewSource.GALLERY, NewSource.FOLDER -> Unit
            }
        },
        confirmButton = {
            when (kind) {
                NewSource.WALLHAVEN -> TextButton(onClick = { vm.addWallhaven(keyword); onDismiss() }) { Text("添加") }
                NewSource.BING -> TextButton(onClick = { vm.addBing(market); onDismiss() }) { Text("添加") }
                else -> Unit
            }
        },
        dismissButton = {
            if (kind == null) {
                TextButton(onClick = onDismiss) { Text("取消") }
            } else {
                TextButton(onClick = { kind = null; vm.clearSearch() }) { Text("返回") }
            }
        },
    )
}
