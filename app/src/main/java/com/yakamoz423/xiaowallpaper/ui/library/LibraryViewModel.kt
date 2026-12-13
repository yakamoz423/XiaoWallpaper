package com.yakamoz423.xiaowallpaper.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.isLocal
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.db.label
import com.yakamoz423.xiaowallpaper.data.filter.FacetCounts
import com.yakamoz423.xiaowallpaper.data.filter.FilterFacts
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.filter.Origin
import com.yakamoz423.xiaowallpaper.data.filter.countFacets
import com.yakamoz423.xiaowallpaper.data.filter.filterFacts
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.repo.SourceRepository
import com.yakamoz423.xiaowallpaper.data.settings.LibrarySort
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.media.toGallerySaveRequest
import androidx.work.WorkInfo
import com.yakamoz423.xiaowallpaper.work.AutoAddWorker
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import com.yakamoz423.xiaowallpaper.rotation.RotationController
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The source title, except that gallery and folder items name their album or folder. */
fun LibraryUiState.authorOf(item: WallpaperEntity): String =
    if (item.sourceType.isLocal) item.author else origins[item.id]?.label ?: item.author

/** The shown items from one source, when the library is grouped by source. */
data class LibraryGroup(val origin: Origin, val source: SourceEntity?, val items: List<WallpaperEntity>)

data class LibraryUiState(
    /** Items that pass the filter, in display order. */
    val items: List<WallpaperEntity> = emptyList(),
    /** Null unless grouped by source. */
    val groups: List<LibraryGroup>? = null,
    val all: List<WallpaperEntity> = emptyList(),
    val filter: MediaFilter = MediaFilter(),
    val counts: FacetCounts = FacetCounts(),
    val current: WallpaperEntity? = null,
    val playlistSize: Int = 0,
    /** Landscape and portrait playlist sizes when the rotation follows the screen orientation. */
    val adaptiveSizes: Pair<Int, Int>? = null,
    /** By item id. */
    val origins: Map<Long, Origin> = emptyMap(),
    val scaleMode: ScaleMode = ScaleMode.CROP,
    val sort: LibrarySort = LibrarySort.ADDED,
    val groupBySource: Boolean = false,
    val loaded: Boolean = false,
)

