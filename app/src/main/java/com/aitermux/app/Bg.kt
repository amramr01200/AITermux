package com.aitermux

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notif {
    const val CH = "ai_termux"

    fun channel(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "AI+Termux", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    fun openIntent(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Posts "reply ready" when the app is not on screen. */
    fun ready(c: Context, text: String, title: String? = null) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            channel(c)
            val n = NotificationCompat.Builder(c, CH).setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title ?: (if (Store.lang == "ar") "رد النموذج جاهز" else "Model reply ready"))
                .setContentText(text.take(120)).setStyle(NotificationCompat.BigTextStyle().bigText(text.take(500)))
                .setAutoCancel(true).setContentIntent(openIntent(c)).build()
            NotificationManagerCompat.from(c).notify(2, n)
        }
    }
}

/** Keeps the process alive while a model request is in flight, so you can switch to other apps meanwhile. */
class KeepAliveService : Service() {
    private var wl: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); goForeground() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (wl == null) runCatching { wl = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aitermux:req").also { it.acquire(15 * 60 * 1000L) } }
        return START_NOT_STICKY
    }

    /** Promotes the service to foreground at once; never throws. */
    private fun goForeground() {
        val n: Notification = try {
            Notif.channel(this)
            NotificationCompat.Builder(this, Notif.CH).setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("AI+Termux")
                .setContentText(if (Store.lang == "ar") "جارٍ انتظار رد النموذج… يمكنك فتح تطبيق آخر" else "Waiting for the model reply… you can use other apps")
                .setOngoing(true).setContentIntent(Notif.openIntent(this)).build()
        } catch (e: Exception) {
            NotificationCompat.Builder(this, Notif.CH).setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("AI+Termux").build()
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, n)
        } catch (e: Exception) { /* the request still runs; Android just may pause it in the background */ }
    }

    override fun onDestroy() { runCatching { wl?.release() }; super.onDestroy() }
}

object Bg {
    private var n = 0
    private var startedAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    /** Started with startService (not startForegroundService): stopping it early can never trigger "did not call startForeground in time". */
    @Synchronized fun begin(c: Context) {
        if (n++ == 0) {
            startedAt = SystemClock.elapsedRealtime()
            runCatching { c.startService(Intent(c, KeepAliveService::class.java)) }
        }
    }

    /** Stops the service once no request is left, but never earlier than 3.5 s after it started. */
    @Synchronized fun end(c: Context) {
        if (n > 0 && --n == 0) {
            val wait = (3000L - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0L) + 500L
            handler.postDelayed({ if (n == 0) runCatching { c.stopService(Intent(c, KeepAliveService::class.java)) } }, wait)
        }
    }
}
