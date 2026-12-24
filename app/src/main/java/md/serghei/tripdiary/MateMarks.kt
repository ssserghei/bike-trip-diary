package md.serghei.tripdiary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay

/**
 * Where a companion is shown on the map. [met]: their own place is not known (or is older), so the icon stands where
 * we last talked directly. [near]: their phone is in direct reach right now.
 */
class MatePin(val mate: Mate, val lat: Double, val lon: Double, val time: Long, val met: Boolean, val near: Boolean, val color: Int) {
    /** The first word of the name: «Гергий, ХранительПалатки» is «Гергий» on the map. */
    val short: String get() = mate.label.trim().split(Regex("[\\s,.;:]+")).firstOrNull { it.isNotBlank() }?.take(12) ?: ""
    fun age(now: Long = System.currentTimeMillis()): Long = if (time <= 0) Long.MAX_VALUE else (now - time).coerceAtLeast(0)
    /** A place older than ten minutes is said to be old. */
    fun old(now: Long = System.currentTimeMillis()) = !near && age(now) > 10 * 60_000L
}

fun matePins(): List<MatePin> = Party.mates.mapNotNull { m ->
    val la = m.lat; val lo = m.lon; val nla = m.nearLat; val nlo = m.nearLon
    val own = la != null && lo != null && !la.isNaN() && !lo.isNaN()
    val met = m.nearAt > 0 && nla != null && nlo != null
    val near = Near.inReach(m)
    when {
        // Their own word about their place, unless we have met since then
        own && !(met && m.nearAt > m.seen + 120_000) -> MatePin(m, la!!, lo!!, m.seen, false, near, mateColor(m))
        met -> MatePin(m, nla!!, nlo!!, m.nearAt, true, near, mateColor(m))
        else -> null
    }
}

/** «25 мин», «3 ч», «2 д»: how old a place is, as short as it gets. */
fun ageShort(ms: Long): String {
    val min = ms / 60_000
    return when { min < 60 -> "$min мин"; min < 48 * 60 -> "${min / 60} ч"; else -> "${min / 1440} д" }
}

/** What a touch on a companion tells: whose place it is and how fresh. */
fun pinText(p: MatePin, from: android.location.Location?): String {
    val ago = p.age() / 60_000
    val whenText = when {
        p.time <= 0 -> "время неизвестно"
        p.near && ago < 2 -> "рядом, на прямой связи"
        ago < 2 -> "только что"
        ago < 120 -> "$ago мин назад"
        else -> Fmt.dateTime(p.time)
    }
    val far = from?.let { " · " + Fmt.km(Geo.dist(it.latitude, it.longitude, p.lat, p.lon)) + " от тебя" } ?: ""
    return "${p.mate.avatar} ${p.mate.label}: " + (if (p.met) "последняя встреча здесь, " else "здесь, ") + whenText + far
}

/**
 * Companions on the map: the hero's icon in a ring of the companion's own colour, with a short name. Those who stand
 * close together on the screen are one bubble with a number; those out of sight are small arrows at the edge.
 * Everything is drawn upright in screen coordinates, whatever way the map is turned.
 */
class MatesOverlay(ctx: Context, private val onTap: (List<MatePin>) -> Unit, private val onChip: (List<MatePin>) -> Unit) : Overlay() {
    var pins: List<MatePin> = emptyList()
    /** Parts of the screen under the app's own buttons, pixels from each edge: arrows keep off them. */
    var keepOff = RectF(0f, 0f, 0f, 0f)
    /** Where I am right now, for the distance on the arrows: asked at every drawing, so it is never stale. */
    var me: () -> GeoPoint? = { null }
    /** Arrows to those outside the screen; put away while a found place is shown, they would lie on it. */
    var arrows = true

    private val d = ctx.resources.displayMetrics.density
    private class Hit(val rect: RectF, val pins: List<MatePin>, val chip: Boolean)
    private var hits = listOf<Hit>()
    private class Group(val pins: ArrayList<MatePin>, var x: Float, var y: Float)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val tmp = Point(); private val scr = Point()

