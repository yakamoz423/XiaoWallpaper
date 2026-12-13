package com.yakamoz423.xiaowallpaper.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider

/** Names an icon-only button on long press or hover, placed like the platform's View tooltips. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTooltip(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    var fromTouch by remember { mutableStateOf(true) }
    val positionProvider = remember(density, fromTouch) { PlatformTooltipPositionProvider(density, fromTouch) }
    // TooltipBox does not put its modifier on the outermost node, so parent alignment would be lost.
    Box(modifier) {
        TooltipBox(
            positionProvider = positionProvider,
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
            modifier = Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.firstOrNull()?.let { fromTouch = it.type != PointerType.Mouse }
                    }
                }
            },
            content = content,
        )
    }
}

/**
 * Mirrors the framework's TooltipPopup: centered on the anchor; above it when long-pressed so the
 * finger does not cover it, below it on hover, each flipping when out of room.
 */
private class PlatformTooltipPositionProvider(density: Density, private val fromTouch: Boolean) : PopupPositionProvider {
    private val offset = with(density) { (if (fromTouch) TOUCH_OFFSET else 0.dp).roundToPx() + MARGIN.roundToPx() }
    private val margin = with(density) { MARGIN.roundToPx() }

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceAtMost(windowSize.width - popupContentSize.width - margin)
            .coerceAtLeast(margin)
        val above = anchorBounds.top - offset - popupContentSize.height
        val below = anchorBounds.bottom + offset
        val y = if (fromTouch) {
            if (above >= 0) above else below
        } else {
            if (below + popupContentSize.height <= windowSize.height) below else above
        }
        return IntOffset(x, y)
    }

    private companion object {
        /** The framework's tooltip_y_offset_touch. */
        val TOUCH_OFFSET = 16.dp

        /** The framework's tooltip_margin, which pads the tooltip inside its window. */
        val MARGIN = 8.dp
    }
}
