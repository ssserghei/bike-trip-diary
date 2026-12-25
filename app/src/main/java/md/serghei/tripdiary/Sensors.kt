package md.serghei.tripdiary

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Chest heart-rate straps over Bluetooth LE. Nearly all of them, including the cheap
 * Chinese ones (Coospo, Magene, iGPSport, Moofit…), use the standard Heart Rate
 * service 0x180D, so no brand-specific code is needed.
 */
object HeartRate {
    private val SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    private val MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    class Found(val name: String, val address: String)

    var bpm by mutableStateOf<Int?>(null)
    /** When the last beat came. A strap taken off stays connected but silent: the map puts its pulse row away after a minute. */
    @Volatile var beatAt = 0L
    var status by mutableStateOf("не подключён")
    var scanning by mutableStateOf(false)
    val found = mutableStateListOf<Found>()

    /** Pulse limits, beats per minute; 0 — the limit is off. */
    var low by mutableStateOf(0)
    var high by mutableStateOf(0)
    /** -1 below the lower limit, 1 above the upper one, 0 in range. */
    var alarm by mutableStateOf(0)
    private var lastBeep = 0L
    private var lowSince = 0L

    fun loadLimits(ctx: Context) { low = prefs(ctx).getInt("hr_low", 0); high = prefs(ctx).getInt("hr_high", 0) }
    fun setLimits(ctx: Context, lo: Int, hi: Int) {
        low = lo; high = hi; alarm = 0
        prefs(ctx).edit().putInt("hr_low", lo).putInt("hr_high", hi).apply()
    }

    /** The lower limit matters only while riding: recording, not paused and moving. */
    private fun check(value: Int) {
        val now = System.currentTimeMillis()
        val moving = Recorder.active && !Recorder.paused && Recorder.speedKmh > 3.0
        val isLow = low > 0 && value < low && moving
        // A short dip is not a reason to beep: the pulse has to stay low for 20 seconds
        if (!isLow) lowSince = 0L else if (lowSince == 0L) lowSince = now
        val a = when {
            high > 0 && value > high -> 1
            isLow && now - lowSince >= 20_000 -> -1
            else -> 0
        }
        if (a != 0 && now - lastBeep >= 15_000) {
            lastBeep = now
            Sfx.play(if (a > 0) Sfx.Kind.HR_HIGH else Sfx.Kind.HR_LOW, force = true)
        }
        main.post { alarm = a }
    }

    private var zoneMs = -1L
    private var zoneLast = 0L
    private var zoneOut = 0L
    private var zoneSaved = 0L

    /** Achievements earned by the pulse itself; the game reads them from here. */
    fun flags(ctx: Context): Set<String> = buildSet {
        val p = prefs(ctx)
        if (p.getBoolean("ach_hr_3h", false)) add("hr3h")
        if (p.getBoolean("ach_hr_full", false)) add("hrfull")
    }

