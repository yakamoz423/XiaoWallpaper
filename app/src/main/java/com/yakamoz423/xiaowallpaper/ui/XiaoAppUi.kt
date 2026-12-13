package com.yakamoz423.xiaowallpaper.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.yakamoz423.xiaowallpaper.ui.library.LibraryScreen
import com.yakamoz423.xiaowallpaper.ui.components.FullscreenContents
import com.yakamoz423.xiaowallpaper.ui.components.FullscreenHost
import com.yakamoz423.xiaowallpaper.ui.components.LocalFullscreenHost
import com.yakamoz423.xiaowallpaper.ui.settings.SettingsScreen
import com.yakamoz423.xiaowallpaper.ui.sources.BrowseScreen
import com.yakamoz423.xiaowallpaper.ui.sources.SourcesScreen
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
data object LibraryKey : NavKey

@Serializable
data object SourcesKey : NavKey

@Serializable
data object SettingsKey : NavKey

@Serializable
data class BrowseKey(val sourceId: Long) : NavKey

private enum class Tab(val key: NavKey, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Library(LibraryKey, "资料库", Icons.Outlined.Collections, Icons.Filled.Collections),
    Sources(SourcesKey, "壁纸源", Icons.Outlined.Explore, Icons.Filled.Explore),
    Settings(SettingsKey, "设置", Icons.Outlined.Settings, Icons.Filled.Settings),
}

/** Hosts the navigation scaffold; fullscreen content is layered above it as its own entries. */
@Serializable
private data object MainKey : NavKey

@Serializable
private data class FullscreenKey(val id: String) : NavKey

@Composable
fun XiaoAppUi() {
    val backStack = rememberNavBackStack(MainKey)
    val contents = viewModel<FullscreenContents>()
    val fullscreen = remember(backStack, contents) {
        FullscreenHost { content ->
            val id = UUID.randomUUID().toString()
            contents.byId[id] = content
            backStack.add(FullscreenKey(id))
        }
    }
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<MainKey> {
                CompositionLocalProvider(LocalFullscreenHost provides fullscreen) { MainScaffold() }
            }
            entry<FullscreenKey> { key ->
                val content = contents.byId[key.id]
                // Contents are lost with the process; a restored entry has nothing to show.
                if (content == null) LaunchedEffect(key) { backStack.remove(key) } else content { backStack.remove(key) }
                // Kept until the exit animation ends, and across configuration changes.
                DisposableEffect(key) { onDispose { if (key !in backStack) contents.byId.remove(key.id) } }
            }
        },
    )
}

@Composable
private fun MainScaffold() {
    val backStack = rememberNavBackStack(LibraryKey)
    val root = backStack.firstOrNull()

    fun selectTab(tab: Tab) {
        if (backStack.size == 1 && root == tab.key) return
        backStack.add(tab.key)
        while (backStack.size > 1) backStack.removeAt(0)
    }

    NavigationSuiteScaffold(
        layoutType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2()),
        navigationSuiteItems = {
            Tab.entries.forEach { tab ->
                val selected = root == tab.key
                item(
                    selected = selected,
                    onClick = { selectTab(tab) },
                    icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                    label = { Text(tab.label) },
                )
            }
        },
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                entry<LibraryKey> {
                    LibraryScreen(onGoSources = { selectTab(Tab.Sources) })
                }
                entry<SourcesKey> {
                    SourcesScreen(onOpen = { backStack.add(BrowseKey(it)) })
                }
                entry<SettingsKey> {
                    SettingsScreen()
                }
                entry<BrowseKey> { key ->
                    BrowseScreen(sourceId = key.sourceId, onBack = { backStack.removeLastOrNull() }, onGoSettings = { selectTab(Tab.Settings) })
                }
            },
        )
    }
}
