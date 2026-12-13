package com.yakamoz423.xiaowallpaper.rotation

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Whether the default display is currently landscape. Follows display rotation even while the
 * wallpaper is covered by an app, which wallpaper surface sizes do not.
 */
fun Context.screenLandscape(scope: CoroutineScope): StateFlow<Boolean> {
    val displays = getSystemService(DisplayManager::class.java)

    fun read(): Boolean {
        val display = displays.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val naturalLandscape = display.mode.physicalWidth > display.mode.physicalHeight
        val rotated = display.rotation == Surface.ROTATION_90 || display.rotation == Surface.ROTATION_270
        return naturalLandscape != rotated
    }

    return callbackFlow {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) trySend(read())
            }

            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        send(read())
        awaitClose { displays.unregisterDisplayListener(listener) }
    }.stateIn(scope, SharingStarted.Eagerly, read())
}
