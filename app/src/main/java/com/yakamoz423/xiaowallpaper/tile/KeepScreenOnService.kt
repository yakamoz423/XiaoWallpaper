package com.yakamoz423.xiaowallpaper.tile

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yakamoz423.xiaowallpaper.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the display awake so the wallpaper can be watched without the screen timing out.
 * Ends when toggled off or when the user turns the screen off.
 */
class KeepScreenOnService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var overlay: View? = null

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        // Deprecated in favour of FLAG_KEEP_SCREEN_ON, which needs a window this app does not have.
        @Suppress("DEPRECATION")
        val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(flags, WAKE_LOCK_TAG).apply { acquire() }
        addKeepScreenOnWindow()
        ContextCompat.registerReceiver(
            this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        setRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        wakeLock?.release()
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        setRunning(false)
        super.onDestroy()
    }

    /**
     * HyperOS disables screen wake locks of apps without a visible window after a few minutes;
     * an invisible one-pixel overlay with FLAG_KEEP_SCREEN_ON is not subject to that.
     */
    private fun addKeepScreenOnWindow() {
        if (!Settings.canDrawOverlays(this)) return
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSPARENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        val view = View(this)
        runCatching { getSystemService(WindowManager::class.java).addView(view, params) }
            .onSuccess { overlay = view }
    }

    private fun setRunning(value: Boolean) {
        _running.value = value
        TileService.requestListeningState(this, ComponentName(this, KeepScreenOnTileService::class.java))
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_tile_screen_on)
        .setContentTitle("屏幕常亮中")
        .setContentText("按电源键熄屏或再次点按快捷开关即可关闭")
        .setOngoing(true)
        .setSilent(true)
        .addAction(
            0, "关闭",
            PendingIntent.getService(
                this, 0, Intent(this, KeepScreenOnService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()
        .also {
            NotificationManagerCompat.from(this).createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName("屏幕常亮")
                    .build(),
            )
        }

    companion object {
        private const val ACTION_STOP = "com.yakamoz423.xiaowallpaper.action.STOP_KEEP_SCREEN_ON"
        private const val CHANNEL_ID = "keep_screen_on"
        private const val NOTIFICATION_ID = 2002
        private const val WAKE_LOCK_TAG = "XiaoWallpaper:keepScreenOn"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, KeepScreenOnService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, KeepScreenOnService::class.java))
    }
}
