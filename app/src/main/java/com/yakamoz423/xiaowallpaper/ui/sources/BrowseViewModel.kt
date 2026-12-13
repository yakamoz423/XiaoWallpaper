package com.yakamoz423.xiaowallpaper.ui.sources

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakamoz423.xiaowallpaper.data.db.RemoteMetaEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.db.isLocal
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.filter.FacetCounts
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.filter.countFacets
import com.yakamoz423.xiaowallpaper.data.filter.filterFacts
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.repo.RemoteMetaRepository
import com.yakamoz423.xiaowallpaper.data.repo.SourceRepository
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.data.settings.autoUpdateLabel
import com.yakamoz423.xiaowallpaper.data.source.RemoteItem
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
import com.yakamoz423.xiaowallpaper.media.canSaveToGallery
import com.yakamoz423.xiaowallpaper.media.toGallerySaveRequest

data class BrowseUiState(
    /** Loaded items that pass the filter. */
    val items: List<RemoteItem> = emptyList(),
    val loadedCount: Int = 0,
    val filter: MediaFilter = MediaFilter(),
    val counts: FacetCounts = FacetCounts(),
    val metas: Map<String, RemoteMetaEntity> = emptyMap(),
    /** Items whose details (size, tags) are still being fetched. */
    val detailsPending: Int = 0,
    val autoUpdateHours: Int = 6,
    val nextPage: Int? = 0,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
)

private data class PageState(
    val items: List<RemoteItem> = emptyList(),
    val nextPage: Int? = 0,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
)

