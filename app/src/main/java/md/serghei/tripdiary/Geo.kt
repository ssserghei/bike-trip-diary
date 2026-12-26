package md.serghei.tripdiary

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val R = 6371000.0

    fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
    }

    fun length(p: TrackPoints): Double {
        var s = 0.0
        for (i in 1 until p.size) if (p.seg[i] == p.seg[i - 1]) s += dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
        return s
    }

    // ---------- speed colouring ----------

    class SpeedBand(val maxKmh: Double, val color: Int, val label: String)

    val speedBands = listOf(
        SpeedBand(6.0, 0xFFD32F2F.toInt(), "< 6"),
        SpeedBand(10.0, 0xFFF57C00.toInt(), "6–10"),
        SpeedBand(14.0, 0xFFFBC02D.toInt(), "10–14"),
        SpeedBand(18.0, 0xFF7CB342.toInt(), "14–18"),
        SpeedBand(24.0, 0xFF2E7D32.toInt(), "18–24"),
        SpeedBand(Double.MAX_VALUE, 0xFF1565C0.toInt(), "> 24"),
    )
    // ---------- other colourings of a travelled track ----------

    /** A value band of a track style: values below [max] get [color]. */
    class Band(val max: Double, val color: Int, val label: String)

    const val NO_DATA_COLOR = 0xFF9E9E9E.toInt()

    val tempBands = listOf(
        Band(0.0, 0xFF5E35B1.toInt(), "< 0°"), Band(10.0, 0xFF1E88E5.toInt(), "0–10°"),
        Band(18.0, 0xFF00ACC1.toInt(), "10–18°"), Band(25.0, 0xFF43A047.toInt(), "18–25°"),
        Band(30.0, 0xFFFBC02D.toInt(), "25–30°"), Band(35.0, 0xFFF57C00.toInt(), "30–35°"),
        Band(Double.MAX_VALUE, 0xFFD32F2F.toInt(), "> 35°"),
    )
    val hrBands = listOf(
        Band(100.0, 0xFF78909C.toInt(), "< 100"), Band(120.0, 0xFF1E88E5.toInt(), "100–120"),
        Band(140.0, 0xFF43A047.toInt(), "120–140"), Band(155.0, 0xFFFBC02D.toInt(), "140–155"),
        Band(170.0, 0xFFF57C00.toInt(), "155–170"), Band(Double.MAX_VALUE, 0xFFD32F2F.toInt(), "> 170"),
    )
    val eleBands = listOf(
        Band(100.0, 0xFF2E7D32.toInt(), "< 100"), Band(200.0, 0xFF7CB342.toInt(), "100–200"),
        Band(300.0, 0xFFC0CA33.toInt(), "200–300"), Band(500.0, 0xFFFBC02D.toInt(), "300–500"),
        Band(800.0, 0xFFF57C00.toInt(), "500–800"), Band(1200.0, 0xFFD84315.toInt(), "800–1200"),
        Band(Double.MAX_VALUE, 0xFF6D4C41.toInt(), "> 1200"),
    )
    val gradeBands = listOf(
        Band(-6.0, 0xFF283593.toInt(), "↘ > 6 %"), Band(-2.0, 0xFF42A5F5.toInt(), "↘ 2–6 %"),
        Band(2.0, 0xFF43A047.toInt(), "± 2 %"), Band(5.0, 0xFFFBC02D.toInt(), "↗ 2–5 %"),
        Band(8.0, 0xFFF57C00.toInt(), "↗ 5–8 %"), Band(Double.MAX_VALUE, 0xFFD32F2F.toInt(), "↗ > 8 %"),
    )
    val hourBands = listOf(
        Band(5.0, 0xFF283593.toInt(), "21–5"), Band(10.0, 0xFFFBC02D.toInt(), "5–10"),
        Band(17.0, 0xFFF57C00.toInt(), "10–17"), Band(21.0, 0xFF8E24AA.toInt(), "17–21"),
        Band(Double.MAX_VALUE, 0xFF283593.toInt(), "21–5"),
    )
    val dayColors = intArrayOf(
        0xFFD32F2F.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFF57C00.toInt(),
        0xFF8E24AA.toInt(), 0xFF00ACC1.toInt(), 0xFFC0CA33.toInt(), 0xFF6D4C41.toInt(),
    )

    /** Runs coloured by a value per point ([value] returns NaN where there is no data). */
    fun bandRuns(p: TrackPoints, bands: List<Band>, value: (Int) -> Double): List<Run> {
        if (p.size < 2) return emptyList()
        val colors = IntArray(p.size)
        for (i in 1 until p.size) {
            colors[i] = when {
                p.seg[i] != p.seg[i - 1] -> -1
                p.hasTime && p.time[i] - p.time[i - 1] > 300_000 -> PAUSE_COLOR
                else -> { val v = value(i); if (v.isNaN()) NO_DATA_COLOR else bands.first { v < it.max }.color }
            }
        }
        return groupRuns(colors)
    }

    /** Sensor value nearest in time to [t], or NaN when the nearest sample is further than [maxGapMs]. */
    fun sampleAt(times: LongArray, values: DoubleArray, t: Long, maxGapMs: Long): Double {
        if (times.isEmpty()) return Double.NaN
        var i = java.util.Arrays.binarySearch(times, t)
        if (i < 0) i = -i - 1
        var best = Double.NaN; var gap = maxGapMs + 1
        if (i < times.size && times[i] - t < gap) { gap = times[i] - t; best = values[i] }
        if (i > 0 && t - times[i - 1] < gap) best = values[i - 1]
        return best
    }

    /** Slope in percent at every point, over a window of about 150 m (GPS altitude is noisy). */
    fun grades(p: TrackPoints): DoubleArray {
        val n = p.size
        val cum = DoubleArray(n)
        for (i in 1 until n) cum[i] = cum[i - 1] + dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
        val out = DoubleArray(n)
        var a = 0; var b = 0
        for (i in 0 until n) {
            while (a < i && cum[i] - cum[a + 1] >= 75) a++
            if (b < i) b = i
            while (b < n - 1 && cum[b] - cum[i] < 75) b++
            val d = cum[b] - cum[a]
            out[i] = if (d < 30) 0.0 else (p.ele[b] - p.ele[a]) / d * 100
        }
        return out
    }

    const val PAUSE_COLOR = 0x88757575.toInt()
    const val PLAN_COLOR = 0xCC7B1FA2.toInt()
    const val NO_TIME_COLOR = 0xFF1565C0.toInt()

    /** A run of consecutive points drawn in one colour. */
    class Run(val color: Int, val from: Int, val to: Int)

    /**
     * Splits a recorded track into runs coloured by speed. Speed is averaged over
     * ~30 s so that GPS jitter does not paint every metre a different colour.
     */
    fun speedRuns(p: TrackPoints): List<Run> {
        val n = p.size
        if (n < 2) return emptyList()
        if (!p.hasTime) return splitBySeg(p, NO_TIME_COLOR)
        val cum = DoubleArray(n)
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + if (p.seg[i] == p.seg[i - 1]) dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i]) else 0.0
        }
        val colors = IntArray(n) // colour of segment (i-1 -> i), index 0 unused
        var j = 0
        for (i in 1 until n) {
            if (p.seg[i] != p.seg[i - 1]) { colors[i] = -1; continue }
            val dt = (p.time[i] - p.time[i - 1]) / 1000.0
            if (dt > 300) { colors[i] = PAUSE_COLOR; continue }
            while (j < i - 1 && (p.time[i] - p.time[j + 1]) / 1000.0 >= 30.0 && p.seg[j + 1] == p.seg[i]) j++
            if (p.seg[j] != p.seg[i]) j = i - 1
            val wdt = (p.time[i] - p.time[j]) / 1000.0
            val kmh = if (wdt > 0) (cum[i] - cum[j]) / wdt * 3.6 else 0.0
            colors[i] = speedBands.first { kmh < it.maxKmh }.color
        }
        return groupRuns(colors)
    }

    /** Runs coloured by the road surface marked in the diary at the time of each point. */
    fun surfaceRuns(p: TrackPoints, marks: List<Pair<Long, String>>): List<Run> {
        if (p.size < 2) return emptyList()
        if (!p.hasTime || marks.isEmpty()) return splitBySeg(p, Road.UNKNOWN)
        val colors = IntArray(p.size)
        for (i in 1 until p.size) {
            colors[i] = if (p.seg[i] != p.seg[i - 1]) -1 else Road.color(Road.at(marks, p.time[i - 1]))
        }
        return groupRuns(colors)
    }

    /** Groups per-segment colours (index i = segment i-1 -> i, -1 = gap) into runs. */
    private fun groupRuns(colors: IntArray): List<Run> {
        val n = colors.size
        val runs = ArrayList<Run>()
        var start = 0
        for (i in 2..n) {
            if (i == n || colors[i] != colors[start + 1]) {
                val c = colors[start + 1]
                if (c != -1) runs += Run(c, start, i - 1)
                start = i - 1
            }
        }
        return runs
    }

    /** Kilometres ridden on each surface between two moments. */
    fun surfaceKm(tracks: List<TrackPoints>, marks: List<Pair<Long, String>>, fromMs: Long, toMs: Long): Map<String, Double> {
        val out = HashMap<String, Double>()
        if (marks.isEmpty()) return out
        for (p in tracks) {
            if (!p.hasTime) continue
            for (i in 1 until p.size) {
                if (p.seg[i] != p.seg[i - 1] || p.time[i] < fromMs || p.time[i] >= toMs || p.time[i - 1] < fromMs) continue
                val s = Road.at(marks, p.time[i - 1]) ?: continue
                out[s] = (out[s] ?: 0.0) + dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i]) / 1000
            }
        }
        return out
    }

    fun splitBySeg(p: TrackPoints, color: Int): List<Run> {
        val runs = ArrayList<Run>()
        var start = 0
        for (i in 1..p.size) {
            if (i == p.size || p.seg[i] != p.seg[i - 1]) {
                if (i - 1 > start) runs += Run(color, start, i - 1)
                start = i
            }
        }
        return runs
    }

    // ---------- position along a route ----------

    private const val BLOCK = 64

    class RouteIndex(val p: TrackPoints) {
        private val lat0 = p.lat.average()
        private val kx = 111320.0 * cos(Math.toRadians(lat0))
        private val ky = 110540.0
        val x = DoubleArray(p.size) { p.lon[it] * kx }
        val y = DoubleArray(p.size) { p.lat[it] * ky }
        val cum = DoubleArray(p.size).also { c ->
            for (i in 1 until p.size) c[i] = c[i - 1] + dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
        }
        val total get() = if (cum.isEmpty()) 0.0 else cum.last()

        /** For every [BLOCK] segments the box they lie in: least and greatest x, least and greatest y. */
        private val box = DoubleArray((maxOf(p.size - 1, 0) + BLOCK - 1) / BLOCK * 4).also { o ->
            for (b in 0 until o.size / 4) {
                var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
                for (i in b * BLOCK..minOf(b * BLOCK + BLOCK, p.size - 1)) {
                    x0 = minOf(x0, x[i]); x1 = maxOf(x1, x[i]); y0 = minOf(y0, y[i]); y1 = maxOf(y1, y[i])
                }
                o[b * 4] = x0; o[b * 4 + 1] = x1; o[b * 4 + 2] = y0; o[b * 4 + 3] = y1
            }
        }

        /** along = metres from route start, offset = metres off the route, left = on the left side. */
        class Proj(val along: Double, val offset: Double, val left: Boolean)

        fun project(lat: Double, lon: Double): Proj? {
            if (p.size < 2) return null
            val px = lon * kx; val py = lat * ky
            var best = Double.MAX_VALUE; var bestAlong = 0.0; var bestCross = 0.0
            var i = 0
            while (++i < p.size) {
                if ((i - 1) % BLOCK == 0) {
                    // The whole block is further than what is already found: a route of 1400 km has a hundred thousand points
                    val b = (i - 1) / BLOCK * 4
                    val ox = maxOf(box[b] - px, px - box[b + 1], 0.0); val oy = maxOf(box[b + 2] - py, py - box[b + 3], 0.0)
                    if (hypot(ox, oy) >= best) { i += BLOCK - 1; continue }
                }
                val ax = x[i - 1]; val ay = y[i - 1]
                val dx = x[i] - ax; val dy = y[i] - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 > 0) (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0) else 0.0
                val qx = ax + t * dx; val qy = ay + t * dy
                val d = hypot(px - qx, py - qy)
                if (d < best) {
                    best = d
                    bestAlong = cum[i - 1] + t * (cum[i] - cum[i - 1])
                    bestCross = dx * (py - ay) - dy * (px - ax)
                }
            }
            return Proj(bestAlong, best, bestCross > 0)
        }
    }

    // ---------- statistics ----------

    class Stats(var distM: Double = 0.0, var movingSec: Long = 0, var ascentM: Double = 0.0)

    /** Distance, moving time and ascent of recorded tracks between two moments. */
    fun stats(tracks: List<TrackPoints>, fromMs: Long, toMs: Long): Stats {
        val s = Stats()
        for (p in tracks) {
            if (!p.hasTime) continue
            var lastEle = Double.NaN
            for (i in 1 until p.size) {
                val t = p.time[i]
                if (t < fromMs || t >= toMs || p.time[i - 1] < fromMs) { lastEle = Double.NaN; continue }
                if (p.seg[i] != p.seg[i - 1]) { lastEle = Double.NaN; continue }
                val d = dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
                val dt = (t - p.time[i - 1]) / 1000
                s.distM += d
                if (dt in 1..300 && d / dt * 3.6 > 2.5) s.movingSec += dt
                // Ascent with 5 m hysteresis against elevation noise
                if (lastEle.isNaN()) lastEle = p.ele[i - 1]
                val diff = p.ele[i] - lastEle
                if (abs(diff) >= 5) {
                    if (diff > 0) s.ascentM += diff
                    lastEle = p.ele[i]
                }
            }
        }
        return s
    }

    /** Position on recorded tracks at a moment, interpolated; null if no point within 15 min. */
    fun positionAt(tracks: List<TrackPoints>, ms: Long): Pair<Double, Double>? {
        var best: Pair<Double, Double>? = null
        var bestDt = 15 * 60 * 1000L
        for (p in tracks) {
            if (!p.hasTime) continue
            // binary search for first point with time >= ms
            var lo = 0; var hi = p.size
            while (lo < hi) { val mid = (lo + hi) / 2; if (p.time[mid] < ms) lo = mid + 1 else hi = mid }
            if (lo in 1 until p.size && p.seg[lo] == p.seg[lo - 1] && p.time[lo] - p.time[lo - 1] <= bestDt * 2) {
                val a = lo - 1; val b = lo
                val span = (p.time[b] - p.time[a]).toDouble()
                val f = if (span > 0) (ms - p.time[a]) / span else 0.0
                return Pair(p.lat[a] + f * (p.lat[b] - p.lat[a]), p.lon[a] + f * (p.lon[b] - p.lon[a]))
            }
            for (k in listOf(lo - 1, lo)) {
                if (k in 0 until p.size) {
                    val dt = abs(p.time[k] - ms)
                    if (dt <= bestDt) { bestDt = dt; best = Pair(p.lat[k], p.lon[k]) }
                }
            }
        }
        return best
    }
}
