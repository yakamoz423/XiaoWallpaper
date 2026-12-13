package com.yakamoz423.xiaowallpaper.ui.sources

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakamoz423.xiaowallpaper.data.db.SourceEntity
import com.yakamoz423.xiaowallpaper.data.db.SourceNames
import com.yakamoz423.xiaowallpaper.data.db.SourceType
import com.yakamoz423.xiaowallpaper.data.filter.MediaFilter
import com.yakamoz423.xiaowallpaper.data.repo.SourceRepository
import com.yakamoz423.xiaowallpaper.data.source.BiliUser
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UserSearchState(
    val loading: Boolean = false,
    val results: List<BiliUser> = emptyList(),
    val error: String? = null,
)

class SourcesViewModel(
    private val repo: SourceRepository,
    private val downloads: DownloadScheduler,
) : ViewModel() {
    val sources: StateFlow<List<SourceEntity>?> =
        repo.sources.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _userSearch = MutableStateFlow(UserSearchState())
    val userSearch = _userSearch.asStateFlow()
    private var searchJob: Job? = null

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setAutoAdd(source: SourceEntity, enabled: Boolean) = viewModelScope.launch {
        if (enabled) {
            repo.enableAutoAdd(source.id, MediaFilter.fromJson(source.filterJson))
            downloads.runAutoAddNow()
            _messages.send("已为「${source.name}」启用自动更新，之后发布的新内容会自动加入资料库")
        } else {
            repo.disableAutoAdd(source.id)
        }
    }

    fun delete(source: SourceEntity) = viewModelScope.launch {
        repo.delete(source.id)
        _messages.send("已移除「${source.name}」")
    }

    fun searchUser(input: String) {
        if (input.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _userSearch.value = UserSearchState(loading = true)
            _userSearch.value = runCatching { repo.bilibili.resolveUser(input) }.fold(
                onSuccess = { UserSearchState(results = it, error = if (it.isEmpty()) "没有找到该 UP 主" else null) },
                onFailure = { UserSearchState(error = it.message ?: "搜索失败") },
            )
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _userSearch.update { UserSearchState() }
    }

    fun addBilibili(user: BiliUser) = add(SourceType.BILIBILI_UP, user.name, user.mid, user.face)

    fun addWallhaven(keyword: String) = add(SourceType.WALLHAVEN, SourceNames.wallhaven(keyword), keyword.trim())

    fun addBing(market: String) = add(SourceType.BING, SourceNames.bing(market), market)

    fun addGallery() = add(SourceType.GALLERY, SourceNames.GALLERY, "")

    fun addFolder(tree: Uri) = viewModelScope.launch {
        val message = runCatching { repo.addFolder(tree) }.fold(
            onSuccess = { name -> if (name != null) "已添加「$name」" else "这个文件夹已经在列表里了" },
            onFailure = { "无法访问这个文件夹：${it.message}" },
        )
        _messages.send(message)
    }

    private fun add(type: SourceType, name: String, param: String, avatar: String? = null) = viewModelScope.launch {
        val added = repo.add(type, name, param, avatar)
        _messages.send(if (added) "已添加「$name」" else "「$name」已经在列表里了")
    }
}
