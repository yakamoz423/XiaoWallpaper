package com.yakamoz423.xiaowallpaper.ui.preview

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.ui.components.DarkSystemBarsEffect
import com.yakamoz423.xiaowallpaper.ui.components.formatBytes
import com.yakamoz423.xiaowallpaper.ui.components.galleryMeta
import com.yakamoz423.xiaowallpaper.ui.components.WithTooltip
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** What [MediaViewer] shows for one item. */
data class ViewerPage(
    val title: String,
    /** One line under the title: author, date, size and so on. */
    val info: String,
    val description: String = "",
    /** Shown at once; usually the thumbnail the grid already loaded. */
    val placeholder: Any?,
    /** The full-size image, drawn over [placeholder] once loaded. */
    val image: Any? = null,
    /** A [com.yakamoz423.xiaowallpaper.media.MediaRef] path, played while its page is the current one. */
    val video: String? = null,
    /** Online playback: the whole video, started from a play button, when there is no [video] file; else its sound. */
    val stream: (suspend () -> ViewerStream)? = null,
) {
    val isVideo get() = video != null || stream != null
}

/** "醍醐虎太郎 · 12月10日 · 竖屏 · 0:13 · 1080×1920 · 3.2 MB" */
fun viewerInfo(author: String, publishedAt: Long, kind: String, width: Int, height: Int, fileSize: Long): String = listOfNotNull(
    galleryMeta(author, publishedAt).ifBlank { null },
    kind,
    "${width}×$height".takeIf { width > 0 && height > 0 },
    formatBytes(fileSize).takeIf { fileSize > 0 },
).joinToString(" · ")

/** Opens an item's web page in the browser; returns what to tell the user. */
fun Context.openPage(url: String): String = try {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    "正在打开原页面"
} catch (_: ActivityNotFoundException) {
    "没有可以打开网页的应用"
}

/**
 * Fullscreen pages over [items], swiped left and right. Tapping the media hides the bars; pinching
 * out fills the screen and pinching in shows the whole picture. The current item stays in view while
 * [items] changes; when it is removed its neighbour takes its place, and once nothing is left the
 * viewer closes. Back is left to the navigation, which owns the predictive animation.
 */
@Composable
fun <T> MediaViewer(
    items: List<T>,
    initialKey: Any,
    key: (T) -> Any,
    page: (T) -> ViewerPage,
    messages: Flow<String>,
    onDismiss: () -> Unit,
    onSettled: (index: Int) -> Unit = {},
    overlay: @Composable BoxScope.(T) -> Unit = {},
    tags: @Composable (T) -> Unit = {},
    actions: (T) -> List<ViewerAction>,
) {
    DarkSystemBarsEffect()
    // Before the list first loads there is nothing to start from; empty after that means all were removed.
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(items.isEmpty()) {
        if (items.isNotEmpty()) loaded = true else if (loaded) onDismiss()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (items.isNotEmpty()) ViewerPager(items, initialKey, key, page, messages, onDismiss, onSettled, overlay, tags, actions)
    }
}