    /**
     * Time in motion inside the limits, in a row. A stop or a lost signal is neither time nor a violation;
     * 20 seconds outside the limits while moving start the count again.
     */
    private fun zone(ctx: Context, value: Int) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (zoneMs < 0) zoneMs = p.getLong("hr_zone_ms", 0L)
        if (value >= (if (high > 0) high else 200) && !p.getBoolean("ach_hr_full", false)) p.edit().putBoolean("ach_hr_full", true).apply()
        val moving = Recorder.active && !Recorder.paused && Recorder.speedKmh > 3.0
        if ((low <= 0 && high <= 0) || !moving) { zoneLast = 0L; zoneOut = 0L; return }
        val out = (high > 0 && value > high) || (low > 0 && value < low)
        if (out) {
            if (zoneOut == 0L) zoneOut = now
            if (now - zoneOut >= 20_000 && zoneMs != 0L) { zoneMs = 0L; p.edit().putLong("hr_zone_ms", 0L).apply() }
            zoneLast = 0L
            return
        }
        zoneOut = 0L
        if (zoneLast > 0L && now - zoneLast < 15_000) zoneMs += now - zoneLast
        zoneLast = now
        if (zoneMs >= 3 * 3_600_000L && !p.getBoolean("ach_hr_3h", false)) p.edit().putBoolean("ach_hr_3h", true).apply()
        if (now - zoneSaved > 60_000) { zoneSaved = now; p.edit().putLong("hr_zone_ms", zoneMs).apply() }
    }

    private var gatt: BluetoothGatt? = null
    private var sum = 0
    private var count = 0
    private var lastSave = 0L
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sensors", Context.MODE_PRIVATE)
    fun savedAddress(ctx: Context): String? = prefs(ctx).getString("hr_address", null)
    fun savedName(ctx: Context): String? = prefs(ctx).getString("hr_name", null)

    fun permissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermission(ctx: Context) = permissions().all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = result.device
            if (found.none { it.address == d.address }) {
                main.post { found += Found(d.name ?: result.scanRecord?.deviceName ?: "Датчик пульса", d.address) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun scan(ctx: Context) {
        if (!hasPermission(ctx)) { status = "нет разрешения Bluetooth"; return }
        val scanner = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (scanner == null) { status = "Bluetooth выключен"; return }
        found.clear()
        scanning = true
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        main.postDelayed({ runCatching { scanner.stopScan(scanCallback) }; scanning = false }, 12_000)
    }

    fun choose(ctx: Context, f: Found) {
        prefs(ctx).edit().putString("hr_address", f.address).putString("hr_name", f.name).apply()
        connect(ctx)
    }

    fun forget(ctx: Context) {
        disconnect()
        prefs(ctx).edit().remove("hr_address").remove("hr_name").apply()
    }

    /** Connects to the saved strap; reconnects by itself when it comes back in range. */
    @SuppressLint("MissingPermission")
    fun connect(ctx: Context) {
        val address = savedAddress(ctx) ?: return
        if (!hasPermission(ctx) || gatt != null) return
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val device: BluetoothDevice = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        status = "подключаюсь…"
        val app = ctx.applicationContext
        gatt = device.connectGatt(app, true, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    main.post { status = "подключён" }
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    main.post { status = "нет связи, жду датчик…"; bpm = null; alarm = 0 }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
                val ch = g.getService(SERVICE)?.getCharacteristic(MEASUREMENT) ?: return
                g.setCharacteristicNotification(ch, true)
                val d = ch.getDescriptor(CCCD) ?: return
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(d)
                }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
                onMeasurement(app, value)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 33) onMeasurement(app, ch.value ?: return)
            }
        }, BluetoothDevice.TRANSPORT_LE)
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null
        bpm = null
        alarm = 0
        status = "не подключён"
    }

    /** Heart Rate Measurement: flags bit 0 says whether the value is 8 or 16 bits. */
    private fun onMeasurement(ctx: Context, v: ByteArray) {
        if (v.size < 2) return
        val value = if (v[0].toInt() and 1 == 0) v[1].toInt() and 0xFF
        else if (v.size >= 3) (v[1].toInt() and 0xFF) or ((v[2].toInt() and 0xFF) shl 8) else return
        if (value !in 25..240) return
        beatAt = System.currentTimeMillis()
        main.post { bpm = value }
        check(value)
        zone(ctx, value)
        // Save the 10-second average while a track is being recorded
        if (!Recorder.active || Recorder.paused) return
        sum += value; count++
        val now = System.currentTimeMillis()
        if (now - lastSave >= 10_000 && count > 0) {
            Db.get(ctx).addSample("hr", now, sum.toDouble() / count)
            sum = 0; count = 0; lastSave = now
        }
    }
}

/**
 * Air temperature. Very few phones have a real thermometer (ambient temperature
 * sensor); when there is one it is used, otherwise the current temperature for the
 * GPS position comes from the free Open-Meteo weather service when online.
 */
object Temperature {
    var celsius by mutableStateOf<Double?>(null)
    var source by mutableStateOf("")
    private var listener: SensorEventListener? = null
    private var lastSensorSave = 0L

    fun phoneHasSensor(ctx: Context) =
        ctx.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE) != null

    fun start(ctx: Context) {
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE) ?: return
        if (listener != null) return
        val app = ctx.applicationContext
        listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val t = e.values[0].toDouble()
                // A sensor that tells nonsense is no sensor
                if (!t.isFinite() || t < -70 || t > 70) return
                celsius = t; source = "датчик телефона"
                val now = System.currentTimeMillis()
                if (Recorder.active && !Recorder.paused && now - lastSensorSave > 60_000) {
                    Db.get(app).addSample("temp", now, t); lastSensorSave = now
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun stop(ctx: Context) {
        listener?.let { ctx.getSystemService(SensorManager::class.java)?.unregisterListener(it) }
        listener = null
    }

    /** Asks Open-Meteo for the current air temperature here. Call off the main thread. */
    fun fetchWeather(ctx: Context, lat: Double, lon: Double) {
        if (phoneHasSensor(ctx)) return
        runCatching {
            val url = URL("https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m"
                .format(java.util.Locale.US, lat, lon))
            val c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 15_000
            val body = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            val t = JSONObject(body).getJSONObject("current").getDouble("temperature_2m")
            Db.get(ctx).addSample("temp", System.currentTimeMillis(), t)
            Handler(Looper.getMainLooper()).post { celsius = t; source = "погода Open-Meteo" }
        }
    }
}
