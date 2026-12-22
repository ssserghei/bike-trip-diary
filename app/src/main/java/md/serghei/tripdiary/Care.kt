package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Regular care of the bike or motorcycle, reminded by the kilometres of recorded tracks. */
object Care {
    class Task(val id: String, val emoji: String, val label: String, val km: Int)
    /** A task with how far the hero has gone since it was last done. */
    class Due(val task: Task, val every: Int, val gone: Double) { val over: Boolean get() = gone >= every }

    fun tasks(kind: Catalog.Kind): List<Task> = when (kind) {
        Catalog.Kind.CYCLIST -> listOf(
            Task("chain", "🛢", "Смазать цепь", 250), Task("tyres", "💨", "Подкачать колёса", 300),
            Task("pads", "🛑", "Проверить колодки", 500), Task("bolts", "🔩", "Проверить болты и спицы", 1000),
        )
        Catalog.Kind.MOTO -> listOf(
            Task("chain", "🛢", "Смазать цепь", 500), Task("tyres", "💨", "Проверить давление в шинах", 1000),
            Task("oil", "🧪", "Проверить уровень масла", 1000), Task("bolts", "🔩", "Проверить крепёж и багаж", 2000),
        )
        Catalog.Kind.HIKER -> emptyList()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("care", Context.MODE_PRIVATE)

    fun every(ctx: Context, kind: Catalog.Kind, t: Task): Int = prefs(ctx).getInt("${kind.name}_${t.id}_km", t.km)
    fun setEvery(ctx: Context, kind: Catalog.Kind, t: Task, km: Int) { prefs(ctx).edit().putInt("${kind.name}_${t.id}_km", km).apply() }
    fun done(ctx: Context, kind: Catalog.Kind, t: Task) { prefs(ctx).edit().putLong("${kind.name}_${t.id}_at", System.currentTimeMillis()).apply() }

    /** The count starts on the day the task is first seen: the app cannot know what was done before. */
    private fun since(ctx: Context, kind: Catalog.Kind, t: Task): Long {
        val k = "${kind.name}_${t.id}_at"
        val p = prefs(ctx)
        if (!p.contains(k)) p.edit().putLong(k, System.currentTimeMillis()).apply()
        return p.getLong(k, System.currentTimeMillis())
    }

    suspend fun state(ctx: Context, state: AppState): List<Due> =
        tasks(state.kind).map { t -> Due(t, every(ctx, state.kind, t), state.kmSince(since(ctx, state.kind, t))) }
}

@Composable
fun CareDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Care.Due>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.version, tick) { list = Care.state(ctx, state) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("🔧 Обслуживание") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Считаются километры записанных треков с момента, когда ты нажал «Сделал».", fontSize = 12.sp)
                if (list.isEmpty()) Text("Для этого класса героя напоминаний нет.")
                list.forEach { d ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${d.task.emoji} ${d.task.label}", fontWeight = FontWeight.Medium,
                            color = if (d.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        val left = (100 - d.gone / d.every * 100).toInt().coerceIn(0, 100)
                        StateBar(left, left, Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.Text("${d.gone.toInt()} / ", fontSize = 13.sp)
                            var km by remember(d.task.id) { mutableStateOf(d.every.toString()) }
                            OutlinedTextField(value = km, onValueChange = { v ->
                                km = v.filter(Char::isDigit).take(5)
                                km.toIntOrNull()?.takeIf { it > 0 }?.let { Care.setEvery(ctx, state.kind, d.task, it); tick++ }
                            }, label = { Text("каждые, км") }, singleLine = true, modifier = Modifier.width(120.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            OutlinedButton(onClick = {
                                Care.done(ctx, state.kind, d.task); tick++
                                Sfx.play(Sfx.Kind.EQUIP)
                                scope.launch { state.repaired(d.task.label) }
                            }) { Text("✓ Сделал") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
