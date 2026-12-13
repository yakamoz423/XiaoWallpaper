package com.yakamoz423.xiaowallpaper.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakamoz423.xiaowallpaper.BuildConfig
import com.yakamoz423.xiaowallpaper.data.settings.AppSettings
import com.yakamoz423.xiaowallpaper.data.settings.GalleryDate
import com.yakamoz423.xiaowallpaper.data.settings.LoopMode
import com.yakamoz423.xiaowallpaper.data.settings.INTERVAL_ON_SCREEN_OFF
import com.yakamoz423.xiaowallpaper.data.settings.OrientationFilter
import com.yakamoz423.xiaowallpaper.data.settings.RotationOrder
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.data.settings.VideoQuality
import com.yakamoz423.xiaowallpaper.data.settings.autoUpdateLabel
import com.yakamoz423.xiaowallpaper.ui.components.appViewModel
import com.yakamoz423.xiaowallpaper.ui.components.formatBytes
import com.yakamoz423.xiaowallpaper.ui.components.rememberLiveWallpaperState
import com.yakamoz423.xiaowallpaper.work.LoopVariantProgress

private val INTERVALS = listOf(
    0 to "不自动切换", INTERVAL_ON_SCREEN_OFF to "每次锁屏", 5 to "5 分钟", 15 to "15 分钟", 30 to "30 分钟", 60 to "1 小时",
    180 to "3 小时", 360 to "6 小时", 720 to "12 小时", 1440 to "每天",
)

private val AUTO_UPDATE_HOURS = listOf(1, 3, 6, 12, 24)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val vm = appViewModel { SettingsViewModel(it.settings, it.bilibili, it.library, it.downloads) }
    val settings by vm.state.collectAsStateWithLifecycle()
    val biliUser by vm.biliUser.collectAsStateWithLifecycle()
    val storage by vm.storageBytes.collectAsStateWithLifecycle()
    val loopProgress by vm.loopVariantProgress.collectAsStateWithLifecycle()
    val login by vm.login.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val liveWallpaper = rememberLiveWallpaperState()
    var showCookieDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = { TopAppBar(title = { Text("设置") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val s = settings ?: return@Scaffold
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 32.dp,
                ),
            ) {
                item { LiveWallpaperCard(liveWallpaper.isActive, liveWallpaper.apply) }

                item { SectionHeader("轮播") }
                item {
                    DropdownRow(
                        title = "切换间隔",
                        value = INTERVALS.firstOrNull { it.first == s.intervalMinutes }?.second ?: "${s.intervalMinutes} 分钟",
                        supporting = if (s.intervalMinutes == INTERVAL_ON_SCREEN_OFF) "每次熄屏后换一张，下次亮屏即可看到新壁纸" else null,
                        options = INTERVALS.map { it.second },
                        onSelect = { i -> vm.update { it.copy(intervalMinutes = INTERVALS[i].first) } },
                    )
                }
                item {
                    SwitchRow("双击桌面切换", "在桌面空白处双击切到下一张（部分系统桌面不会把点击传给壁纸，可改用快捷开关「更换壁纸」）", s.doubleTapNext) { v ->
                        vm.update { it.copy(doubleTapNext = v) }
                    }
                }
                item {
                    SegmentedRow(
                        title = "轮播顺序",
                        supporting = when (s.rotationOrder) {
                            RotationOrder.SHUFFLE -> "随机挑选，近期播过的不会很快重复"
                            RotationOrder.ADDED -> "按加入资料库的先后依次播放，播完从头开始"
                            RotationOrder.PUBLISHED -> "按发布的先后依次播放，播完从头开始"
                        },
                        options = RotationOrder.entries.map { it.label },
                        selected = s.rotationOrder.ordinal,
                        onSelect = { i -> vm.update { it.copy(rotationOrder = RotationOrder.entries[i]) } },
                    )
                }
                item {
                    SegmentedRow(
                        title = "轮播内容",
                        supporting = orientationDescription(s.orientationFilter),
                        options = OrientationFilter.entries.map { it.label },
                        selected = s.orientationFilter.ordinal,
                        onSelect = { i -> vm.update { it.copy(orientationFilter = OrientationFilter.entries[i]) } },
                    )
                }

                item { SectionHeader("显示") }
                item {
                    SegmentedRow(
                        title = "缩放方式",
                        supporting = when (s.scaleMode) {
                            ScaleMode.CROP -> "铺满屏幕，超出部分裁掉"
                            ScaleMode.FIT -> "完整显示画面，空余处用模糊的画面填充"
                        },
                        options = listOf("填充裁剪", "完整显示"),
                        selected = s.scaleMode.ordinal,
                        onSelect = { i -> vm.update { it.copy(scaleMode = ScaleMode.entries[i]) } },
                    )
                }
                item {
                    SegmentedRow(
                        title = "视频循环方式",
                        supporting = loopModeDescription(s.loopMode, loopProgress),
                        options = LoopMode.entries.map { it.label },
                        selected = s.loopMode.ordinal,
                        onSelect = { i -> vm.update { it.copy(loopMode = LoopMode.entries[i]) } },
                    )
                }
                item { TransitionRow(s) { ms -> vm.update { it.copy(transitionMs = ms) } } }

                item { SectionHeader("下载与更新") }
                item {
                    DropdownRow(
                        title = "自动更新频率",
                        value = autoUpdateLabel(s.autoUpdateHours),
                        supporting = "在壁纸源画廊右上角启用自动更新后，按此频率检查新内容，符合该源筛选条件的会自动加入资料库",
                        options = AUTO_UPDATE_HOURS.map(::autoUpdateLabel),
                        onSelect = { i -> vm.update { it.copy(autoUpdateHours = AUTO_UPDATE_HOURS[i]) } },
                    )
                }
                item {
                    SwitchRow("仅在 Wi-Fi 下下载", "对之后新加入的下载任务生效", s.wifiOnly) { v -> vm.update { it.copy(wifiOnly = v) } }
                }
                item {
                    SegmentedRow(
                        title = "保存到相册的时间",
                        options = GalleryDate.entries.map { it.label },
                        selected = s.galleryDate.ordinal,
                        onSelect = { i -> vm.update { it.copy(galleryDate = GalleryDate.entries[i]) } },
                        supporting = "选发布时间会写入图片的拍摄时间和视频的创建时间，相册会把它们排在发布当天",
                    )
                }
                item {
                    DropdownRow(
                        title = "B站视频清晰度上限",
                        value = s.videoQuality.label,
                        supporting = "未登录最高 480P；4K 需要大会员",
                        options = VideoQuality.entries.map { it.label },
                        onSelect = { i -> vm.update { it.copy(videoQuality = VideoQuality.entries[i]) } },
                    )
                }
                item {
                    ListItem(
                        supportingContent = { Text(biliUser?.let { "已登录：$it" } ?: "未登录") },
                        trailingContent = {
                            if (biliUser != null) {
                                TextButton(onClick = { vm.logout() }) { Text("退出") }
                            } else {
                                Row {
                                    TextButton(onClick = { showCookieDialog = true }) { Text("填 Cookie") }
                                    Button(onClick = { vm.startQrLogin() }) { Text("扫码登录") }
                                }
                            }
                        },
                    ) { Text("B站账号") }
                }

                item { SectionHeader("存储与关于") }
                item {
                    ListItem(supportingContent = { Text(formatBytes(storage)) }) { Text("壁纸占用空间") }
                }
                item {
                    ListItem(
                        supportingContent = { Text("版本 ${BuildConfig.VERSION_NAME} · 可在快捷设置中添加「更换壁纸」「保持亮屏」磁贴") },
                    ) { Text("小壁纸") }
                }
            }
        }
    }

    if (login != LoginState.Idle) {
        BiliQrLoginDialog(state = login, onRetry = { vm.startQrLogin() }, onDismiss = { vm.cancelLogin() })
    }
    if (showCookieDialog) {
        CookieDialog(onConfirm = { vm.loginWithCookie(it); showCookieDialog = false }, onDismiss = { showCookieDialog = false })
    }
}

