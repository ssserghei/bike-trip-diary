package md.serghei.tripdiary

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Keeps the app awake while [OfflineMaps] downloads a map, so the phone may be locked and put aside. */
class MapDownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lock: PowerManager.WakeLock? = null
    private val tick = object : Runnable {
        override fun run() {
            if (OfflineMaps.current == null) { stopSelf(); return }
            getSystemService(NotificationManager::class.java).notify(ID, notification())
            handler.postDelayed(this, 1500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Lang.load(this)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, Lang.tr("Скачивание карт"), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (lock == null) lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rucksaga:maps").apply { acquire(3 * 3600_000L) }
        handler.removeCallbacks(tick); handler.post(tick)
        return START_NOT_STICKY
    }

    /** Android 15 allows such work for six hours a day; the part that has arrived is kept. */
    override fun onTimeout(startId: Int, fgsType: Int) { OfflineMaps.pause(); stopSelf() }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        lock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(Lang.tr("Карта: ${OfflineMaps.current?.title ?: ""}"))
        .setContentText(Lang.tr(OfflineMaps.stage))
        .setProgress(100, ((OfflineMaps.progress ?: 0f) * 100).toInt(), false)
        .setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        private const val CHANNEL = "maps"
        private const val ID = 71

        /** Without the service (the system may refuse it) the download still runs while the app is open. */
        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MapDownloadService::class.java)) }
        }
    }
}
