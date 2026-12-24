package md.serghei.tripdiary

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.osmdroid.util.GeoPoint
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** State of the track being recorded, shared by the service and the screens. */
object Recorder {
    var active by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var trackId by mutableStateOf<Long?>(null)
    var distM by mutableDoubleStateOf(0.0)
    var movingSec by mutableLongStateOf(0L)
    var startMs by mutableLongStateOf(0L)
    var speedKmh by mutableDoubleStateOf(0.0)
    var accuracy by mutableDoubleStateOf(0.0)
    var lastLocation by mutableStateOf<Location?>(null)
    /** Points of the current recording, for the live line on the map. */
    val live = ArrayList<GeoPoint>()
    var liveVersion by mutableIntStateOf(0)

    fun eco(ctx: Context) = prefs(ctx).getBoolean("rec_eco", false)
    fun setEco(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("rec_eco", v).apply()

    /** Surface chosen last, shown highlighted on the recording panel. */
    var surface by mutableStateOf<String?>(null)

    internal fun prefs(ctx: Context) = ctx.getSharedPreferences("recorder", Context.MODE_PRIVATE)

    fun start(ctx: Context) = send(ctx, RecordService.START)
    fun pause(ctx: Context) = send(ctx, RecordService.PAUSE)
    fun resume(ctx: Context) = send(ctx, RecordService.RESUME)
    fun stop(ctx: Context) = send(ctx, RecordService.STOP)
    /** The battery saving switch was turned while recording: ask for points at the new pace. */
    fun tune(ctx: Context) { if (active) send(ctx, RecordService.TUNE) }

    private fun send(ctx: Context, action: String) {
        val i = Intent(ctx, RecordService::class.java).setAction(action)
        if (action == RecordService.STOP) ctx.startService(i) else ContextCompat.startForegroundService(ctx, i)
    }

    /** Called at app start: if a recording was interrupted (phone restart), continue it. */
    fun restoreIfNeeded(ctx: Context) {
        surface = prefs(ctx).getString("surface", null)
        if (!active && prefs(ctx).getLong("track", -1L) >= 0) send(ctx, RecordService.RESTORE)
    }
}

class RecordService : Service() {
    companion object {
        const val START = "start"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val RESTORE = "restore"
        const val STOP = "stop"
        const val TUNE = "tune"
        const val SIP = "sip"
        private const val CHANNEL = "recording"
        private const val NOTIF_ID = 1
    }

    private val db: Db get() = Db.get(this)
    private var listening = false
    private var seq = 0
    private var seg = 0
    private var last: Location? = null
    private var lastNotify = 0L
    private val handler = android.os.Handler(Looper.getMainLooper())
    private val publishTick = object : Runnable {
        override fun run() {
            publishInBackground()
            handler.postDelayed(this, publishEvery())
        }
    }

    private val weatherTick = object : Runnable {
        override fun run() {
            val loc = Recorder.lastLocation
            if (loc != null) {
                val app = applicationContext
                Thread { Temperature.fetchWeather(app, loc.latitude, loc.longitude) }.start()
                handler.postDelayed(this, 30 * 60_000L)
            } else handler.postDelayed(this, 60_000L) // no GPS fix yet
        }
    }

    /** With companions in the party, publish more often so they see where we are. */
    private fun publishEvery(): Long {
        Party.load(this)
        Drops.load(this)
        Squad.load(this)
        return if (Party.mates.isNotEmpty()) 10 * 60_000L else 30 * 60_000L
    }

