package com.yakamoz423.xiaowallpaper.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yakamoz423.xiaowallpaper.data.db.MediaType
import com.yakamoz423.xiaowallpaper.data.db.PictureShape
import com.yakamoz423.xiaowallpaper.data.source.formatDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class GalleryBadge(val text: String, val icon: ImageVector)

/**
 * The card both galleries use: image with a bottom-start badge, a two-line title whose spare
 * second line shows the description, and an "author · date" line. Long press opens [menu];
 * a non-null [selected] switches the card to selection mode, where clicks toggle selection.
 */
@Composable
fun GalleryCard(
    title: String,
    description: String,
    meta: String,
    imageAspect: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: GalleryBadge? = null,
    selected: Boolean? = null,
    topEnd: @Composable BoxScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit = {},
    image: @Composable BoxScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var pressAt by remember { mutableStateOf(Offset.Zero) }
    var menuOpen by remember { mutableStateOf(false) }
    val shape = CardDefaults.elevatedShape
    ElevatedCard(
        modifier = modifier.then(
            if (selected == true) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
        ),
    ) {
        Box {
            Column(
                Modifier
                    .pointerInput(Unit) {
                        awaitEachGesture { pressAt = awaitFirstDown(requireUnconsumed = false).position }
                    }
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = {
                            if (selected != null) {
                                onClick()
                            } else {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuOpen = true
                            }
                        },
                    ),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(imageAspect)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    image()
                    if (badge != null) {
                        Badge(text = badge.text, icon = badge.icon, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                    }
                    overlay()
                    if (selected == null) {
                        topEnd()
                    } else {
                        Icon(
                            if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                            contentDescription = if (selected) "已选择" else "未选择",
                            tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                                .padding(2.dp),
                        )
                    }
                }
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    TitleBlock(title, description)
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Zero-size anchor at the press point, so the menu opens under the finger.
            Box(Modifier.offset { IntOffset(pressAt.x.toInt(), pressAt.y.toInt()) }.size(0.dp)) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    menu { menuOpen = false }
                }
            }
        }
    }
}

/** The round button in a card's top-end corner, readable over any image. */
@Composable
fun BoxScope.CardCornerButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    container: Color = Color.Black.copy(alpha = 0.3f),
    content: Color = Color.White,
) {
    WithTooltip(label, Modifier.align(Alignment.TopEnd)) {
        IconButton(onClick = onClick) {
            Icon(
                icon,
                contentDescription = label,
                tint = content,
                // As large as the selection-mode circle that takes its place.
                modifier = Modifier
                    .background(container, CircleShape)
                    .padding(4.dp)
                    .size(20.dp),
            )
        }
    }
}

/** Always two lines tall, so cards in a row line up. */
@Composable
private fun TitleBlock(title: String, description: String) {
    val style = MaterialTheme.typography.titleSmall
    val faded = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxWidthPx = constraints.maxWidth
        val oneLine = remember(title, maxWidthPx, style) {
            !measurer.measure(title, style, maxLines = 1, constraints = Constraints(maxWidth = maxWidthPx)).hasVisualOverflow
        }
        val text = if (oneLine && description.isNotBlank()) {
            buildAnnotatedString {
                append(title)
                append('\n')
                withStyle(SpanStyle(color = faded, fontWeight = FontWeight.Normal)) { append(description.replace('\n', ' ')) }
            }
        } else {
            AnnotatedString(title)
        }
        Text(text, style = style, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** "竖屏 · 0:13"; falls back to 静态/动态 when neither is known. */
fun mediaBadge(mediaType: MediaType, durationSec: Int, shape: PictureShape?): GalleryBadge {
    val isVideo = mediaType == MediaType.VIDEO
    val text = listOfNotNull(
        shape?.label,
        formatDuration(durationSec).takeIf { isVideo && durationSec > 0 },
    ).joinToString(" · ").ifEmpty { if (isVideo) "动态" else "静态" }
    return GalleryBadge(text, if (isVideo) Icons.Filled.PlayCircle else Icons.Outlined.Image)
}

/** "醍醐虎太郎 · 12月10日"; the year is shown for earlier years. */
fun galleryMeta(author: String, publishedAt: Long): String =
    listOfNotNull(author.ifBlank { null }, formatPublished(publishedAt)).joinToString(" · ")

private fun formatPublished(epochMs: Long): String? {
    if (epochMs <= 0) return null
    val date = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()
    return if (date.year == LocalDate.now().year) "${date.monthValue}月${date.dayOfMonth}日" else "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
}

/** Replaces a gallery's top bar while selecting; Back leaves selection mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    BackHandler(onBack = onClose)
    TopAppBar(
        title = { Text(if (count == 0) "选择项目" else "已选择 $count 项") },
        navigationIcon = {
            WithTooltip("退出多选") { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "退出多选") } }
        },
        actions = {
            TextButton(onClick = onSelectAll) { Text(if (allSelected) "全不选" else "全选") }
            actions()
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}