class BrowseViewModel(
    private val sourceId: Long,
    private val sources: SourceRepository,
    private val library: LibraryRepository,
    private val remoteMeta: RemoteMetaRepository,
    private val downloads: DownloadScheduler,
    settings: SettingsRepository,
) : ViewModel() {
    val source: StateFlow<SourceEntity?> =
        sources.observe(sourceId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Library items by source key: which items are added, and how their downloads are doing. */
    val libraryItems: StateFlow<Map<String, WallpaperEntity>> = library.wallpapers.map { all -> all.associateBy { it.sourceKey } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val biliLoggedIn: StateFlow<Boolean?> = settings.biliCookie.map { !it.isNullOrBlank() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val page = MutableStateFlow(PageState())
    /** Mirrors the source's saved filter, so rapid edits never race the database. */
    private val filter = MutableStateFlow(MediaFilter())
    private val metas = MutableStateFlow<Map<String, RemoteMetaEntity>>(emptyMap())
    private val pending = MutableStateFlow(0)
    private val autoUpdateHours = settings.settings.map { it.autoUpdateHours }

    /** Every album of a gallery source; loaded items alone would miss most of them. */
    private val albums = MutableStateFlow<List<Pair<String, Int>>>(emptyList())

    val state: StateFlow<BrowseUiState> = combine(
        combine(page, albums, ::Pair), filter, metas, pending, autoUpdateHours,
    ) { (p, allAlbums), f, m, pend, hours ->
        BrowseUiState(
            items = p.items.filter { f.matches(it.filterFacts(m[it.key])) },
            loadedCount = p.items.size,
            filter = f,
            counts = f.countFacets(p.items) { it.filterFacts(m[it.key]) }
                .let { if (allAlbums.isEmpty()) it else it.copy(albums = allAlbums) },
            metas = m,
            detailsPending = pend,
            autoUpdateHours = hours,
            nextPage = p.nextPage,
            loading = p.loading,
            refreshing = p.refreshing,
            error = p.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    /** Selected item keys, or null when not in selection mode. */
    private val _selection = MutableStateFlow<Set<String>?>(null)
    val selection = _selection.asStateFlow()
    private var loadJob: Job? = null
    private val detailQueue = Channel<List<RemoteItem>>(Channel.UNLIMITED)

    init {
        viewModelScope.launch { for (batch in detailQueue) fetchDetails(batch) }
        // The first page may depend on the saved filter (the gallery's album).
        viewModelScope.launch {
            filter.value = MediaFilter.fromJson(sources.get(sourceId)?.filterJson.orEmpty())
            loadMore()
        }
    }

    fun setFilter(value: MediaFilter) {
        val albumChanged = value.album != filter.value.album
        filter.value = value
        viewModelScope.launch { sources.setFilter(sourceId, value) }
        // The gallery queries one album at a time.
        if (albumChanged) refresh()
    }

    fun refresh() {
        loadJob?.cancel()
        page.update { it.copy(refreshing = true, error = null) }
        loadJob = viewModelScope.launch { load(pageIndex = 0, replace = true) }
    }

    fun loadMore() {
        val next = page.value.nextPage ?: return
        if (loadJob?.isActive == true) return
        page.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch { load(next, replace = next == 0) }
    }

    private suspend fun load(pageIndex: Int, replace: Boolean) {
        val src = sources.get(sourceId) ?: return
        if (src.type == SourceType.GALLERY && pageIndex == 0) albums.value = runCatching { sources.galleryAlbums() }.getOrDefault(emptyList())
        runCatching { sources.clientFor(src.type).load(src, pageIndex, filter.value) }
            .onSuccess { result ->
                page.update { s ->
                    val base = if (replace) emptyList() else s.items
                    val seen = base.mapTo(HashSet()) { it.key }
                    s.copy(
                        items = base + result.items.filter { seen.add(it.key) },
                        nextPage = result.nextPage,
                        loading = false,
                        refreshing = false,
                    )
                }
                detailQueue.send(result.items)
            }
            .onFailure { e ->
                page.update { it.copy(loading = false, refreshing = false, error = e.message ?: "加载失败") }
            }
    }

    private suspend fun fetchDetails(items: List<RemoteItem>) {
        val wanted = items.filter { remoteMeta.hasDetails(it.sourceType) && it.key !in metas.value }
        if (wanted.isEmpty()) return
        val cached = remoteMeta.cached(wanted.map { it.key })
        metas.update { it + cached }
        val missing = wanted.filter { it.key !in cached }
        pending.update { it + missing.size }
        var failures = 0
        for ((i, item) in missing.withIndex()) {
            try {
                remoteMeta.get(item.key, item.sourceType)?.let { meta -> metas.update { it + (item.key to meta) } }
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "details for ${item.key} failed", e)
                failures++
            }
            pending.update { it - 1 }
            // Likely rate limited; leave the rest of this page for the next visit.
            if (failures >= MAX_CONSECUTIVE_FAILURES) {
                pending.update { it - (missing.size - i - 1) }
                break
            }
        }
    }

    fun add(item: RemoteItem) = viewModelScope.launch {
        _messages.send(if (library.add(item, sourceId)) "已加入资料库" + if (item.isLocal) "" else "，开始下载" else "资料库里已经有了")
    }

    fun remove(item: RemoteItem) = viewModelScope.launch {
        val saved = libraryItems.value[item.key] ?: return@launch
        library.delete(saved.id)
        _messages.send("已从资料库移除「${item.title}」")
    }

    fun addCover(item: RemoteItem) = viewModelScope.launch {
        val cover = item.asCoverImage() ?: return@launch
        _messages.send(if (library.add(cover, sourceId)) "封面已加入资料库" else "资料库里已经有了")
    }

    fun startSelection(first: RemoteItem? = null) {
        _selection.value = setOfNotNull(first?.key)
    }

    fun endSelection() {
        _selection.value = null
    }

    fun toggleSelected(item: RemoteItem) = _selection.update { s ->
        s?.let { if (item.key in it) it - item.key else it + item.key }
    }

    /** Selects every shown item, or clears if they already are. */
    fun toggleSelectAll() {
        val shown = state.value.items.mapTo(HashSet()) { it.key }
        _selection.update { s -> if (s != null && s.containsAll(shown)) emptySet() else shown }
    }

    fun addSelected() = viewModelScope.launch {
        val keys = _selection.value.orEmpty()
        val items = page.value.items.filter { it.key in keys }
        endSelection()
        val count = library.addAll(items, sourceId)
        val downloading = if (items.any { !it.isLocal }) "，开始下载" else ""
        _messages.send(if (count > 0) "已加入 $count 项$downloading" else "已全部在资料库中")
    }

    fun saveSelectedToGallery() = viewModelScope.launch {
        val keys = _selection.value.orEmpty()
        val items = page.value.items.filter { it.key in keys && it.sourceType.canSaveToGallery }
        endSelection()
        saveToGallery(items)
    }

    fun saveToGallery(item: RemoteItem) = viewModelScope.launch { saveToGallery(listOf(item)) }

    fun notify(message: String) {
        _messages.trySend(message)
    }

    private suspend fun saveToGallery(items: List<RemoteItem>) {
        if (items.isEmpty()) return _messages.send("本机文件无需保存")
        val saved = libraryItems.value
        val metas = state.value.metas
        downloads.saveToGallery(items.map { it.toGallerySaveRequest(saved[it.key], it.publishedAtWith(metas[it.key])) })
        _messages.send(if (items.size == 1) "正在保存到相册" else "正在保存 ${items.size} 项到相册")
    }

    /** Starts auto-update with the current filter, or switches a running one over to it. */
    fun enableAutoUpdate() = viewModelScope.launch {
        val wasOn = source.value?.autoAdd == true
        val rule = filter.value
        sources.enableAutoAdd(sourceId, rule)
        downloads.runAutoAddNow()
        val ruleText = rule.summary().ifEmpty { null }?.let { "符合「$it」的" }.orEmpty()
        _messages.send(
            if (wasOn) {
                "自动更新已改用当前筛选，${ruleText}新内容会自动加入资料库"
            } else {
                "已启用自动更新：${autoUpdateLabel(autoUpdateHours.first())}检查一次，${ruleText}新内容会自动加入资料库"
            }
        )
    }

    fun disableAutoUpdate() = viewModelScope.launch {
        sources.disableAutoAdd(sourceId)
        _messages.send("已关闭自动更新")
    }

    private val RemoteItem.isLocal get() = sourceType.isLocal

    private companion object {
        const val TAG = "BrowseViewModel"
        const val MAX_CONSECUTIVE_FAILURES = 3
    }
}