    private fun fade(p: MatePin, now: Long): Int {
        if (p.near) return 255
        val min = p.age(now) / 60_000
        return when { min <= 10 -> 255; min <= 60 -> 215; min <= 360 -> 180; min <= 1440 -> 150; else -> 125 }
    }

    private fun face(c: Canvas, p: MatePin, x: Float, y: Float, r: Float, alpha: Int) {
        fill.color = android.graphics.Color.WHITE; fill.alpha = alpha
        c.drawCircle(x, y, r, fill)
        line.color = p.color; line.alpha = alpha; line.strokeWidth = r * 0.17f
        c.drawCircle(x, y, r - line.strokeWidth / 2, line)
        emoji.textSize = r * 1.05f; emoji.alpha = alpha
        c.drawText(p.mate.avatar, x, y - (emoji.ascent() + emoji.descent()) / 2, emoji)
    }

    private fun pill(c: Canvas, r: RectF, color: Int, alpha: Int, border: Int = 0) {
        fill.color = color; fill.alpha = alpha
        fill.setShadowLayer(3 * d, 0f, 1 * d, 0x55000000)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
        fill.clearShadowLayer()
        if (border != 0) { line.color = border; line.alpha = alpha; line.strokeWidth = 2.5f * d; c.drawRoundRect(r, r.height() / 2, r.height() / 2, line) }
    }

    override fun draw(c: Canvas, pj: Projection) {
        val out = ArrayList<Hit>()
        if (pins.isEmpty()) { hits = out; return }
        val now = System.currentTimeMillis()
        val w = c.width.toFloat(); val h = c.height.toFloat()
        // Who stands close to whom on the screen
        val groups = ArrayList<Group>()
        val reach = 42 * d
        for (p in pins.sortedBy { it.age(now) }) {
            pj.toPixels(GeoPoint(p.lat, p.lon), tmp)
            pj.rotateAndScalePoint(tmp.x, tmp.y, scr)
            val x = scr.x.toFloat(); val y = scr.y.toFloat()
            val g = groups.firstOrNull { Math.hypot((it.x - x).toDouble(), (it.y - y).toDouble()) < reach }
            if (g == null) groups += Group(arrayListOf(p), x, y) else g.pins += p
        }
        pj.save(c, false, false)
        val names = pj.zoomLevel >= 10.5
        val chips = ArrayList<Group>()
        for (g in groups) {
            if (g.x < -20 * d || g.y < -20 * d || g.x > w + 20 * d || g.y > h + 20 * d) { chips += g; continue }
            if (g.pins.size == 1) out += Hit(drawPin(c, g.pins[0], g.x, g.y, now, names), g.pins, false)
            else out += Hit(drawCrowd(c, g, now), g.pins, false)
        }
        // Those out of sight: the nearest few, each as an arrow at the edge of the screen
        val here = me()
        fun far(g: Group) = here?.let { Geo.dist(it.latitude, it.longitude, g.pins[0].lat, g.pins[0].lon) }
        val placed = ArrayList<RectF>()
        if (arrows) for (g in chips.sortedBy { far(it) ?: Double.MAX_VALUE }.take(4)) out += Hit(drawChip(c, g, w, h, far(g), placed, now), g.pins, true)
        pj.restore(c, false)
        hits = out
    }

