package com.yakamoz423.xiaowallpaper.ui.components

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.window.core.layout.WindowSizeClass

/** A phone-width window, which includes a small window on a tablet. */
@Composable
fun isCompactWidth(): Boolean =
    !currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

/** As many columns of at least [minSize] as fit, but never fewer than [MIN_COLUMNS], so phone-width windows still show a grid. */
class AdaptiveColumns(private val minSize: Dp) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> =
        cellSizes(availableSize, spacing, minSize.roundToPx(), spread = true).toList()

    override fun equals(other: Any?) = other is AdaptiveColumns && other.minSize == minSize

    override fun hashCode() = minSize.hashCode()
}

/**
 * [AdaptiveColumns] for staggered grids. Columns are exactly equal: each item goes to the shortest
 * column, and a pixel wider one makes taller cards, which would send the next items out of order.
 */
class AdaptiveStaggeredColumns(private val minSize: Dp) : StaggeredGridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): IntArray =
        cellSizes(availableSize, spacing, minSize.roundToPx(), spread = false)

    override fun equals(other: Any?) = other is AdaptiveStaggeredColumns && other.minSize == minSize

    override fun hashCode() = minSize.hashCode()
}

/** With [spread], the pixels left over go one each to the first columns; otherwise they stay unused. */
private fun cellSizes(availableSize: Int, spacing: Int, minSize: Int, spread: Boolean): IntArray {
    val count = maxOf((availableSize + spacing) / (minSize + spacing), MIN_COLUMNS)
    val cells = availableSize - spacing * (count - 1)
    return IntArray(count) { cells / count + if (spread && it < cells % count) 1 else 0 }
}

private const val MIN_COLUMNS = 2