    /** Sends the live page update (every 30 min while recording) off the main thread. */
    private fun publishInBackground() {
        if (!Publisher.settings(this).enabled) return
        val app = applicationContext
        Thread { Publisher.publish(app) }.start()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Lang.load(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Запись трека", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = Recorder.prefs(this)
        when (intent?.action ?: RESTORE) {
            START -> {
                goForeground()
                val name = "Запись " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
                val id = db.createRecordingTrack(name)
                prefs.edit().putLong("track", id).putInt("seg", 0).putBoolean("paused", false).apply()
                begin(id, fresh = true)
            }
            RESTORE, RESUME -> {
                val id = prefs.getLong("track", -1L)
                if (id < 0 || !db.trackExists(id)) { prefs.edit().remove("track").apply(); shutdown(); return START_NOT_STICKY }
                goForeground()
                val restoring = intent?.action != RESUME
                if (!Recorder.active) {
                    begin(id, fresh = false)
                    if (restoring && prefs.getBoolean("paused", false)) { pauseNow(); return START_STICKY }
                    if (!restoring) newSegment() // resumed after a gap: don't join with a straight line
                } else if (Recorder.paused && !restoring) {
                    newSegment()
                    Recorder.paused = false
                    prefs.edit().putBoolean("paused", false).apply()
                    last = null
                    listen()
                    updateNotification()
                }
            }
            PAUSE -> { goForeground(); pauseNow() }
            TUNE -> {
                if (!Recorder.active) { shutdown(); return START_NOT_STICKY }
                goForeground()
                if (!Recorder.paused) { unlisten(); listen() }
            }
            SIP -> {
                if (!Recorder.active) { shutdown(); return START_NOT_STICKY }
                goForeground()
                sipNow()
            }
            STOP -> {
                Recorder.trackId?.let { db.refreshTrack(it) }
                handler.removeCallbacks(publishTick)
                handler.removeCallbacks(weatherTick)
                HeartRate.disconnect()
                Near.release("rec")
                Temperature.stop(this)
                publishInBackground()
                prefs.edit().remove("track").remove("paused").apply()
                Recorder.active = false
                Recorder.paused = false
                Recorder.trackId = null
                shutdown()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun begin(id: Long, fresh: Boolean) {
        val prefs = Recorder.prefs(this)
        seg = prefs.getInt("seg", 0)
        Recorder.live.clear()
        Recorder.distM = 0.0; Recorder.movingSec = 0; Recorder.speedKmh = 0.0
        if (fresh) {
            seq = 0
            Recorder.startMs = System.currentTimeMillis()
        } else {
            val p = db.points(id)
            seq = p.size
            Recorder.startMs = if (p.size > 0) p.time[0] else System.currentTimeMillis()
            for (i in 0 until p.size) {
                Recorder.live += GeoPoint(p.lat[i], p.lon[i])
                if (i > 0 && p.seg[i] == p.seg[i - 1]) {
                    val d = Geo.dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
                    Recorder.distM += d
                    val dt = (p.time[i] - p.time[i - 1]) / 1000
                    if (dt in 1..60 && d / dt * 3.6 > 2.5) Recorder.movingSec += dt
                }
            }
        }
        Recorder.trackId = id
        Recorder.active = true
        Recorder.paused = false
        Recorder.liveVersion++
        last = null
        listen()
        handler.removeCallbacks(publishTick)
        handler.postDelayed(publishTick, publishEvery())
        handler.removeCallbacks(weatherTick)
        handler.postDelayed(weatherTick, 60_000L)
        HeartRate.loadLimits(this); HeartRate.connect(this)
        Near.acquire(this, "rec")
        Temperature.start(this)
    }

    private fun newSegment() {
        seg++
        Recorder.prefs(this).edit().putInt("seg", seg).putBoolean("paused", false).apply()
    }

    private fun pauseNow() {
        Recorder.paused = true
        Recorder.prefs(this).edit().putBoolean("paused", true).apply()
        unlisten()
        Recorder.trackId?.let { db.refreshTrack(it) }
        updateNotification()
    }

    /** «Глоток» pressed in the notification: the same usual sip as the button on the map, without opening the app. */
    private fun sipNow() {
        val state = AppState.live ?: AppState(applicationContext)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            runCatching {
                state.reload()
                val (text, undo) = state.sip()
                state.say(text, undo)
                sipText = text
                sipAt = System.currentTimeMillis()
                updateNotification()
            }
        }
    }
    private var sipText = ""
    private var sipAt = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onLocation(location)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        if (listening || !Locator.hasPermission(this)) return
        val lm = getSystemService(LocationManager::class.java)
        val eco = Recorder.eco(this)
        // Precise: a point every 2 s / 5 m. Economy: every 10 s / 20 m, much easier on the battery.
        lm.requestLocationUpdates(
            LocationManager.GPS_PROVIDER,
            if (eco) 10_000L else 2_000L,
            if (eco) 20f else 5f,
            listener,
            Looper.getMainLooper(),
        )
        listening = true
    }

    private fun unlisten() {
        if (!listening) return
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        listening = false
    }

    private fun onLocation(loc: Location) {
        Recorder.lastLocation = loc
        Recorder.accuracy = loc.accuracy.toDouble()
        val id = Recorder.trackId ?: return
        if (Recorder.paused) return
        if (loc.hasAccuracy() && loc.accuracy > 35f) return // too imprecise, wait for a better fix
        val prev = last
        if (prev != null) {
            val d = prev.distanceTo(loc).toDouble()
            val dt = (loc.time - prev.time) / 1000
            if (dt <= 0) return
            val kmh = d / dt * 3.6
            if (kmh > 120) return // GPS jump
            Recorder.distM += d
            if (dt <= 60 && kmh > 2.5) Recorder.movingSec += dt
            Recorder.speedKmh = if (loc.hasSpeed()) loc.speed * 3.6 else kmh
        }
        last = loc
        db.appendPoint(id, seq++, seg, loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else 0.0, loc.time)
        Recorder.live += GeoPoint(loc.latitude, loc.longitude)
        Recorder.liveVersion++
        if (System.currentTimeMillis() - lastNotify > 30_000) updateNotification()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, RecordService::class.java).setAction(if (Recorder.paused) RESUME else PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val sip = PendingIntent.getService(
            this, 2, Intent(this, RecordService::class.java).setAction(SIP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = Fmt.km(Recorder.distM) + " · в движении " + Fmt.duration(Recorder.movingSec)
        // A sip just taken from here stays in sight for a minute, so the tap is seen to have worked
        val told = sipText.takeIf { System.currentTimeMillis() - sipAt < 60_000 }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(Lang.tr(if (Recorder.paused) "Запись трека на паузе" else "Пишу трек"))
            .setContentText(told?.let { Lang.tr(it) } ?: Lang.tr(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, Lang.tr(if (Recorder.paused) "Продолжить" else "Пауза"), toggle)
            .addAction(0, Lang.tr("💧 Глоток"), sip)
            .build()
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notification(), type)
    }

    private fun updateNotification() {
        lastNotify = System.currentTimeMillis()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
    }

    private fun shutdown() {
        unlisten()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(publishTick)
        handler.removeCallbacks(weatherTick)
        unlisten()
        super.onDestroy()
    }
}
