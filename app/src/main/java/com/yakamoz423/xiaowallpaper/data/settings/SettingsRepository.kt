package com.yakamoz423.xiaowallpaper.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Which wallpapers take part in rotation, judged by their aspect ratio. */
enum class OrientationFilter(val label: String) {
    ALL("全部"),
    /** Follows the screen: landscape wallpapers while rotated, portrait ones otherwise. */
    ADAPTIVE("自适应"),
    LANDSCAPE("仅横屏"),
    PORTRAIT("仅竖屏"),
}

/** [AppSettings.intervalMinutes] value meaning "switch every time the screen turns off". */
const val INTERVAL_ON_SCREEN_OFF = -1

enum class ScaleMode { CROP, FIT }

/** The time orders play earliest first, then start over. */
enum class RotationOrder(val label: String) { SHUFFLE("随机"), ADDED("添加时间"), PUBLISHED("发布时间") }

/** The date the device gallery files a saved item under. */
enum class GalleryDate(val label: String) { SAVED("保存时间"), PUBLISHED("发布时间") }

/** How the library lists wallpapers, newest first either way. */
enum class LibrarySort(val label: String) { ADDED("添加时间"), PUBLISHED("发布时间") }

/** How a video wallpaper continues once it reaches its end. */
enum class LoopMode(val label: String) {
    LOOP("直接循环"),
    FREEZE("播完定格"),
    CROSSFADE("淡入淡出"),
    /** Plays a pre-rendered forward + reversed copy; see [com.yakamoz423.xiaowallpaper.media.LoopVariantStore]. */
    PINGPONG("倒放衔接"),
}

/** Bilibili DASH quality ids. */
enum class VideoQuality(val qn: Int, val label: String) {
    Q360(16, "360P"),
    Q480(32, "480P"),
    Q720(64, "720P"),
    Q1080(80, "1080P"),
    Q1080_60(116, "1080P60"),
    Q4K(120, "4K"),
}

data class AppSettings(
    /** 0 disables automatic rotation; [INTERVAL_ON_SCREEN_OFF] switches on every screen-off. */
    val intervalMinutes: Int = 60,
    val rotationOrder: RotationOrder = RotationOrder.SHUFFLE,
    val orientationFilter: OrientationFilter = OrientationFilter.ALL,
    val scaleMode: ScaleMode = ScaleMode.CROP,
    val transitionMs: Int = 800,
    val loopMode: LoopMode = LoopMode.LOOP,
    val doubleTapNext: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.Q1080,
    val wifiOnly: Boolean = true,
    /** How often sources with auto-update enabled are checked for new items. */
    val autoUpdateHours: Int = 6,
    val galleryDate: GalleryDate = GalleryDate.SAVED,
)

fun autoUpdateLabel(hours: Int) = if (hours == 24) "每天" else "每 $hours 小时"

