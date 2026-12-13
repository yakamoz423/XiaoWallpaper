package com.yakamoz423.xiaowallpaper.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel

typealias FullscreenContent = @Composable (close: () -> Unit) -> Unit

/**
 * Shows content above the whole app, navigation included, as its own back-stack entry, so Back
 * and its predictive animation behave as on any page. The content may use the opening screen's
 * view models: that screen stays on the back stack underneath.
 */
fun interface FullscreenHost {
    fun open(content: FullscreenContent)
}

val LocalFullscreenHost = staticCompositionLocalOf<FullscreenHost> { error("No FullscreenHost provided") }

/** Open [FullscreenContent]s by entry id; they survive configuration changes but not process death. */
class FullscreenContents : ViewModel() {
    val byId = mutableStateMapOf<String, FullscreenContent>()
}

/** Light system bar icons over fullscreen media's black backdrop. */
@Composable
fun DarkSystemBarsEffect() {
    val window = LocalActivity.current?.window
    val view = LocalView.current
    DisposableEffect(window, view) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = bars?.isAppearanceLightStatusBars
        val lightNavigation = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            lightStatus?.let { bars.isAppearanceLightStatusBars = it }
            lightNavigation?.let { bars.isAppearanceLightNavigationBars = it }
        }
    }
}
