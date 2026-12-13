package com.yakamoz423.xiaowallpaper.rotation

import com.yakamoz423.xiaowallpaper.data.db.PictureShape
import com.yakamoz423.xiaowallpaper.data.db.WallpaperEntity
import com.yakamoz423.xiaowallpaper.data.db.shape
import com.yakamoz423.xiaowallpaper.data.repo.LibraryRepository
import com.yakamoz423.xiaowallpaper.data.settings.OrientationFilter
import com.yakamoz423.xiaowallpaper.data.settings.RotationOrder
import com.yakamoz423.xiaowallpaper.data.settings.RotationState
import com.yakamoz423.xiaowallpaper.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide source of truth for which wallpaper is shown. Every wallpaper engine (home, lock,
 * preview) renders [current]; the timer only runs while at least one engine is attached.
 *
 * With [OrientationFilter.ADAPTIVE] each screen orientation keeps its own current wallpaper, so
 * rotating back and forth returns to the same picture.
 */
class RotationController(
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val screenLandscape: StateFlow<Boolean>,
) {
    private val attachedEngines = MutableStateFlow(0)
    private val mutex = Mutex()
    private val recent = ArrayDeque<Long>()

    private val filter = settings.settings.map { it.orientationFilter }.distinctUntilChanged()
    private val order = settings.settings.map { it.rotationOrder }.distinctUntilChanged()

    /** The orientation wallpapers must match, or null when any will do. */
    private val wanted = combine(filter, screenLandscape) { f, landscape -> f.wanted(landscape) }
        .distinctUntilChanged()

    val playlist: StateFlow<List<WallpaperEntity>> =
        combine(library.ready, wanted, order) { ready, w, o -> ready.playlist(w, o) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** With [OrientationFilter.ADAPTIVE], the playlist sizes for landscape and portrait screens; squares count in both. */
    val adaptiveSizes: StateFlow<Pair<Int, Int>?> =
        combine(library.ready, filter) { ready, f ->
            if (f != OrientationFilter.ADAPTIVE) return@combine null
            ready.playlist(ScreenOrientation.LANDSCAPE, RotationOrder.ADDED).size to ready.playlist(ScreenOrientation.PORTRAIT, RotationOrder.ADDED).size
        }.stateIn(scope, SharingStarted.Eagerly, null)

    val current: StateFlow<WallpaperEntity?> =
        combine(library.ready, settings.rotation, playlist, slot()) { ready, rotation, list, landscapeSlot ->
            val id = rotation.idIn(landscapeSlot)
            ready.firstOrNull { it.id == id } ?: list.firstOrNull() ?: ready.firstOrNull()
        }.stateIn(scope, SharingStarted.Eagerly, null)

    val lastSwitchAt: StateFlow<Long> =
        settings.rotation.map { it.lastSwitchAt }.stateIn(scope, SharingStarted.Eagerly, 0L)

    init {
        scope.launch { runTimer() }
        scope.launch { keepOrientationMatched() }
    }

    fun attachEngine() = attachedEngines.update { it + 1 }

    fun detachEngine() = attachedEngines.update { (it - 1).coerceAtLeast(0) }

    suspend fun next() = mutex.withLock { advance(resetTimer = true) }

    /** Shows [id] right away, in the slot of the current screen orientation. */
    suspend fun setCurrent(id: Long) = mutex.withLock {
        remember(id)
        settings.setCurrent(id, landscape = isLandscapeSlot(settings.current().orientationFilter))
    }

    private fun slot() = combine(filter, screenLandscape) { f, landscape -> f == OrientationFilter.ADAPTIVE && landscape }
        .distinctUntilChanged()

    private fun isLandscapeSlot(filter: OrientationFilter) = filter == OrientationFilter.ADAPTIVE && screenLandscape.value

    private suspend fun advance(resetTimer: Boolean) {
        val s = settings.current()
        val landscapeSlot = isLandscapeSlot(s.orientationFilter)
        val list = library.ready.first().playlist(s.orientationFilter.wanted(screenLandscape.value), s.rotationOrder)
        val currentId = settings.rotation.first().idIn(landscapeSlot)
        val chosen = when {
            list.isEmpty() -> return
            list.size == 1 -> list.first()
            s.rotationOrder == RotationOrder.SHUFFLE -> pickShuffled(list, currentId)
            else -> list[(list.indexOfFirst { it.id == currentId } + 1).mod(list.size)]
        }
        remember(chosen.id)
        settings.setCurrent(chosen.id, landscapeSlot, at = if (resetTimer) System.currentTimeMillis() else null)
    }

    /** Replaces the shown wallpaper as soon as the filter or screen orientation makes it a misfit. */
    private suspend fun keepOrientationMatched() {
        combine(wanted, slot()) { w, landscapeSlot -> w to landscapeSlot }.distinctUntilChanged().collectLatest { (w, landscapeSlot) ->
            mutex.withLock {
                val id = settings.rotation.first().idIn(landscapeSlot)
                val shown = library.ready.first().firstOrNull { it.id == id }
                if (shown == null || w != null && !shown.fits(w)) advance(resetTimer = false)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun runTimer() {
        combine(
            attachedEngines.map { it > 0 }.distinctUntilChanged(),
            settings.settings.map { it.intervalMinutes }.distinctUntilChanged(),
            settings.rotation.map { it.lastSwitchAt }.distinctUntilChanged(),
        ) { active, interval, last -> Triple(active, interval, last) }
            .collectLatest { (active, interval, last) ->
                if (!active || interval <= 0) return@collectLatest
                val wait = last + interval * 60_000L - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                next()
            }
    }

    private fun pickShuffled(list: List<WallpaperEntity>, currentId: Long): WallpaperEntity {
        // Avoid repeating anything shown in roughly the last half of the playlist.
        val window = (list.size / 2).coerceIn(1, 30)
        val excluded = recent.takeLast(window).toSet() + currentId
        val candidates = list.filter { it.id !in excluded }.ifEmpty { list.filter { it.id != currentId } }
        return candidates.random()
    }

    private fun remember(id: Long) {
        recent.remove(id)
        recent.addLast(id)
        while (recent.size > 60) recent.removeFirst()
    }

    private fun RotationState.idIn(landscapeSlot: Boolean) = if (landscapeSlot) landscapeId else currentId

    /** Falls back to every rotation item when none has the wanted orientation. */
    /** Ready items come oldest added first. */
    private fun List<WallpaperEntity>.playlist(wanted: ScreenOrientation?, order: RotationOrder): List<WallpaperEntity> {
        val all = filter { it.inRotation }
        val fitting = if (wanted == null) all else all.filter { it.fits(wanted) }.ifEmpty { all }
        // Undated items go last.
        return if (order == RotationOrder.PUBLISHED) fitting.sortedBy { it.publishedAt.takeIf { t -> t > 0 } ?: Long.MAX_VALUE } else fitting
    }
}

enum class ScreenOrientation { LANDSCAPE, PORTRAIT }

private fun OrientationFilter.wanted(screenLandscape: Boolean): ScreenOrientation? = when (this) {
    OrientationFilter.ALL -> null
    OrientationFilter.ADAPTIVE -> if (screenLandscape) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT
    OrientationFilter.LANDSCAPE -> ScreenOrientation.LANDSCAPE
    OrientationFilter.PORTRAIT -> ScreenOrientation.PORTRAIT
}

/** Near-square pictures (and ones of unknown size) suit both orientations. */
private fun WallpaperEntity.fits(wanted: ScreenOrientation) = when (shape) {
    PictureShape.LANDSCAPE -> wanted == ScreenOrientation.LANDSCAPE
    PictureShape.PORTRAIT -> wanted == ScreenOrientation.PORTRAIT
    PictureShape.SQUARE, null -> true
}
