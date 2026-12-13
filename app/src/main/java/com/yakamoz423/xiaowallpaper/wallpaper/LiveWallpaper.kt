package com.yakamoz423.xiaowallpaper.wallpaper

import android.app.AppOpsManager
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri

object LiveWallpaper {
    fun isActive(context: Context): Boolean =
        WallpaperManager.getInstance(context).wallpaperInfo?.packageName == context.packageName

    /** Opens the system preview for our live wallpaper so the user can apply it. */
    fun requestApply(context: Context) {
        val component = ComponentName(context, XiaoWallpaperService::class.java)
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }
}

/**
 * HyperOS/MIUI's live wallpaper picker silently refuses third-party wallpapers unless the app holds
 * the vendor-specific "动态壁纸服务" permission (a private AppOps op).
 */
object XiaomiCompat {
    private const val OP_LIVE_WALLPAPER = 10045

    val isXiaomi: Boolean get() = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    /** Null when it can't be determined. */
    fun liveWallpaperAllowed(context: Context): Boolean? {
        if (!isXiaomi) return true
        return runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            )
            check.invoke(ops, OP_LIVE_WALLPAPER, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }

    fun openPermissionEditor(context: Context) {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", context.packageName)
        try {
            context.startActivity(miui)
        } catch (_: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            )
        }
    }
}