class LibraryViewModel(
    private val library: LibraryRepository,
    private val rotation: RotationController,
    private val settings: SettingsRepository,
    private val downloads: DownloadScheduler,
    private val sources: SourceRepository,
) : ViewModel() {
    private val filter = MutableStateFlow(MediaFilter())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _checkingSources = MutableStateFlow(false)
    /** A check of the auto-updating sources, started by [checkSources], is under way. */
    val checkingSources: StateFlow<Boolean> = _checkingSources.asStateFlow()

    fun checkSources() {
        if (_checkingSources.value) return
        viewModelScope.launch {
            if (sources.sources.first().none { it.autoAdd }) {
                _messages.send("还没有开启自动更新的壁纸源，可在壁纸源中开启")
                return@launch
            }
            _checkingSources.value = true
            try {
                val info = downloads.workInfo(downloads.runAutoAddNow(manual = true)).first { it?.state?.isFinished == true }!!
                // Cancelled when another check replaced it.
                if (info.state != WorkInfo.State.SUCCEEDED) return@launch
                val added = info.outputData.getInt(AutoAddWorker.KEY_ADDED, 0)
                val failed = info.outputData.getInt(AutoAddWorker.KEY_FAILED, 0)
                _messages.send(
                    when {
                        failed > 0 && added > 0 -> "已加入 $added 项新壁纸，$failed 个源检查失败"
                        failed > 0 -> "$failed 个源检查失败，请稍后重试"
                        added > 0 -> "已加入 $added 项新壁纸"
                        else -> "没有新的壁纸"
                    },
                )
            } finally {
                _checkingSources.value = false
            }
        }
    }

    private class Arranged(
        val sort: LibrarySort,
        val grouped: Boolean,
        val all: List<WallpaperEntity>,
        /** Parallel to [all]. */
        val facts: List<FilterFacts>,
        val sources: List<SourceEntity>,
    )

    private val arranged = combine(
        library.wallpapers, settings.librarySort, settings.libraryGroupBySource, sources.sources,
    ) { all, sort, grouped, sourceList ->
        val sorted = when (sort) {
            LibrarySort.ADDED -> all
            // Undated items last; the stable sort keeps them, and ties, in added order.
            LibrarySort.PUBLISHED -> all.sortedByDescending { it.publishedAt }
        }
        val byId = sourceList.associateBy { it.id }
        Arranged(sort, grouped, sorted, sorted.map { it.filterFacts(it.origin(byId)) }, sourceList)
    }

    val state: StateFlow<LibraryUiState> = combine(
        arranged, filter, rotation.current, combine(rotation.playlist, rotation.adaptiveSizes, ::Pair), settings.settings.map { it.scaleMode },
    ) { a, f, current, (playlist, adaptiveSizes), scaleMode ->
        val shown = a.all.indices.filter { f.matches(a.facts[it]) }
        val groups = if (a.grouped) groupBySource(a, shown) else null
        LibraryUiState(
            sort = a.sort,
            items = groups?.flatMap { it.items } ?: shown.map(a.all::get),
            groups = groups,
            all = a.all,
            filter = f,
            counts = f.countFacets(a.facts) { it },
            current = current,
            playlistSize = playlist.size,
            adaptiveSizes = adaptiveSizes,
            origins = a.all.indices.associate { a.all[it].id to a.facts[it].origin!! },
            scaleMode = scaleMode,
            groupBySource = a.grouped,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    /** Groups in the order of the sources page; items whose source is gone come last. */
    private fun groupBySource(a: Arranged, shown: List<Int>): List<LibraryGroup> {
        val order = a.sources.withIndex().associate { (i, s) -> s.id to i }
        return shown.groupBy { a.facts[it].origin!! }
            .map { (origin, indices) -> LibraryGroup(origin, a.sources.find { it.id == origin.sourceId }, indices.map(a.all::get)) }
            .sortedWith(compareBy<LibraryGroup> { it.origin.sourceId?.let(order::get) ?: Int.MAX_VALUE }.thenBy { it.origin.label })
    }

    private fun WallpaperEntity.origin(sources: Map<Long, SourceEntity>): Origin {
        val source = sourceId?.let(sources::get)
        if (source != null) return Origin(source.id, source.name)
        return Origin(
            sourceId = null,
            label = when (sourceType) {
                SourceType.BILIBILI_UP -> author.ifBlank { sourceType.label }
                else -> sourceType.label
            },
        )
    }

    /** Tags used anywhere in the library, most used first, for quick picking. */
    val tagSuggestions: StateFlow<List<String>> = library.wallpapers.map { all ->
        all.flatMap { it.tags }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }
            .map { it.key }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Selected item ids, or null when not in selection mode. */
    private val _selection = MutableStateFlow<Set<Long>?>(null)
    val selection = _selection.asStateFlow()

    fun setSort(sort: LibrarySort) = viewModelScope.launch { settings.setLibrarySort(sort) }

    fun setGroupBySource(enabled: Boolean) = viewModelScope.launch { settings.setLibraryGroupBySource(enabled) }

    fun setFilter(value: MediaFilter) {
        filter.value = value
    }

    fun startSelection(first: WallpaperEntity? = null) {
        _selection.value = setOfNotNull(first?.id)
    }

    fun endSelection() {
        _selection.value = null
    }

    fun toggleSelected(item: WallpaperEntity) = _selection.update { s ->
        s?.let { if (item.id in it) it - item.id else it + item.id }
    }

    /** Selects every item the filter shows, or clears if they already are. */
    fun toggleSelectAll() {
        val visible = state.value.items.mapTo(HashSet()) { it.id }
        _selection.update { s -> if (s != null && s.containsAll(visible)) emptySet() else visible }
    }

    fun setSelectedInRotation(inRotation: Boolean) = viewModelScope.launch {
        val ids = _selection.value.orEmpty()
        if (ids.isEmpty()) return@launch
        library.setInRotation(ids, inRotation)
        endSelection()
        _messages.send(if (inRotation) "已将 ${ids.size} 项加入轮播" else "已将 ${ids.size} 项排除出轮播")
    }

    fun deleteSelected() = viewModelScope.launch {
        val ids = _selection.value.orEmpty()
        if (ids.isEmpty()) return@launch
        endSelection()
        library.delete(ids)
        _messages.send("已删除 ${ids.size} 项")
    }

    fun saveSelectedToGallery() = viewModelScope.launch {
        val ids = _selection.value.orEmpty()
        val items = state.value.all.filter { it.id in ids && it.sourceType.canSaveToGallery }
        endSelection()
        downloads.saveToGallery(items.map { it.toGallerySaveRequest() })
        _messages.send(if (items.isEmpty()) "所选都是本机文件，无需保存" else "正在保存 ${items.size} 项到相册")
    }

    fun saveToGallery(item: WallpaperEntity) = viewModelScope.launch {
        downloads.saveToGallery(listOf(item.toGallerySaveRequest()))
        _messages.send("正在保存到相册")
    }

    fun next() = viewModelScope.launch { rotation.next() }

    fun setCurrent(item: WallpaperEntity) = viewModelScope.launch {
        rotation.setCurrent(item.id)
        _messages.send("已设置为当前壁纸")
    }

    fun toggleRotation(item: WallpaperEntity) = viewModelScope.launch {
        library.setInRotation(item.id, !item.inRotation)
        _messages.send(if (item.inRotation) "已将「${item.title}」排除出轮播" else "已将「${item.title}」加入轮播")
    }

    fun notify(message: String) {
        _messages.trySend(message)
    }

    fun retry(item: WallpaperEntity) = viewModelScope.launch {
        if (!library.retry(item.id)) _messages.send("仍无法访问「${item.title}」，请在壁纸源中重新授予相册权限或重新添加文件夹")
    }

    fun verifyReferences() = viewModelScope.launch { library.verifyReferences() }

    fun addTag(item: WallpaperEntity, tag: String) = editTags(item.id) { it + tag }

    fun removeTag(item: WallpaperEntity, tag: String) = editTags(item.id) { it - tag }

    private fun editTags(id: Long, edit: (List<String>) -> List<String>) = viewModelScope.launch {
        val tags = state.value.all.find { it.id == id }?.tags ?: return@launch
        library.setTags(id, edit(tags))
    }

    fun delete(item: WallpaperEntity) = viewModelScope.launch {
        library.delete(item.id)
        _messages.send("已删除「${item.title}」")
    }
}
