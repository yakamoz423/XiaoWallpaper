package com.yakamoz423.xiaowallpaper.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.yakamoz423.xiaowallpaper.data.db.PictureShape
import com.yakamoz423.xiaowallpaper.data.filter.DurationFilter
import com.yakamoz423.xiaowallpaper.data.filter.Facet
import com.yakamoz423.xiaowallpaper.data.filter.FacetCounts
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.filter.rotationLabel

/** Dialogs opened from [MediaFilterBar]; host them at screen level, outside any lazy list. */
enum class FilterDialog { TAGS, KEYWORD }

/** «全部» resets everything; the other chips offer the given [facets]. */
@Composable
fun MediaFilterBar(
    filter: MediaFilter,
    counts: FacetCounts,
    facets: Set<Facet>,
    onChange: (MediaFilter) -> Unit,
    onOpenDialog: (FilterDialog) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = !filter.isActive, onClick = { onChange(MediaFilter()) }, label = { Text("全部 ${counts.total}") })
        VerticalDivider(Modifier.height(24.dp))
        if (Facet.ROTATION in facets) {
            FacetChip(
                name = "列表",
                selected = filter.inRotation,
                options = listOf(true, false).map { it to (counts.rotation[it] ?: 0) },
                label = ::rotationLabel,
                onSelect = { onChange(filter.copy(inRotation = it)) },
            )
        }
        if (Facet.SOURCE in facets) {
            FacetChip(
                name = "来源",
                selected = filter.origin,
                options = counts.source.entries.sortedByDescending { it.value }.map { it.key to it.value },
                label = { it.label },
                onSelect = { onChange(filter.copy(origin = it)) },
            )
        }
        if (Facet.ALBUM in facets) {
            FacetChip(
                name = "相册",
                selected = filter.album,
                options = counts.albums,
                label = { it },
                onSelect = { onChange(filter.copy(album = it)) },
            )
        }
        if (Facet.SHAPE in facets) {
            FacetChip(
                name = "方向",
                selected = filter.shape,
                options = PictureShape.entries.map { it to (counts.shape[it] ?: 0) },
                label = { it.label },
                onSelect = { onChange(filter.copy(shape = it)) },
            )
        }
        if (Facet.DURATION in facets) {
            FacetChip(
                name = "时长",
                selected = filter.duration,
                options = DurationFilter.entries.map { it to (counts.duration[it] ?: 0) },
                label = { it.label },
                dividerAfter = DurationFilter.DYNAMIC,
                onSelect = { onChange(filter.copy(duration = it)) },
            )
        }
        if (Facet.TAGS in facets) {
            FilterChip(
                selected = filter.tags.isNotEmpty(),
                onClick = { onOpenDialog(FilterDialog.TAGS) },
                label = {
                    Text(
                        when (filter.tags.size) {
                            0 -> "标签"
                            1 -> filter.tags.first()
                            else -> "标签 · ${filter.tags.size}"
                        },
                    )
                },
                trailingIcon = { DropDownIcon() },
            )
        }
        if (Facet.KEYWORD in facets) {
            FilterChip(
                selected = filter.keyword.isNotBlank(),
                onClick = { onOpenDialog(FilterDialog.KEYWORD) },
                label = { Text(filter.keyword.ifBlank { "关键词" }) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) },
            )
        }
        if (Facet.DOWNLOADING in facets && (counts.downloading > 0 || filter.downloadingOnly)) {
            FilterChip(
                selected = filter.downloadingOnly,
                onClick = { onChange(filter.copy(downloadingOnly = !filter.downloadingOnly)) },
                label = { Text("下载中 ${counts.downloading}") },
            )
        }
    }
}

@Composable
fun FilterDialogHost(
    dialog: FilterDialog?,
    filter: MediaFilter,
    counts: FacetCounts,
    onChange: (MediaFilter) -> Unit,
    onDismiss: () -> Unit,
    tagsEmptyHint: String,
    keywordHint: String = "标题包含的文字，留空不限",
) {
    when (dialog) {
        FilterDialog.TAGS -> TagFilterSheet(
            tags = counts.tags,
            selected = filter.tags,
            emptyHint = tagsEmptyHint,
            onToggle = { tag -> onChange(filter.copy(tags = if (tag in filter.tags) filter.tags - tag else filter.tags + tag)) },
            onClear = { onChange(filter.copy(tags = emptySet())) },
            onDismiss = onDismiss,
        )
        FilterDialog.KEYWORD -> KeywordDialog(
            initial = filter.keyword,
            hint = keywordHint,
            onConfirm = { onChange(filter.copy(keyword = it.trim())); onDismiss() },
            onDismiss = onDismiss,
        )
        null -> Unit
    }
}

@Composable
private fun DropDownIcon() =
    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize))

/** A chip that opens a single-choice menu; options that would leave nothing are disabled. */
@Composable
private fun <T : Any> FacetChip(
    name: String,
    selected: T?,
    options: List<Pair<T, Int>>,
    label: (T) -> String,
    onSelect: (T?) -> Unit,
    dividerAfter: T? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { expanded = true },
            label = { Text(selected?.let(label) ?: name) },
            trailingIcon = { DropDownIcon() },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MenuOption("不限", count = null, checked = selected == null) { expanded = false; onSelect(null) }
            options.forEach { (option, count) ->
                MenuOption(
                    text = label(option),
                    count = count,
                    checked = option == selected,
                    enabled = count > 0 || option == selected,
                ) { expanded = false; onSelect(option) }
                if (option == dividerAfter) HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

private val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

@Composable
private fun MenuOption(text: String, count: Int?, checked: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f))
                if (count != null) {
                    Spacer(Modifier.width(24.dp))
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.labelLarge.merge(TabularNumbers),
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                    )
                }
            }
        },
        onClick = onClick,
        enabled = enabled,
        leadingIcon = { if (checked) Icon(Icons.Filled.Check, contentDescription = null) else Box(Modifier.size(24.dp)) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagFilterSheet(
    tags: List<Pair<String, Int>>,
    selected: Set<String>,
    emptyHint: String,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("按标签筛选", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "显示带有任一所选标签的壁纸",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selected.isNotEmpty()) TextButton(onClick = onClear) { Text("清除") }
            }
            if (tags.isEmpty() && selected.isEmpty()) {
                Text(
                    emptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                FlowRow(
                    modifier = Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Keep selected tags visible even when other filters leave no item carrying them.
                    val shown = tags + (selected - tags.map { it.first }.toSet()).map { it to 0 }
                    shown.forEach { (tag, count) ->
                        FilterChip(
                            selected = tag in selected,
                            onClick = { onToggle(tag) },
                            label = { Text("$tag  $count") },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeywordDialog(initial: String, hint: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按关键词筛选") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.replace("\n", "") },
                placeholder = { Text(hint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onConfirm(text) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("确定") } },
        dismissButton = {
            if (initial.isNotBlank()) TextButton(onClick = { onConfirm("") }) { Text("清除") } else TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
