package com.yakamoz423.xiaowallpaper.tile

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class KeepScreenOnTileService : TileService() {
    private var listening: Job? = null

    override fun onStartListening() {
        listening = KeepScreenOnService.running
            .onEach { on ->
                qsTile?.apply {
                    state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    updateTile()
                }
            }
            .launchIn(CoroutineScope(Dispatchers.Main.immediate))
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onClick() {
        when {
            KeepScreenOnService.running.value -> KeepScreenOnService.stop(this)
            Settings.canDrawOverlays(this) -> KeepScreenOnService.start(this)
            else -> requestOverlayPermission()
        }
    }

    private fun requestOverlayPermission() {
        Toast.makeText(this, "保持亮屏需要权限：请在列表中找到「小壁纸」并允许显示在其他应用上层，然后再点一次快捷开关", Toast.LENGTH_LONG).show()
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