    /** One companion: the tip of the pointer stands on the place itself. */
    private fun drawPin(c: Canvas, p: MatePin, x: Float, y: Float, now: Long, names: Boolean): RectF {
        val a = fade(p, now)
        val r = 20 * d; val tip = 8 * d
        val cy = y - tip - r
        val path = Path().apply { moveTo(x - 7 * d, cy + r - 3 * d); lineTo(x + 7 * d, cy + r - 3 * d); lineTo(x, y); close() }
        fill.color = p.color; fill.alpha = a
        fill.setShadowLayer(3 * d, 0f, 1 * d, 0x55000000)
        c.drawPath(path, fill)
        c.drawCircle(x, cy, r, fill)
        fill.clearShadowLayer()
        face(c, p, x, cy, r, a)
        val box = RectF(x - r, cy - r, x + r, y)
        if (p.near) {
            fill.color = android.graphics.Color.WHITE; fill.alpha = 255
            c.drawCircle(x + r * 0.72f, cy - r * 0.72f, 6.5f * d, fill)
            fill.color = 0xFF2EAD4B.toInt()
            c.drawCircle(x + r * 0.72f, cy - r * 0.72f, 4.5f * d, fill)
        } else if (p.old(now)) {
            // How old the place is, on a dark tag at the ring
            text.textSize = 10.5f * d; text.color = android.graphics.Color.WHITE
            val t = Lang.tr(ageShort(p.age(now)))
            val tw = text.measureText(t) + 10 * d
            val tag = RectF(x + r * 0.35f, cy - r - 5 * d, x + r * 0.35f + tw, cy - r + 11 * d)
            pill(c, tag, 0xFF37474F.toInt(), 235)
            c.drawText(t, tag.centerX(), tag.centerY() - (text.ascent() + text.descent()) / 2, text)
            box.union(tag)
        }
        if (names && p.short.isNotEmpty()) {
            text.textSize = 12.5f * d
            val tw = text.measureText(p.short) + 14 * d
            val tag = RectF(x - tw / 2, y + 3 * d, x + tw / 2, y + 22 * d)
            pill(c, tag, android.graphics.Color.WHITE, (a + 20).coerceAtMost(245))
            text.color = 0xFF1C2B23.toInt(); text.alpha = a
            c.drawText(p.short, x, tag.centerY() - (text.ascent() + text.descent()) / 2, text)
            text.alpha = 255
            box.union(tag)
        }
        return box
    }

    /** Several companions in one place: up to three faces and how many there are. */
    private fun drawCrowd(c: Canvas, g: Group, now: Long): RectF {
        val shown = g.pins.take(3)
        val r = 15 * d; val step = 21 * d
        text.textSize = 15 * d
        val num = g.pins.size.toString()
        val wide = 2 * r + (shown.size - 1) * step + text.measureText(num) + 24 * d
        val box = RectF(g.x - wide / 2, g.y - 21 * d, g.x + wide / 2, g.y + 21 * d)
        pill(c, box, android.graphics.Color.WHITE, 250, 0xFF2E5139.toInt())
        // The first face lies on top, as cards in a hand
        for (k in shown.indices.reversed()) face(c, shown[k], box.left + 6 * d + r + k * step, g.y, r, 255)
        text.color = 0xFF1C2B23.toInt()
        c.drawText(num, box.right - 12 * d - text.measureText(num) / 2, g.y - (text.ascent() + text.descent()) / 2, text)
        return box
    }

