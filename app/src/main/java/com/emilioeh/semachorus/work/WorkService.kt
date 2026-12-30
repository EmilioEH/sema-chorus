package com.emilioeh.semachorus.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.emilioeh.semachorus.BuildConfig
import com.emilioeh.semachorus.MainActivity
import com.emilioeh.semachorus.R

/**
 * Keeps active coding runs alive with a quiet ongoing notification and a bounded WakeLock.
 * Stops cleanly if Android 17 invokes dataSync onTimeout().
 */
class WorkService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private val timer = Handler(Looper.getMainLooper())
    /** A job can take longer than one lock lasts. The lock still ends by itself if this app dies. */
    private val again = object : Runnable { override fun run() { acquireWake(); timer.postDelayed(this, WAKE_TIMEOUT_MS / 2) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseWake()
            stopForeground(STOP_FOREGROUND_REMOVE)
            // Only up to this request: work that started again in the meantime keeps its service.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Sema is working"
        val detail = intent?.getStringExtra(EXTRA_DETAIL) ?: "Running on this phone"
        ensureChannel()
        val notification = buildNotification(title, detail)
        // If the app closed right after this step the last time, the work goes on without the notification from now on.
        val tries = getSharedPreferences("work", MODE_PRIVATE)
        if (tries.getInt("off", 0) == BuildConfig.VERSION_CODE || tries.getInt("trying", 0) == BuildConfig.VERSION_CODE && !here) {
            tries.edit().putInt("off", BuildConfig.VERSION_CODE).remove("trying").apply(); stopSelf(startId); return START_NOT_STICKY
        }
        here = true
        tries.edit().putInt("trying", BuildConfig.VERSION_CODE).commit()
        timer.postDelayed({ tries.edit().remove("trying").apply() }, 3_000)
        // Android may say no, for example after six hours of this in a day. The work then goes on without the notification.
        runCatching {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }.onFailure { stopSelf(startId); return START_NOT_STICKY }
        timer.removeCallbacks(again)
        again.run()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onTimeoutCallback?.invoke()
        releaseWake()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        releaseWake()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "Sema work", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows when Sema is actively planning, building, or checking."
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(title: String, detail: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    private fun acquireWake() {
        val pm = getSystemService(PowerManager::class.java) ?: return
        val lock = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SemaChorus:Work").also { wakeLock = it }
        lock.setReferenceCounted(false)
        runCatching { lock.acquire(WAKE_TIMEOUT_MS) }
    }

    private fun releaseWake() {
        timer.removeCallbacks(again)
        wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
    }

    companion object {
        /** Set once this run of the app has asked for the notification. */
        @Volatile private var here = false
        private const val CHANNEL_ID = "sema_work"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_STOP = "com.emilioeh.semachorus.work.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_DETAIL = "detail"
        private const val WAKE_TIMEOUT_MS = 30L * 60_000L

        /** Optional hook invoked if Android 17 fires dataSync timeout so Director can pause cleanly. */
        @Volatile var onTimeoutCallback: (() -> Unit)? = null

        /**
         * Never with startForegroundService: that is a promise, and Android closes the whole app when the service is
         * stopped before it could keep it. Work often starts and ends within a moment, for example when the model that
         * writes code isn't there. Work starts while you look at the app, and then a plain start is allowed.
         */
        fun sync(context: Context, working: Boolean, title: String = "Sema is working", detail: String = "Running on this phone") {
            runCatching {
                if (working) {
                    val intent = Intent(context, WorkService::class.java)
                        .putExtra(EXTRA_TITLE, title)
                        .putExtra(EXTRA_DETAIL, detail)
                    context.startService(intent)
                } else {
                    context.startService(Intent(context, WorkService::class.java).setAction(ACTION_STOP))
                }
            }
        }
    }
}
