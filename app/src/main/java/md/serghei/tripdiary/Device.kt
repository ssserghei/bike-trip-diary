package md.serghei.tripdiary

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.max

object Locator {
    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Location? {
        if (!hasPermission(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** A fresh position: a recent GPS fix if there is one, else waits up to 40 s. */
    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context): Location? {
        if (!hasPermission(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val last = lastKnown(ctx)
        if (last != null && System.currentTimeMillis() - last.time < 60_000 && last.accuracy < 50) return last
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> return last
        }
        val fresh = withTimeoutOrNull(40_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        lm.removeUpdates(this)
                        if (cont.isActive) cont.resume(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                lm.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
                cont.invokeOnCancellation { lm.removeUpdates(listener) }
            }
        }
        return fresh ?: last
    }
}

object Photos {
    private const val MAX_SIDE = 1600

    fun dir(ctx: Context) = File(ctx.filesDir, "photos").apply { mkdirs() }

    /** Creates an empty picture in the phone gallery (Pictures/Velodnevnik) for the camera to fill. */
    fun newGalleryUri(ctx: Context): Uri? {
        val name = "BIKE_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Velodnevnik")
        }
        return ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    }

    fun deleteGalleryUri(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.delete(uri, null, null) }
    }

    class Imported(val path: String, val timeMs: Long?, val lat: Double?, val lon: Double?)

    /**
     * Copies a picture into the app as a reduced JPEG (max 1600 px) and reads
     * when and where it was taken from its EXIF data.
     */
    suspend fun import(ctx: Context, uri: Uri, maxSide: Int = MAX_SIDE, quality: Int = 85, into: File = dir(ctx)): Imported? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = ctx.contentResolver
            var timeMs: Long? = null
            var lat: Double? = null
            var lon: Double? = null
            var rotation = 0
            cr.openInputStream(uri)?.use { s ->
                val exif = ExifInterface(s)
                exif.latLong?.let { if (it[0] != 0.0 || it[1] != 0.0) { lat = it[0]; lon = it[1] } }
                rotation = exif.rotationDegrees
                timeMs = exifTime(exif)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return@runCatching null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@runCatching null
            val scale = maxSide.toFloat() / max(bmp.width, bmp.height)
            val m = Matrix()
            if (scale < 1f) m.postScale(scale, scale)
            if (rotation != 0) m.postRotate(rotation.toFloat())
            if (!m.isIdentity) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            val file = File(into, "p_" + UUID.randomUUID().toString().take(12) + ".jpg")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            Imported(file.absolutePath, timeMs, lat, lon)
        }.getOrNull()
    }

    private fun exifTime(exif: ExifInterface): Long? {
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME) ?: return null
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
        val f = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
        return runCatching {
            val local = LocalDateTime.parse(raw.trim().take(19), f)
            if (offset != null) OffsetDateTime.parse(local.toString() + offset).toInstant().toEpochMilli()
            else local.atZone(Fmt.zone).toInstant().toEpochMilli()
        }.getOrNull()
    }

    /** Loads a picture scaled down to about [maxSide] px, for thumbnails. */
    fun loadScaled(path: String, maxSide: Int): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, b)
        var s = 1
        while (max(b.outWidth, b.outHeight) / (s * 2) >= maxSide) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}