@Composable
private fun <T> ViewerPager(
    items: List<T>,
    initialKey: Any,
    key: (T) -> Any,
    page: (T) -> ViewerPage,
    messages: Flow<String>,
    onDismiss: () -> Unit,
    onSettled: (index: Int) -> Unit,
    overlay: @Composable BoxScope.(T) -> Unit,
    tags: @Composable (T) -> Unit,
    actions: (T) -> List<ViewerAction>,
) {
    val latestItems by rememberUpdatedState(items)
    val latestOnSettled by rememberUpdatedState(onSettled)
    val pager = rememberPagerState(remember { items.indexOfFirst { key(it) == initialKey }.coerceAtLeast(0) }) { items.size }
    var currentKey by remember { mutableStateOf(initialKey) }
    var crop by rememberSaveable { mutableStateOf(false) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    val (muted, setMuted) = rememberPreviewMuted()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Online-only videos the user started; they keep playing when swiped back to.
    val streaming = remember { mutableStateSetOf<Any>() }

    LaunchedEffect(messages) { messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { index ->
            latestItems.getOrNull(index)?.let { currentKey = key(it) }
            latestOnSettled(index)
        }
    }
    LaunchedEffect(items) {
        val index = items.indexOfFirst { key(it) == currentKey }
        when {
            index < 0 -> currentKey = key(items[pager.currentPage.coerceAtMost(items.lastIndex)])
            index != pager.currentPage && !pager.isScrollInProgress -> pager.scrollToPage(index)
        }
    }
    val current = items[pager.currentPage.coerceAtMost(items.lastIndex)]
    val currentPage = page(current)

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pager,
            key = { key(items[it]) },
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            val item = items[index]
            val p = page(item)
            val scale = if (crop) ContentScale.Crop else ContentScale.Fit
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null) { chrome = !chrome }
                    .pinchToZoom { zoomIn -> crop = zoomIn },
            ) {
                var videoRendering by remember { mutableStateOf(false) }
                val started = p.video != null || key(item) in streaming
                val playing = p.isVideo && started && index == pager.settledPage
                if (playing) {
                    VideoPlayer(
                        file = p.video,
                        stream = p.stream,
                        crop = crop,
                        muted = muted,
                        onRenderingChange = { videoRendering = it },
                        onError = { message ->
                            streaming -= key(item)
                            scope.launch { snackbar.showSnackbar(message) }
                        },
                    )
                }
                // Drawn over the player: its surface is blank until the first frame. Faded out after, as
                // covers can differ in shape from their video and would show around a fitted one.
                AnimatedVisibility(
                    visible = !videoRendering,
                    enter = EnterTransition.None,
                    exit = fadeOut(tween(COVER_FADE_MS)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        // AsyncImage keeps its first contentScale; Image follows pinches.
                        val full = p.image?.let { rememberAsyncImagePainter(it) }
                        val fullState = full?.state?.collectAsState()
                        // A thumbnail of another shape would show around the fitted image.
                        if (fullState?.value !is AsyncImagePainter.State.Success) {
                            Image(rememberAsyncImagePainter(p.placeholder), contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxSize())
                        }
                        if (full != null) {
                            Image(full, contentDescription = p.title, contentScale = scale, modifier = Modifier.fillMaxSize())
                        }
                        if (playing && p.video == null) CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                    }
                }
                if (p.isVideo && !started) {
                    WithTooltip("在线播放", Modifier.align(Alignment.Center)) {
                        FilledTonalIconButton(
                            onClick = { streaming += key(item) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Black.copy(alpha = 0.5f), contentColor = Color.White),
                            modifier = Modifier.size(72.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "在线播放", Modifier.size(40.dp))
                        }
                    }
                }
                overlay(item)
            }
        }

        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Black.copy(alpha = 0.4f), Color.Transparent)))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WithTooltip("返回") {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White) }
                }
                Column(Modifier.weight(1f)) {
                    Text(currentPage.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(currentPage.info, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "${pager.currentPage + 1} / ${items.size}",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                val soundLabel = when {
                    !currentPage.isVideo -> "图片没有声音"
                    muted -> "打开声音"
                    else -> "静音"
                }
                WithTooltip(soundLabel) {
                    IconButton(
                        onClick = { setMuted(!muted) },
                        enabled = currentPage.isVideo,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.38f)),
                    ) {
                        Icon(
                            if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = soundLabel,
                        )
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter)) {
            SnackbarHost(snackbar)
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.4f), Color.Black.copy(alpha = 0.75f))))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (currentPage.description.isNotBlank()) {
                        var expanded by remember(key(current)) { mutableStateOf(false) }
                        Text(
                            currentPage.description,
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = if (expanded) EXPANDED_DESCRIPTION_LINES else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .clickable(interactionSource = null, indication = null) { expanded = !expanded },
                        )
                    }
                    tags(current)
                    ViewerActionRow(
                        actions(current),
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    )
                }
            }
        }
    }
}

/** The remembered sound choice for viewer videos, and its setter; saved app-wide so a quick exit keeps it. */
@Composable
private fun rememberPreviewMuted(): Pair<Boolean, (Boolean) -> Unit> {
    val container = (LocalContext.current.applicationContext as XiaoApp).container
    val muted by container.settings.previewMuted.collectAsStateWithLifecycle(initialValue = true)
    return muted to { value -> container.appScope.launch { container.settings.setPreviewMuted(value) } }
}

/**
 * Reports one pinch per gesture: out ([onPinch] with true) or in. Two-finger input is consumed so
 * the pager and taps ignore it; single-finger input passes through.
 */
