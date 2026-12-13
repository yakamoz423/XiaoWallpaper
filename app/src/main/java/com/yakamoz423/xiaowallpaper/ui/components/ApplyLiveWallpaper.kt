package com.yakamoz423.xiaowallpaper.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yakamoz423.xiaowallpaper.wallpaper.LiveWallpaper
import com.yakamoz423.xiaowallpaper.wallpaper.XiaomiCompat

class LiveWallpaperState internal constructor(
    val isActive: Boolean,
    val apply: () -> Unit,
)

/**
 * Tracks whether our live wallpaper is active and applies it, guiding the user through the
 * HyperOS-only permission when the system picker would otherwise refuse.
 */
@Composable
fun rememberLiveWallpaperState(): LiveWallpaperState {
    val context = LocalContext.current
    var active by rememberSaveable { mutableStateOf(LiveWallpaper.isActive(context)) }
    var showPermissionHelp by rememberSaveable { mutableStateOf(false) }
    var awaitingPicker by rememberSaveable { mutableStateOf(false) }
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }

    fun apply() {
        if (XiaomiCompat.liveWallpaperAllowed(context) == false) {
            showPermissionHelp = true
            return
        }
        awaitingPicker = true
        LiveWallpaper.requestApply(context)
    }

    LifecycleResumeEffect(Unit) {
        active = LiveWallpaper.isActive(context)
        when {
            awaitingPermission -> {
                awaitingPermission = false
                if (XiaomiCompat.liveWallpaperAllowed(context) == true) apply()
            }
            awaitingPicker -> {
                awaitingPicker = false
                // An unknown permission state that still bounced back is almost certainly the same block.
                if (!active && XiaomiCompat.isXiaomi && XiaomiCompat.liveWallpaperAllowed(context) != true) {
                    showPermissionHelp = true
                }
            }
        }
        onPauseOrDispose { }
    }

    if (showPermissionHelp) {
        AlertDialog(
            onDismissRequest = { showPermissionHelp = false },
            title = { Text("需要允许「动态壁纸服务」") },
            text = {
                Text("小米 HyperOS 要求在「应用权限 → 其他权限」中允许「动态壁纸服务」，小壁纸才能被设为动态壁纸。授权后返回即可继续设置。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionHelp = false
                    awaitingPermission = true
                    XiaomiCompat.openPermissionEditor(context)
                }) { Text("去授权") }
            },
            dismissButton = { TextButton(onClick = { showPermissionHelp = false }) { Text("取消") } },
        )
    }

    return LiveWallpaperState(active, ::apply)
}