    /** Somebody beyond the edge: a small face, an arrow towards them, the name and how far it is from me. */
    private fun drawChip(c: Canvas, g: Group, w: Float, h: Float, far: Double?, placed: ArrayList<RectF>, now: Long): RectF {
        val p = g.pins[0]
        text.textSize = 12.5f * d
        val label = p.short + (if (g.pins.size > 1) " +" + (g.pins.size - 1) else "") + (far?.let { " · " + Lang.tr(Fmt.km(it)) } ?: "")
        val r = 12 * d
        val wide = 2 * r + 22 * d + text.measureText(label) + 16 * d
        val tall = 32 * d
        // The free part of the screen, and the point of its border that looks at the companion
        val left = keepOff.left + 6 * d; val top = keepOff.top + 6 * d
        val right = w - keepOff.right - 6 * d; val bottom = h - keepOff.bottom - 6 * d
        val cx = (left + right) / 2; val cy = (top + bottom) / 2
        val dx = g.x - cx; val dy = g.y - cy
        val kx = if (dx == 0f) Float.MAX_VALUE else ((if (dx > 0) right - wide / 2 else left + wide / 2) - cx) / dx
        val ky = if (dy == 0f) Float.MAX_VALUE else ((if (dy > 0) bottom - tall / 2 else top + tall / 2) - cy) / dy
        val k = minOf(kx, ky).coerceIn(0f, 1f)
        val box = RectF(0f, 0f, wide, tall)
        box.offsetTo((cx + dx * k - wide / 2).coerceIn(left, maxOf(left, right - wide)), (cy + dy * k - tall / 2).coerceIn(top, maxOf(top, bottom - tall)))
        // Two arrows do not lie on each other: the later one takes the nearest free place below or above
        if (placed.any { RectF.intersects(it, box) }) {
            val step = tall + 4 * d
            val y0 = box.top
            for (n in 1..8) {
                val free = listOf(y0 + n * step, y0 - n * step).firstOrNull { y ->
                    y >= top && y + tall <= bottom && placed.none { RectF.intersects(it, RectF(box.left, y, box.right, y + tall)) }
                } ?: continue
                box.offsetTo(box.left, free)
                break
            }
        }
        placed += box
        pill(c, box, android.graphics.Color.WHITE, 245)
        face(c, p, box.left + 4 * d + r, box.centerY(), r, 255)
        // The arrow looks where the companion is
        val ax = box.left + 2 * r + 15 * d; val ay = box.centerY()
        c.save()
        c.rotate(Math.toDegrees(Math.atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f, ax, ay)
        // A slim triangle: its sharp end cannot be taken for the tail
        val arrow = Path().apply { moveTo(ax, ay - 7.5f * d); lineTo(ax + 4.5f * d, ay + 5 * d); lineTo(ax - 4.5f * d, ay + 5 * d); close() }
        fill.color = 0xFF1C2B23.toInt(); fill.alpha = 255
        c.drawPath(arrow, fill)
        c.restore()
        text.color = 0xFF1C2B23.toInt()
        text.textAlign = Paint.Align.LEFT
        c.drawText(label, box.left + 2 * r + 26 * d, box.centerY() - (text.ascent() + text.descent()) / 2, text)
        text.textAlign = Paint.Align.CENTER
        return box
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val hit = hits.lastOrNull { it.rect.contains(e.x, e.y) } ?: return false
        if (hit.chip) onChip(hit.pins) else onTap(hit.pins)
        return true
    }
}

/** Me on the map: a blue dot in a pale halo. With [beak] it also shows which way I am going (drawn pointing up). */
fun meDot(ctx: Context, beak: Boolean): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val size = (34 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val m = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0x331E88E5; c.drawCircle(m, m, 16 * d, p)
    if (beak) {
        p.color = 0xFF1E88E5.toInt()
        c.drawPath(Path().apply { moveTo(m, m - 16 * d); lineTo(m + 6.5f * d, m - 6 * d); lineTo(m - 6.5f * d, m - 6 * d); close() }, p)
    }
    p.color = android.graphics.Color.WHITE; c.drawCircle(m, m, 9.5f * d, p)
    p.color = 0xFF1E88E5.toInt(); c.drawCircle(m, m, 7 * d, p)
    return bmp
}

/** Touched a bubble of several companions: who is there. A touch on a person puts the map on them. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CrowdSheet(pins: List<MatePin>, from: android.location.Location?, onPerson: (MatePin) -> Unit, onAll: () -> Unit, onChat: () -> Unit, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val now = System.currentTimeMillis()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Здесь ${people(pins.size)}", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                from?.let { l ->
                    val far = pins.minOf { Geo.dist(l.latitude, l.longitude, it.lat, it.lon) }
                    Text("${Fmt.km(far)} от тебя", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pins.forEach { p ->
                    Row(
                        Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).clickable { onPerson(p) }.padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(scheme.surface).border(3.dp, Color(p.color), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { androidx.compose.material3.Text(p.mate.avatar, fontSize = 21.sp) }
                            if (p.near) Box(Modifier.align(Alignment.TopEnd).size(13.dp).clip(CircleShape).background(Color.White).padding(2.dp)
                                .clip(CircleShape).background(Color(0xFF2EAD4B)))
                        }
                        Column(Modifier.padding(start = 8.dp)) {
                            androidx.compose.material3.Text(p.short, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when {
                                    p.near -> "рядом"
                                    p.time <= 0 -> "время неизвестно"
                                    p.age(now) < 120_000 -> "только что"
                                    else -> ageShort(p.age(now))
                                },
                                fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1,
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onAll, modifier = Modifier.weight(1f)) { Text("⤢ Показать всех на карте") }
                OutlinedButton(onClick = onChat) { Text("💬 Чат") }
            }
        }
    }
}
