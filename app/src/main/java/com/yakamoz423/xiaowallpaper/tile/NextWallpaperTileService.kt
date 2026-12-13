package com.yakamoz423.xiaowallpaper.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.yakamoz423.xiaowallpaper.R
import com.yakamoz423.xiaowallpaper.XiaoApp
import com.yakamoz423.xiaowallpaper.wallpaper.LiveWallpaper
import kotlinx.coroutines.launch

class NextWallpaperTileService : TileService() {
    private val container get() = (application as XiaoApp).container

    override fun onStartListening() {
        qsTile?.apply {
            // Tiles added before a rename keep the old label until it is set here.
            label = getString(R.string.tile_next)
            state = if (LiveWallpaper.isActive(this@NextWallpaperTileService)) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
            updateTile()
        }
    }

    override fun onClick() {
        container.appScope.launch { container.rotation.next() }
    }
}