/** [currentId] is also the portrait slot of [OrientationFilter.ADAPTIVE]; [landscapeId] its landscape slot. */
data class RotationState(val currentId: Long, val landscapeId: Long, val lastSwitchAt: Long)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.dataStore

    private object Keys {
        val interval = intPreferencesKey("interval_minutes")
        val legacyChangeOnScreenOff = booleanPreferencesKey("change_on_screen_off")
        val legacyShuffle = booleanPreferencesKey("shuffle")
        val rotationOrder = stringPreferencesKey("rotation_order")
        val legacyMediaFilter = stringPreferencesKey("media_filter")
        val orientationFilter = stringPreferencesKey("orientation_filter")
        val scaleMode = stringPreferencesKey("scale_mode")
        val transitionMs = intPreferencesKey("transition_ms")
        val loopMode = stringPreferencesKey("loop_mode")
        val doubleTapNext = booleanPreferencesKey("double_tap_next")
        val videoQuality = stringPreferencesKey("video_quality")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val autoUpdateHours = intPreferencesKey("auto_update_hours")
        val currentId = longPreferencesKey("current_id")
        val landscapeId = longPreferencesKey("current_landscape_id")
        val lastSwitchAt = longPreferencesKey("last_switch_at")
        val biliCookie = stringPreferencesKey("bili_cookie")
        val biliUserName = stringPreferencesKey("bili_user_name")
        val previewMuted = booleanPreferencesKey("preview_muted")
        val librarySort = stringPreferencesKey("library_sort")
        val libraryGroupBySource = booleanPreferencesKey("library_group_by_source")
        val galleryDate = stringPreferencesKey("gallery_date")
    }

    val settings: Flow<AppSettings> = store.data.map { it.toSettings() }.distinctUntilChanged()

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            intervalMinutes = if (this[Keys.legacyChangeOnScreenOff] == true) {
                INTERVAL_ON_SCREEN_OFF
            } else {
                this[Keys.interval] ?: d.intervalMinutes
            },
            rotationOrder = this[Keys.rotationOrder]?.toEnum(d.rotationOrder)
                ?: if (this[Keys.legacyShuffle] == false) RotationOrder.ADDED else d.rotationOrder,
            orientationFilter = this[Keys.orientationFilter].toEnum(d.orientationFilter),
            scaleMode = this[Keys.scaleMode].toEnum(d.scaleMode),
            transitionMs = this[Keys.transitionMs] ?: d.transitionMs,
            loopMode = this[Keys.loopMode].toEnum(d.loopMode),
            doubleTapNext = this[Keys.doubleTapNext] ?: d.doubleTapNext,
            videoQuality = this[Keys.videoQuality].toEnum(d.videoQuality),
            wifiOnly = this[Keys.wifiOnly] ?: d.wifiOnly,
            galleryDate = this[Keys.galleryDate].toEnum(d.galleryDate),
            autoUpdateHours = this[Keys.autoUpdateHours] ?: d.autoUpdateHours,
        )
    }

    val rotation: Flow<RotationState> = store.data.map { p ->
        RotationState(p[Keys.currentId] ?: -1L, p[Keys.landscapeId] ?: -1L, p[Keys.lastSwitchAt] ?: 0L)
    }.distinctUntilChanged()

    val biliCookie: Flow<String?> = store.data.map { it[Keys.biliCookie] }.distinctUntilChanged()
    val biliUserName: Flow<String?> = store.data.map { it[Keys.biliUserName] }.distinctUntilChanged()

    /** Whether videos in the fullscreen viewer play without sound; muted until the user turns it on. */
    val previewMuted: Flow<Boolean> = store.data.map { it[Keys.previewMuted] ?: true }.distinctUntilChanged()

    suspend fun setPreviewMuted(muted: Boolean) {
        store.edit { it[Keys.previewMuted] = muted }
    }

    val librarySort: Flow<LibrarySort> = store.data.map { it[Keys.librarySort].toEnum(LibrarySort.ADDED) }.distinctUntilChanged()

    suspend fun setLibrarySort(sort: LibrarySort) {
        store.edit { it[Keys.librarySort] = sort.name }
    }

    val libraryGroupBySource: Flow<Boolean> = store.data.map { it[Keys.libraryGroupBySource] ?: false }.distinctUntilChanged()

    suspend fun setLibraryGroupBySource(enabled: Boolean) {
        store.edit { it[Keys.libraryGroupBySource] = enabled }
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val s = transform(p.toSettings())
            p[Keys.interval] = s.intervalMinutes
            p.remove(Keys.legacyChangeOnScreenOff)
            p[Keys.rotationOrder] = s.rotationOrder.name
            p.remove(Keys.legacyShuffle)
            p.remove(Keys.legacyMediaFilter)
            p[Keys.orientationFilter] = s.orientationFilter.name
            p[Keys.scaleMode] = s.scaleMode.name
            p[Keys.transitionMs] = s.transitionMs
            p[Keys.loopMode] = s.loopMode.name
            p[Keys.doubleTapNext] = s.doubleTapNext
            p[Keys.videoQuality] = s.videoQuality.name
            p[Keys.wifiOnly] = s.wifiOnly
            p[Keys.galleryDate] = s.galleryDate.name
            p[Keys.autoUpdateHours] = s.autoUpdateHours
        }
    }

    /** Stores [id] in the main slot, or the landscape slot when [landscape]; [at] null keeps the timer running. */
    suspend fun setCurrent(id: Long, landscape: Boolean = false, at: Long? = System.currentTimeMillis()) {
        store.edit {
            it[if (landscape) Keys.landscapeId else Keys.currentId] = id
            if (at != null) it[Keys.lastSwitchAt] = at
        }
    }

    suspend fun setBiliLogin(cookie: String?, userName: String?) {
        store.edit {
            if (cookie.isNullOrBlank()) it.remove(Keys.biliCookie) else it[Keys.biliCookie] = cookie
            if (userName.isNullOrBlank()) it.remove(Keys.biliUserName) else it[Keys.biliUserName] = userName
        }
    }
}

private inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
    this?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default
