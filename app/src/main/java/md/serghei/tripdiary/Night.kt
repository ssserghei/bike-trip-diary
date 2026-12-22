package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** Day and night look of the app and the map. */
object Night {
    enum class Mode(val title: String) { AUTO("🌗 Авто"), DAY("☀️ День"), NIGHT("🌙 Ночь") }

    var mode by mutableStateOf(Mode.AUTO)
        private set
    /** What is shown right now; the map reads it to dim its tiles. */
    var dark by mutableStateOf(false)

    fun load(ctx: Context) {
        val n = ctx.getSharedPreferences("night", Context.MODE_PRIVATE).getString("mode", "")
        mode = Mode.entries.firstOrNull { it.name == n } ?: Mode.AUTO
    }

    fun pick(ctx: Context, m: Mode) {
        mode = m
        ctx.getSharedPreferences("night", Context.MODE_PRIVATE).edit().putString("mode", m.name).apply()
    }

    /** True between sunset and sunrise at this place (accurate to about a quarter of an hour). */
    fun sunIsDown(lat: Double, lon: Double, now: ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC)): Boolean {
        val rad = Math.PI / 180
        val decl = -23.44 * cos(2 * Math.PI / 365 * (now.dayOfYear + 10)) * rad
        val c = (sin(-0.833 * rad) - sin(lat * rad) * sin(decl)) / (cos(lat * rad) * cos(decl))
        if (c >= 1) return true      // polar night
        if (c <= -1) return false    // polar day
        val half = acos(c) / rad / 15                      // half of the day length, hours
        val noon = 12 - lon / 15                           // solar noon, UTC hours
        val hour = now.hour + now.minute / 60.0
        var d = hour - noon
        while (d > 12) d -= 24
        while (d < -12) d += 24
        return Math.abs(d) > half
    }

    /** Auto: dark when the phone's theme is dark or the sun is down where you are. Re-checked every minute. */
    @Composable
    fun isDark(): Boolean {
        val ctx = LocalContext.current
        val system = isSystemInDarkTheme()
        val sunDown by produceState(false) {
            while (true) {
                val loc = Recorder.lastLocation ?: Locator.lastKnown(ctx)
                value = sunIsDown(loc?.latitude ?: 47.0, loc?.longitude ?: 28.9)
                kotlinx.coroutines.delay(60_000)
            }
        }
        return when (mode) { Mode.DAY -> false; Mode.NIGHT -> true; Mode.AUTO -> system || sunDown }
    }
}

@Composable
fun NightPicker() {
    val ctx = LocalContext.current
    Text("Дневной и ночной режим", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Night.Mode.entries.forEach { m ->
            FilterChip(selected = Night.mode == m, onClick = { Night.pick(ctx, m) }, label = { Text(m.title) })
        }
    }
    Text("Авто: ночной режим после заката в твоей точке или когда на телефоне включена тёмная тема. Ночью карта тоже темнеет.", fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
}