private fun orientationDescription(filter: OrientationFilter): String = when (filter) {
    OrientationFilter.ALL -> "不区分横竖屏"
    OrientationFilter.ADAPTIVE -> "横屏时轮播横屏壁纸，竖屏时轮播竖屏壁纸，转屏时立即切换"
    OrientationFilter.LANDSCAPE -> "只轮播横屏壁纸"
    OrientationFilter.PORTRAIT -> "只轮播竖屏壁纸"
} + if (filter == OrientationFilter.ALL) "" else "；接近正方形的两边都算，没有符合方向的壁纸时轮播全部"

private fun loopModeDescription(mode: LoopMode, progress: LoopVariantProgress?): String = when (mode) {
    LoopMode.LOOP -> "播完立即从头开始"
    LoopMode.FREEZE -> "播完停在最后一帧，回到桌面或亮屏时重播"
    LoopMode.CROSSFADE -> "结尾淡入淡出到开头，时长同「过渡动画」（至少 0.3 秒）"
    LoopMode.PINGPONG -> if (progress != null) {
        "正在生成倒放版本：${progress.title.orEmpty()} ${(progress.fraction * 100).toInt()}%（剩余 ${progress.remaining} 个）"
    } else {
        "播完倒放回开头。需在后台为每个视频生成正放+倒放版本，会额外占用存储；生成完成前暂用淡入淡出"
    }
}

@Composable
private fun LiveWallpaperCard(active: Boolean, onApply: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (active) Icons.Filled.CheckCircle else Icons.Filled.Wallpaper, contentDescription = null)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(if (active) "小壁纸正在作为系统壁纸运行" else "尚未设为系统壁纸", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (active) "资料库的轮播会自动应用到桌面" else "设置后才能在桌面上轮播静态与动态壁纸",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (active) OutlinedButton(onClick = onApply) { Text("重新应用") } else Button(onClick = onApply) { Text("设为壁纸") }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    ) { Text(title) }
}

@Composable
private fun DropdownRow(title: String, value: String, options: List<String>, onSelect: (Int) -> Unit, supporting: String? = null) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = {
            Box {
                OutlinedButton(onClick = { open = true }) { Text(value) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    options.forEachIndexed { i, label ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(i) })
                    }
                }
            }
        },
    ) { Text(title) }
}

@Composable
private fun SegmentedRow(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit, supporting: String? = null) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) {
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.padding(4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = i == selected,
                    onClick = { onSelect(i) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                ) { Text(label) }
            }
        }
    }
}

@Composable
private fun TransitionRow(settings: AppSettings, onChange: (Int) -> Unit) {
    val state = remember(settings.transitionMs) {
        SliderState(settings.transitionMs.toFloat(), 19, 0f..2000f)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("过渡动画", style = MaterialTheme.typography.bodyLarge)
            Text(if (state.value < 50) "无" else "%.1f 秒".format(state.value / 1000), style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            state = state,
            onValueChange = { state.value = it },
            onValueChangeFinished = { onChange(state.value.toInt()) },
        )
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}