private fun Modifier.pinchToZoom(onPinch: (zoomIn: Boolean) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoom = 1f
        var reported = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                event.changes.forEach { it.consume() }
                if (!reported && (zoom > PINCH_THRESHOLD || zoom < 1 / PINCH_THRESHOLD)) {
                    onPinch(zoom > 1f)
                    reported = true
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** How far the fingers must spread or close, as a scale factor, to count as a pinch. */
private const val PINCH_THRESHOLD = 1.15f

private const val COVER_FADE_MS = 300

private val ACTION_GAP = 12.dp

private const val EXPANDED_DESCRIPTION_LINES = 12

/** A button in the viewer's bottom row. */
data class ViewerAction(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val kind: Kind = Kind.ICON,
    /** A labelled button for a state that is already in effect: looks disabled, but tapping undoes it. */
    val muted: Boolean = false,
    val onClick: () -> Unit,
) {
    /** [ICON] buttons are named by a tooltip; the others show their label. */
    enum class Kind { ICON, PRIMARY, TONAL }
}

/**
 * [actions] in one centred row when they fit. Otherwise the icon buttons keep a row and the
 * labelled ones go below it, side by side at equal widths if their labels fit, else one per row.
 */
@Composable
private fun ViewerActionRow(actions: List<ViewerAction>, modifier: Modifier = Modifier) {
    Layout(content = { actions.forEach { ViewerActionButton(it) } }, modifier = modifier) { measurables, constraints ->
        val gap = ACTION_GAP.roundToPx()
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val natural = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        // Rows of placeables, each centred.
        val rows: List<List<Placeable>> = if (natural.sum() + gap * (measurables.size - 1) <= width) {
            listOf(measurables.map { it.measure(loose) })
        } else {
            val (labelled, icons) = measurables.indices.partition { actions[it].kind != ViewerAction.Kind.ICON }
            val shared = if (labelled.isEmpty()) 0 else (width - gap * (labelled.size - 1)) / labelled.size
            val buttons = if (labelled.all { natural[it] <= shared }) {
                listOf(labelled.map { measurables[it].measure(Constraints.fixedWidth(shared)) })
            } else {
                labelled.map { listOf(measurables[it].measure(Constraints.fixedWidth(width))) }
            }
            listOf(icons.map { measurables[it].measure(loose) }) + buttons
        }.filter { it.isNotEmpty() }
        val heights = rows.map { row -> row.maxOf { it.height } }
        layout(width, (heights.sum() + gap * (rows.size - 1)).coerceAtLeast(0)) {
            var y = 0
            rows.forEachIndexed { r, row ->
                var x = (width - row.sumOf { it.width } - gap * (row.size - 1)) / 2
                row.forEach {
                    it.placeRelative(x, y + (heights[r] - it.height) / 2)
                    x += it.width + gap
                }
                y += heights[r] + gap
            }
        }
    }
}

@Composable
private fun ViewerActionButton(action: ViewerAction) {
    // Disabled and muted labelled buttons (已经是当前壁纸, 已添加到资料库) stay readable over bright media.
    val disabledContainer = Color.Black.copy(alpha = 0.45f)
    val disabledContent = Color.White.copy(alpha = 0.75f)
    val muted = ButtonDefaults.buttonColors(containerColor = disabledContainer, contentColor = disabledContent)
    val label: @Composable RowScope.() -> Unit = {
        Icon(action.icon, contentDescription = null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(action.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    when (action.kind) {
        ViewerAction.Kind.ICON -> WithTooltip(action.label) {
            FilledTonalIconButton(onClick = action.onClick, enabled = action.enabled) { Icon(action.icon, contentDescription = action.label) }
        }
        ViewerAction.Kind.PRIMARY -> Button(
            onClick = action.onClick,
            enabled = action.enabled,
            colors = if (action.muted) muted else ButtonDefaults.buttonColors(disabledContainerColor = disabledContainer, disabledContentColor = disabledContent),
            content = label,
        )
        ViewerAction.Kind.TONAL -> FilledTonalButton(
            onClick = action.onClick,
            enabled = action.enabled,
            colors = if (action.muted) muted else ButtonDefaults.filledTonalButtonColors(disabledContainerColor = disabledContainer, disabledContentColor = disabledContent),
            content = label,
        )
    }
}

/** Tags as chips; [onRemove] and [onAdd] make them editable. Shows nothing when there is nothing to show. */
@Composable
fun ViewerTagRow(tags: List<String>, onRemove: ((String) -> Unit)? = null, onAdd: (() -> Unit)? = null) {
    if (tags.isEmpty() && onAdd == null) return
    val colors = InputChipDefaults.inputChipColors(
        containerColor = Color.White.copy(alpha = 0.16f),
        labelColor = Color.White,
        trailingIconColor = Color.White.copy(alpha = 0.8f),
        leadingIconColor = Color.White,
        disabledContainerColor = Color.White.copy(alpha = 0.16f),
        disabledLabelColor = Color.White,
    )
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { tag ->
            InputChip(
                selected = false,
                onClick = { onRemove?.invoke(tag) },
                enabled = onRemove != null,
                label = { Text(tag) },
                trailingIcon = onRemove?.let {
                    { Icon(Icons.Filled.Close, contentDescription = "删除标签 $tag", Modifier.size(InputChipDefaults.IconSize)) }
                },
                colors = colors,
                border = null,
            )
        }
        if (onAdd != null) {
            InputChip(
                selected = false,
                onClick = onAdd,
                label = { Text("添加标签") },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(InputChipDefaults.IconSize)) },
                colors = colors,
                border = null,
            )
        }
    }
}

@Composable
fun AddTagDialog(suggestions: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val tag = text.trim()
    val matches = suggestions.filter { tag.isEmpty() || it.contains(tag, ignoreCase = true) }.take(MAX_SUGGESTIONS)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加标签") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.replace("\n", "") },
                    placeholder = { Text("输入标签") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (tag.isNotEmpty()) onAdd(tag) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (matches.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        matches.forEach { AssistChip(onClick = { onAdd(it) }, label = { Text(it) }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(tag) }, enabled = tag.isNotEmpty()) { Text("添加") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private const val MAX_SUGGESTIONS = 12
