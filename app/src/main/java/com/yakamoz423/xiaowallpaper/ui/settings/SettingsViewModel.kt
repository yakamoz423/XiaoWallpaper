package com.yakamoz423.xiaowallpaper.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.settings.AppSettings
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import com.yakamoz423.xiaowallpaper.data.source.BilibiliClient
import com.yakamoz423.xiaowallpaper.data.source.QrPollResult
import com.yakamoz423.xiaowallpaper.work.DownloadScheduler
import com.yakamoz423.xiaowallpaper.work.LoopVariantProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface LoginState {
    data object Idle : LoginState
    data object Loading : LoginState
    data class Qr(val url: String, val scanned: Boolean) : LoginState
    data class Error(val message: String) : LoginState
}

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val bilibili: BilibiliClient,
    library: LibraryRepository,
    downloads: DownloadScheduler,
) : ViewModel() {
    val loopVariantProgress: StateFlow<LoopVariantProgress?> =
        downloads.loopVariantProgress.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val state: StateFlow<AppSettings?> = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val biliUser: StateFlow<String?> = settings.biliUserName.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val biliCookie: StateFlow<String?> = settings.biliCookie.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val storageBytes: StateFlow<Long> = library.totalSize.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login = _login.asStateFlow()
    private var loginJob: Job? = null

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { settings.update(transform) }

    fun startQrLogin() {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            _login.value = LoginState.Loading
            try {
                val (url, key) = bilibili.qrGenerate()
                _login.value = LoginState.Qr(url, scanned = false)
                // The QR code is valid for 180 seconds.
                repeat(90) {
                    delay(2_000)
                    when (val result = bilibili.qrPoll(key)) {
                        QrPollResult.Waiting -> Unit
                        QrPollResult.Scanned -> _login.value = LoginState.Qr(url, scanned = true)
                        QrPollResult.Expired -> {
                            _login.value = LoginState.Error("二维码已过期，请重新获取")
                            return@launch
                        }
                        is QrPollResult.Success -> {
                            saveLogin(result.cookie)
                            return@launch
                        }
                    }
                }
                _login.value = LoginState.Error("二维码已过期，请重新获取")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _login.value = LoginState.Error(e.message ?: "登录失败")
            }
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        _login.value = LoginState.Idle
    }

    fun loginWithCookie(cookie: String) = viewModelScope.launch {
        val normalized = cookie.trim().removePrefix("Cookie:").trim()
        if (normalized.isEmpty()) return@launch
        val value = if (normalized.contains('=')) normalized else "SESSDATA=$normalized"
        try {
            saveLogin(value)
        } catch (e: Exception) {
            _messages.send(e.message ?: "验证失败")
        }
    }

    fun logout() = viewModelScope.launch {
        settings.setBiliLogin(null, null)
        _messages.send("已退出 B 站登录")
    }

    private suspend fun saveLogin(cookie: String) {
        val name = bilibili.verifyLogin(cookie)
        if (name == null) {
            _login.value = LoginState.Error("登录无效")
            _messages.send("Cookie 无效或已过期")
            return
        }
        settings.setBiliLogin(cookie, name.ifEmpty { "B站用户" })
        _login.value = LoginState.Idle
        _messages.send("登录成功：$name")
    }
}
